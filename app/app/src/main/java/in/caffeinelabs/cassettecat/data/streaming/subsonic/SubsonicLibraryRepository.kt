package `in`.caffeinelabs.cassettecat.data.streaming.subsonic

import `in`.caffeinelabs.cassettecat.data.stats.parseTime
import `in`.caffeinelabs.cassettecat.data.library.LibraryLoad
import java.io.IOException
import java.io.InterruptedIOException
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import `in`.caffeinelabs.cassettecat.data.library.LibraryRepository
import `in`.caffeinelabs.cassettecat.data.library.MusicSource
import `in`.caffeinelabs.cassettecat.data.library.Song
import `in`.caffeinelabs.cassettecat.data.streaming.CredentialStore
import `in`.caffeinelabs.cassettecat.data.streaming.DifferentServerException
import `in`.caffeinelabs.cassettecat.data.streaming.SavedSong
import `in`.caffeinelabs.cassettecat.data.streaming.StreamingProtocol
import `in`.caffeinelabs.cassettecat.data.streaming.StreamingServerConfig
import `in`.caffeinelabs.cassettecat.data.streaming.StreamingServerRepository
import `in`.caffeinelabs.cassettecat.data.streaming.findUntrustedCertificateCause
import `in`.caffeinelabs.cassettecat.data.streaming.isSignedInAs
import androidx.core.net.toUri
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

class SubsonicLibraryRepository(
    private val serverRepository: StreamingServerRepository,
    private val credentialStore: CredentialStore
) : LibraryRepository {

    override suspend fun getSongs(): List<Song> = load().songs

    // Building links for a large library takes seconds.
    override suspend fun load(): LibraryLoad = withContext(Dispatchers.Default) {
        // Read before the client, so what's learned from it is never saved for a server signed in to since.
        val config = serverRepository.config(StreamingProtocol.SUBSONIC).first()
        val client = client() ?: return@withContext LibraryLoad(emptyList())
        val (albums, missing) = client.loadAlbums()
        // It took the sign-in, so it's the right server.
        if (config.serverId == null) runCatching { client.ping() }
            .onFailure { if (it is CancellationException) throw it }
            .getOrNull()?.let { serverRepository.learnServerId(StreamingProtocol.SUBSONIC, config, it) }
        LibraryLoad(albums.flatMap { album -> album.song.map { it.toSong(client, album) } }, missing)
    }

    override suspend fun setFavorite(songId: String, favorite: Boolean, account: StreamingServerConfig?): Boolean {
        val client = client(account) ?: return false
        val rawId = songId.removePrefix("subsonic:")
        if (favorite) client.star(rawId) else client.unstar(rawId)
        return true
    }

    suspend fun saveQueue(current: Song, upNext: List<Song>, positionMs: Long) {
        val client = client() ?: return
        val ids = (listOf(current) + upNext).filter { it.source == MusicSource.Subsonic }.take(MAX_SAVED_QUEUE)
            .map { it.id.removePrefix("subsonic:") }
        if (ids.isEmpty() || current.source != MusicSource.Subsonic) return
        runCatching { client.savePlayQueue(ids, current.id.removePrefix("subsonic:"), positionMs) }
    }

    suspend fun queueFromElsewhere(): SubsonicPlayQueue? {
        val client = client() ?: return null
        val queue = runCatching { client.getPlayQueue() }.getOrNull() ?: return null
        return queue.takeIf { it.entry.isNotEmpty() && it.changedBy != null && !SubsonicApiClient.isThisInstall(it.changedBy) }
    }

    suspend fun soundsAlike(songId: String): Map<String, Double> =
        client()?.let { client ->
            runCatching { client.getSonicSimilarTracks(songId.removePrefix("subsonic:"), SOUNDS_ALIKE_COUNT) }
                .onFailure { if (it is CancellationException) throw it }.getOrNull()
                // A server that can't score sends -1.
                ?.associate { "subsonic:${it.entry.id}" to it.similarity.coerceAtLeast(0.0) }
        }.orEmpty()

    // Servers without OpenSubsonic don't know the request.
    override suspend fun lyrics(songId: String): String? =
        client()?.let { client ->
            runCatching { client.getLyrics(songId.removePrefix("subsonic:")) }
                .onFailure { if (it is CancellationException) throw it }.getOrNull()
        }

    override suspend fun streamUrl(songId: String): String? = client()?.streamUrl(songId.removePrefix("subsonic:"))

    override suspend fun fromSaved(saved: List<SavedSong>): List<Song> = withContext(Dispatchers.Default) {
        val client = client() ?: return@withContext emptyList()
        saved.map { song ->
            song.toSong(MusicSource.Subsonic, client.streamUrl(song.id.removePrefix("subsonic:")).toUri(), song.artId?.let { client.coverArtUrl(it).toUri() })
        }
    }

    private suspend fun client(account: StreamingServerConfig? = null): SubsonicApiClient? {
        val config = serverRepository.config(StreamingProtocol.SUBSONIC).first()
        if (!config.isSignedInAs(account)) return null
        val signIn = credentialStore.getSubsonicAppKey()?.let { SubsonicSignIn.AppKey(it) }
            ?: credentialStore.getSubsonicPassword()?.let { SubsonicSignIn.Password(config.username, it) }
            ?: return null
        return SubsonicApiClient(config.serverUrl, signIn)
    }
}

