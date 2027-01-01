package `in`.caffeinelabs.cassettecat.data.playback

import `in`.caffeinelabs.cassettecat.data.library.MusicSource
import `in`.caffeinelabs.cassettecat.data.library.Song
import `in`.caffeinelabs.cassettecat.data.library.songMatchKey
import `in`.caffeinelabs.cassettecat.data.stats.Listen
import `in`.caffeinelabs.cassettecat.data.stats.ListeningStatsRepository
import `in`.caffeinelabs.cassettecat.ui.screens.library.splitArtists
import kotlin.math.abs
import kotlin.math.pow
import kotlin.random.Random
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

/** Autoplay adds songs once this few are left. */
internal const val AUTOPLAY_REFILL_AT = 5
private const val AUTOPLAY_BATCH_SIZE = 20
private const val AUTOPLAY_CLOSEST = 30
private const val AUTOPLAY_MOST_PER_ARTIST = 6
private const val AUTOPLAY_SEED_DECAY = 0.6
private const val AUTOPLAY_SKIP_PENALTY = 0.8
private const val AUTOPLAY_SAME_ARTIST_WEIGHT = 4.0
private const val AUTOPLAY_COLLABORATION_WEIGHT = 2.5
private const val AUTOPLAY_SHARED_GENRE_WEIGHT = 2.0
private const val AUTOPLAY_RELATED_GENRE_WEIGHT = 1.0
private const val AUTOPLAY_ERA_PROXIMITY_WEIGHT = 1.0
private const val AUTOPLAY_FAVORITE_WEIGHT = 1.5
private const val AUTOPLAY_SOUNDS_ALIKE_WEIGHT = 4.0
private const val AUTOPLAY_PLAYED_TOGETHER_WEIGHT = 8.0
private const val PLAYED_TOGETHER_WINDOW_MS = 30 * 60 * 1000L
private const val PLAYED_RECENTLY_FACTOR = 0.2
private const val PLAYED_RECENTLY_MS = 24 * 60 * 60 * 1000L

// A song from outside the library, like one streamed from the paired computer, has no source here to keep to.
internal fun List<Song>.fromSameSource(seed: Song?): List<Song> = when (val source = seed?.source) {
    MusicSource.Local, MusicSource.Subsonic, MusicSource.Jellyfin -> filter { it.source == source }
    else -> this
}

internal class ListeningHints(
    /** How often each song played within half an hour of a seed, per seed. */
    val playedTogether: List<Map<String, Int>>,
    val playedRecently: Set<String>,
    val skipRates: Map<String, Double>
)

internal fun listeningAround(seeds: List<Song>, listens: List<Listen>, now: Long): ListeningHints {
    // Monthly totals say nothing about what played together.
    val keyed = listens.filter { it.plays == null }.sortedBy { it.at }.map { it to songMatchKey(it.title, it.artist) }
    val (plays, skips) = keyed.partition { it.first.counted }
    val playedTogether = seeds.map { seed ->
        val seedKey = songMatchKey(seed.title, seed.artist)
        val counts = HashMap<String, Int>()
        plays.forEachIndexed { i, (listen, key) ->
            if (key != seedKey) return@forEachIndexed
            var j = i - 1
            while (j >= 0 && listen.at - plays[j].first.at <= PLAYED_TOGETHER_WINDOW_MS) counts.merge(plays[j--].second, 1, Int::plus)
            j = i + 1
            while (j < plays.size && plays[j].first.at - listen.at <= PLAYED_TOGETHER_WINDOW_MS) counts.merge(plays[j++].second, 1, Int::plus)
        }
        counts.remove(seedKey)
        counts
    }
    val playCounts = plays.groupingBy { it.second }.eachCount()
    return ListeningHints(
        playedTogether = playedTogether,
        playedRecently = keyed.filter { now - it.first.at < PLAYED_RECENTLY_MS }.mapTo(HashSet()) { it.second },
        // The extra plays keep one early skip from counting for much.
        skipRates = skips.groupingBy { it.second }.eachCount()
            .mapValues { (key, count) -> count.toDouble() / (count + (playCounts[key] ?: 0) + 4) }
    )
}

private class SeedProfile(val song: Song, val share: Double, val playedTogether: Map<String, Int>) {
    val artists = song.artist.lowercaseArtists()
    val genres = song.genres.mapTo(HashSet()) { it.lowercase() }
    val mostTogether = playedTogether.values.maxOrNull() ?: 1

