package `in`.caffeinelabs.cassettecat.data.playback

import `in`.caffeinelabs.cassettecat.data.library.Song
import `in`.caffeinelabs.cassettecat.data.library.songMatchKey
import `in`.caffeinelabs.cassettecat.data.stats.Listen
import `in`.caffeinelabs.cassettecat.data.stats.ListeningStatsRepository
import `in`.caffeinelabs.cassettecat.data.streaming.StreamingProtocol
import `in`.caffeinelabs.cassettecat.ui.screens.library.LibrarySourceFilter
import `in`.caffeinelabs.cassettecat.ui.screens.library.filterBySource
import `in`.caffeinelabs.cassettecat.ui.screens.library.splitArtists
import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.pow
import kotlin.random.Random
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

private const val AUTOPLAY_BATCH_SIZE = 20
private const val AUTOPLAY_SAME_ARTIST_WEIGHT = 4.0
private const val AUTOPLAY_COLLABORATION_WEIGHT = 2.5
private const val AUTOPLAY_SHARED_GENRE_WEIGHT = 2.0
private const val AUTOPLAY_RELATED_GENRE_WEIGHT = 1.0
private const val AUTOPLAY_ERA_PROXIMITY_WEIGHT = 1.0
private const val AUTOPLAY_FAVORITE_WEIGHT = 1.5
// A close match counts about as much as the same artist.
private const val AUTOPLAY_SOUNDS_ALIKE_WEIGHT = 4.0
private const val AUTOPLAY_PLAYED_TOGETHER_WEIGHT = 3.0
private const val PLAYED_TOGETHER_WINDOW_MS = 30 * 60 * 1000L
// Pushed down rather than left out, so a small library still has something to play.
private const val PLAYED_RECENTLY_FACTOR = 0.2
private const val PLAYED_RECENTLY_MS = 24 * 60 * 60 * 1000L

// Autoplay keeps to the source chosen in the Library, wherever the queue started; All mixes every source.
// The choice stays saved after its server is removed, and the Library shows everything then.
internal fun List<Song>.fromChosenSource(storageKey: String, signedIn: Set<StreamingProtocol>): List<Song> {
    val removed = StreamingProtocol.entries.any { it.name == storageKey && it !in signedIn }
    return filterBySource(LibrarySourceFilter.entries.firstOrNull { it.storageKey == storageKey && !removed } ?: LibrarySourceFilter.ALL)
}

internal fun playedNear(seed: Song, listens: List<Listen>): Map<String, Int> {
    val seedKey = songMatchKey(seed.title, seed.artist)
    // Monthly totals say nothing about what played together.
    val plays = listens.filter { it.counted && it.plays == null }.sortedBy { it.at }
    val keys = plays.map { songMatchKey(it.title, it.artist) }
    val counts = HashMap<String, Int>()
    keys.forEachIndexed { i, key ->
        if (key != seedKey) return@forEachIndexed
        val at = plays[i].at
        var j = i - 1
        while (j >= 0 && at - plays[j].at <= PLAYED_TOGETHER_WINDOW_MS) counts.merge(keys[j--], 1, Int::plus)
        j = i + 1
        while (j < plays.size && plays[j].at - at <= PLAYED_TOGETHER_WINDOW_MS) counts.merge(keys[j++], 1, Int::plus)
    }
    counts.remove(seedKey)
    return counts
}

class AutoplayPicker(private val stats: ListeningStatsRepository) {
    suspend fun playCounts(): Map<String, Int> {
        val playCounts = HashMap<String, Int>()
        stats.monthlyStats.first().values.forEach { month ->
            month.songPlayCounts.forEach { (songId, count) -> playCounts[songId] = (playCounts[songId] ?: 0) + count }
        }
        return playCounts
    }

    suspend fun pick(
        library: List<Song>, seed: Song?, exclude: Set<String>, previous: Song?, soundsAlike: Map<String, Double> = emptyMap()
    ): List<Song> = withContext(Dispatchers.Default) {
        val available = library.filterNot { it.id in exclude }
        if (available.isEmpty()) return@withContext emptyList()

        val listens = stats.listens.first()
        val playedTogether = seed?.let { playedNear(it, listens) }.orEmpty()
        val now = System.currentTimeMillis()
        val playedRecently = listens.filter { now - it.at < PLAYED_RECENTLY_MS }.mapTo(HashSet()) { songMatchKey(it.title, it.artist) }
        val playCounts = playCounts()
        val seedArtists = seed?.artist?.splitArtists()?.map { it.lowercase() }?.toSet().orEmpty()
        val seedGenres = seed?.genres?.map { it.lowercase() }?.toSet().orEmpty()
        val seedYear = seed?.releaseYear

        val weighted = available.map { song ->
            var weight = 1.0
            val candidateArtists = song.artist.splitArtists().map { it.lowercase() }.toSet()
            if (seed != null && song.artist.isNotBlank() && song.artist.equals(seed.artist, ignoreCase = true)) {
                weight += AUTOPLAY_SAME_ARTIST_WEIGHT
            } else if (candidateArtists.any { it in seedArtists }) {
                weight += AUTOPLAY_COLLABORATION_WEIGHT
            }
            if (song.genres.any { it.lowercase() in seedGenres }) {
                weight += AUTOPLAY_SHARED_GENRE_WEIGHT
            } else if (song.genres.any { cg -> seedGenres.any { sg -> cg.contains(sg, ignoreCase = true) || sg.contains(cg, ignoreCase = true) } }) {
                weight += AUTOPLAY_RELATED_GENRE_WEIGHT
            }
            if (seedYear != null && song.releaseYear != null && abs(seedYear - song.releaseYear) <= 5) {
                weight += AUTOPLAY_ERA_PROXIMITY_WEIGHT
            }
            if (song.isFavorite) weight += AUTOPLAY_FAVORITE_WEIGHT
            weight += AUTOPLAY_SOUNDS_ALIKE_WEIGHT * (soundsAlike[song.id] ?: 0.0)
            weight += ln((playCounts[song.id] ?: 0) + 1.0)
            val key = songMatchKey(song.title, song.artist)
            weight += AUTOPLAY_PLAYED_TOGETHER_WEIGHT * ln((playedTogether[key] ?: 0) + 1.0)
            if (key in playedRecently) weight *= PLAYED_RECENTLY_FACTOR
            song to weight
        }
        // The rest stay in reach so spreading out artists can still pull one forward.
        val (matched, rest) = weighted.partition { it.first.id in soundsAlike }
        val picks = weightedSampleWithoutReplacement(matched, AUTOPLAY_BATCH_SIZE) +
            weightedSampleWithoutReplacement(rest, AUTOPLAY_BATCH_SIZE)
        SmartShuffle.spreadArtists(picks.toMutableList(), previous).take(AUTOPLAY_BATCH_SIZE)
    }

    private fun <T> weightedSampleWithoutReplacement(items: List<Pair<T, Double>>, count: Int): List<T> =
        items.map { (item, weight) -> item to Random.nextDouble().pow(1.0 / weight) }
            .sortedByDescending { it.second }
            .take(count)
            .map { it.first }
}