internal suspend fun SubsonicApiClient.allSongs(): List<Song> {
    val (albums, missing) = loadAlbums()
    if (missing > 0) throw IOException("$missing albums couldn't be loaded")
    return albums.flatMap { album -> album.song.map { it.toSong(this, album) } }
}

/** Every album with its songs, and how many couldn't be loaded. */
internal suspend fun SubsonicApiClient.loadAlbums(): Pair<List<SubsonicAlbum>, Int> {
    val albums = getAllAlbums()
    val offsets = (0 until albums.sumOf { it.songCount } step SubsonicApiClient.PAGE_SIZE).toList()
    // Servers that can't list every song fail here or answer with none, and are asked for each album instead.
    val songs = runCatching { loadEach(offsets, ::getSongs).first.flatten() }
        .onFailure { if (it is CancellationException) throw it }
        .getOrDefault(emptyList())
    val filled = withSongs(albums, songs)
    val left = albums.map { it.id } - filled.keys
    val (rest, missing) = runCatching { loadEach(left, ::getAlbum) }.getOrElse {
        if (it is CancellationException || filled.isEmpty() || it.isWrongServer()) throw it
        emptyList<SubsonicAlbum>() to left.size
    }
    val byId = filled + rest.associateBy { it.id }
    return albums.mapNotNull { byId[it.id] } to missing
}

/** The [albums] that have all their songs in [songs], by id. */
internal fun withSongs(albums: List<SubsonicAlbum>, songs: List<SubsonicSong>): Map<String, SubsonicAlbum> {
    val byAlbum = songs.distinctBy { it.id }.groupBy { it.albumId }
    return albums.mapNotNull { album ->
        val found = byAlbum[album.id].orEmpty()
        if (album.name.isEmpty() || found.isEmpty() || found.size < album.songCount) return@mapNotNull null
        album.copy(song = found.sortedWith(compareBy({ it.discNumber ?: 1 }, { it.track ?: 0 })))
    }.associateBy { it.id }
}

private fun Throwable.isWrongServer() = this is DifferentServerException || findUntrustedCertificateCause() != null

/** Tries again when the connection drops for a moment. A request that timed out has waited long enough. */
internal suspend fun <T> retryingDropouts(load: suspend () -> T): T {
    for (waitMs in DROPOUT_WAITS_MS) {
        try {
            return load()
        } catch (e: IOException) {
            if (e is InterruptedIOException || e.isWrongServer()) throw e
            delay(waitMs)
        }
    }
    return load()
}

/** Fails when every id did, or when the server turned out to be a different or untrusted one. */
internal suspend fun <K, T> loadEach(ids: List<K>, load: suspend (K) -> T): Pair<List<T>, Int> {
    val turns = Semaphore(REQUESTS_AT_ONCE)
    val failedInARow = AtomicInteger()
    val results = coroutineScope {
        ids.map { id ->
            async {
                turns.withPermit {
                    // With the server gone, every request left would wait for its own timeout.
                    if (failedInARow.get() >= GIVE_UP_AFTER) return@withPermit null
                    runCatching { retryingDropouts { load(id) } }
                        .onSuccess { failedInARow.set(0) }
                        .onFailure {
                            if (it is CancellationException) throw it
                            failedInARow.incrementAndGet()
                        }
                }
            }
        }.awaitAll()
    }
    val loaded = results.mapNotNull { it?.getOrNull() }
    val failures = results.mapNotNull { it?.exceptionOrNull() }
    failures.firstOrNull { it.isWrongServer() }?.let { throw it }
    if (loaded.isEmpty()) failures.firstOrNull()?.let { throw it }
    return loaded to results.size - loaded.size
}

// One after another, a large library takes minutes remotely.
private const val REQUESTS_AT_ONCE = 8
private const val GIVE_UP_AFTER = 2 * REQUESTS_AT_ONCE
private val DROPOUT_WAITS_MS = listOf(1_000L, 3_000L)
// Short enough for the request's address.
private const val MAX_SAVED_QUEUE = 200
private const val SOUNDS_ALIKE_COUNT = 50

private fun SubsonicSong.toSong(client: SubsonicApiClient, album: SubsonicAlbum): Song {
    val coverArtId = coverArt ?: album.coverArt
    return Song(
        id = "subsonic:$id",
        title = title,
        artist = artist ?: "Unknown artist",
        album = album.name,
        albumId = "subsonic:${album.id}",
        durationMs = duration * 1000,
        contentUri = client.streamUrl(id).toUri(),
        source = MusicSource.Subsonic,
        artUri = coverArtId?.let { client.coverArtUrl(it).toUri() },
        isFavorite = starred != null,
        genres = listOfNotNull(genre),
        releaseYear = album.year?.takeIf { it > 0 },
        dateAddedMs = created?.let(::parseTime) ?: 0L,
        trackNumber = track?.takeIf { it > 0 },
        discNumber = discNumber?.takeIf { it > 0 }
    )
}