    fun match(candidate: Song, key: String): Double {
        var match = AUTOPLAY_PLAYED_TOGETHER_WEIGHT * (playedTogether[key] ?: 0) / mostTogether
        if (candidate.artist.isNotBlank() && candidate.artist.equals(song.artist, ignoreCase = true)) {
            match += AUTOPLAY_SAME_ARTIST_WEIGHT
        } else if (candidate.artist.lowercaseArtists().any { it in artists }) {
            match += AUTOPLAY_COLLABORATION_WEIGHT
        }
        val candidateGenres = candidate.genres.map { it.lowercase() }
        if (candidateGenres.any { it in genres }) {
            match += AUTOPLAY_SHARED_GENRE_WEIGHT
        } else if (candidateGenres.any { genre -> genres.any { it in genre || genre in it } }) {
            match += AUTOPLAY_RELATED_GENRE_WEIGHT
        }
        if (song.releaseYear != null && candidate.releaseYear != null && abs(song.releaseYear - candidate.releaseYear) <= 5) {
            match += AUTOPLAY_ERA_PROXIMITY_WEIGHT
        }
        return match * share
    }
}

private fun String.lowercaseArtists(): Set<String> = splitArtists().mapTo(HashSet()) { it.lowercase() }

class AutoplayPicker(private val stats: ListeningStatsRepository) {
    suspend fun playCounts(): Map<String, Int> {
        val playCounts = HashMap<String, Int>()
        stats.monthlyStats.first().values.forEach { month ->
            month.songPlayCounts.forEach { (songId, count) -> playCounts[songId] = (playCounts[songId] ?: 0) + count }
        }
        return playCounts
    }

    /**
     * Picks from [from]. The first of [seeds] counts most, and songs in [heard] come only when nothing else is left.
     * [library] has every source, to know the copies of songs to leave out.
     */
    suspend fun pick(
        library: List<Song>, seeds: List<Song>, exclude: Set<String>, heard: Set<String>, previous: Song?,
        soundsAlike: Map<String, Double> = emptyMap(), from: List<Song> = library
    ): List<Song> = withContext(Dispatchers.Default) {
        // By title and artist too, as a phone and a server often hold the same song.
        fun keysOf(ids: Set<String>) = library.filter { it.id in ids }.mapTo(HashSet()) { songMatchKey(it.title, it.artist) }
        val taken = keysOf(exclude) + seeds.map { songMatchKey(it.title, it.artist) }
        val heardKeys = keysOf(heard)
        val available = from.map { it to songMatchKey(it.title, it.artist) }.filterNot { it.second in taken }.shuffled()
            .sortedBy { it.first.id !in soundsAlike }.distinctBy { it.second }
        val candidates = available.filterNot { it.second in heardKeys }.ifEmpty { available }
        if (candidates.isEmpty()) return@withContext emptyList()

        val hints = listeningAround(seeds, stats.listens.first(), System.currentTimeMillis())
        val shares = List(seeds.size) { AUTOPLAY_SEED_DECAY.pow(it) }
        val profiles = seeds.mapIndexed { i, seed -> SeedProfile(seed, shares[i] / shares.sum(), hints.playedTogether[i]) }
        val weighted = candidates.map { (song, key) ->
            var weight = profiles.sumOf { it.match(song, key) }
            if (song.isFavorite) weight += AUTOPLAY_FAVORITE_WEIGHT
            weight += AUTOPLAY_SOUNDS_ALIKE_WEIGHT * (soundsAlike[song.id] ?: 0.0)
            weight *= 1 - AUTOPLAY_SKIP_PENALTY * (hints.skipRates[key] ?: 0.0)
            if (key in hints.playedRecently) weight *= PLAYED_RECENTLY_FACTOR
            song to weight.coerceAtLeast(0.01)
        }
        val perArtist = HashMap<String, Int>()
        // Already shuffled, so equal matches don't come in library order. Server matches lead.
        val varied = weighted.sortedWith(compareBy({ it.first.id !in soundsAlike }, { -it.second })).filter { (song, _) ->
            // Or an artist with many songs here would fill the whole mix.
            val artists = song.artist.lowercaseArtists()
            artists.none { (perArtist[it] ?: 0) >= AUTOPLAY_MOST_PER_ARTIST }
                .also { fits -> if (fits) artists.forEach { perArtist.merge(it, 1, Int::plus) } }
        }
        val (matched, rest) = varied.partition { it.first.id in soundsAlike }
        // Drawing from the whole library instead lets its many weak matches crowd out the good ones.
        val closest = rest.take(AUTOPLAY_CLOSEST)
        val picks = weightedSampleWithoutReplacement(matched, AUTOPLAY_BATCH_SIZE) +
            weightedSampleWithoutReplacement(closest, AUTOPLAY_BATCH_SIZE)
        SmartShuffle.spreadArtists(picks.toMutableList(), previous).take(AUTOPLAY_BATCH_SIZE)
    }

    private fun <T> weightedSampleWithoutReplacement(items: List<Pair<T, Double>>, count: Int): List<T> =
        items.map { (item, weight) -> item to Random.nextDouble().pow(1.0 / weight) }
            .sortedByDescending { it.second }
            .take(count)
            .map { it.first }
}
