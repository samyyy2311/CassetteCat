package `in`.caffeinelabs.cassettecat.data.streaming.subsonic

import `in`.caffeinelabs.cassettecat.data.stats.parseTime
import `in`.caffeinelabs.cassettecat.data.library.LibraryLoad
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CancellationException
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
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

class SubsonicLibraryRepository(
    private val serverRepository: StreamingServerRepository,
    private val credentialStore: CredentialStore
) : LibraryRepository {

    override suspend fun getSongs(): List<Song> = load().songs

    override suspend fun load(): LibraryLoad {
        // Read before the client, so what's learned from it is never saved for a server signed in to since.
        val config = serverRepository.config(StreamingProtocol.SUBSONIC).first()
        val client = client() ?: return LibraryLoad(emptyList())
        val (albums, missing) = loadEach(client.getAllAlbumIds(), client::getAlbum)
        // It took the sign-in, so it's the right server.
        if (config.serverId == null) runCatching { client.ping() }
            .onFailure { if (it is CancellationException) throw it }
            .getOrNull()?.let { serverRepository.learnServerId(StreamingProtocol.SUBSONIC, config, it) }
        return LibraryLoad(albums.flatMap { album -> album.song.map { it.toSong(client, album) } }, missing)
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

    override suspend fun fromSaved(saved: List<SavedSong>): List<Song> {
        val client = client() ?: return emptyList()
        return saved.map { song ->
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
    val turns = Semaphore(ALBUMS_AT_ONCE)
    return coroutineScope {
        getAllAlbumIds().map { albumId -> async { turns.withPermit { getAlbum(albumId) } } }.awaitAll()
    }
        .flatMap { album -> album.song.map { it.toSong(this, album) } }
}

/** Fails when every id did, or when the server turned out to be a different or untrusted one. */
internal suspend fun <T> loadEach(ids: List<String>, load: suspend (String) -> T): Pair<List<T>, Int> {
    val turns = Semaphore(ALBUMS_AT_ONCE)
    val failedInARow = AtomicInteger()
    val results = coroutineScope {
        ids.map { id ->
            async {
                turns.withPermit {
                    // With the server gone, every album left would wait for its own timeout.
                    if (failedInARow.get() >= GIVE_UP_AFTER) return@withPermit null
                    runCatching { load(id) }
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
    failures.firstOrNull { it is DifferentServerException || it.findUntrustedCertificateCause() != null }?.let { throw it }
    if (loaded.isEmpty()) failures.firstOrNull()?.let { throw it }
    return loaded to results.size - loaded.size
}

// Each album is its own request, so serial loading takes minutes remotely.
private const val ALBUMS_AT_ONCE = 8
private const val GIVE_UP_AFTER = 2 * ALBUMS_AT_ONCE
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
