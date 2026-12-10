package `in`.caffeinelabs.cassettecat.data.streaming.subsonic

import `in`.caffeinelabs.cassettecat.data.library.LibraryRepository
import `in`.caffeinelabs.cassettecat.data.library.MusicSource
import `in`.caffeinelabs.cassettecat.data.library.Song
import `in`.caffeinelabs.cassettecat.data.streaming.CredentialStore
import `in`.caffeinelabs.cassettecat.data.streaming.StreamingProtocol
import `in`.caffeinelabs.cassettecat.data.streaming.StreamingServerRepository
import androidx.core.net.toUri
import kotlinx.coroutines.flow.first

class SubsonicLibraryRepository(
    private val serverRepository: StreamingServerRepository,
    private val credentialStore: CredentialStore
) : LibraryRepository {

    override suspend fun getSongs(): List<Song> {
        val client = client() ?: return emptyList()
        return client.getAllAlbumIds()
            .map { albumId -> client.getAlbum(albumId) }
            .flatMap { album -> album.song.map { it.toSong(client, album) } }
    }

    override suspend fun setFavorite(songId: String, favorite: Boolean) {
        val client = client() ?: return
        val rawId = songId.removePrefix("subsonic:")
        if (favorite) client.star(rawId) else client.unstar(rawId)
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

    /** Songs the server finds sound like [songId], by its id here, scored 0 to 1; none when the server can't tell. */
    suspend fun soundsAlike(songId: String): Map<String, Double> =
        client()?.let { client ->
            runCatching { client.getSonicSimilarTracks(songId.removePrefix("subsonic:"), SOUNDS_ALIKE_COUNT) }
                .onFailure { if (it is kotlinx.coroutines.CancellationException) throw it }.getOrNull()
                // A server that can't score a match sends -1.
                ?.associate { "subsonic:${it.entry.id}" to it.similarity.coerceAtLeast(0.0) }
        }.orEmpty()

    // Servers without OpenSubsonic don't know the request, which counts as no lyrics.
    override suspend fun lyrics(songId: String): String? =
        client()?.let { client ->
            runCatching { client.getLyrics(songId.removePrefix("subsonic:")) }
                .onFailure { if (it is kotlinx.coroutines.CancellationException) throw it }.getOrNull()
        }

    override suspend fun streamUrl(songId: String): String? = client()?.streamUrl(songId.removePrefix("subsonic:"))

    private suspend fun client(): SubsonicApiClient? {
        val config = serverRepository.config(StreamingProtocol.SUBSONIC).first()
        if (!config.connected || config.serverUrl.isBlank()) return null
        val signIn = credentialStore.getSubsonicAppKey()?.let { SubsonicSignIn.AppKey(it) }
            ?: credentialStore.getSubsonicPassword()?.let { SubsonicSignIn.Password(config.username, it) }
            ?: return null
        return SubsonicApiClient(config.serverUrl, signIn)
    }
}

// Enough to carry on with, and short enough for the request's address.
private const val MAX_SAVED_QUEUE = 200
// A mix takes 20 songs at a time, so this leaves room for the ones skipped or already queued.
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
        releaseYear = album.year
    )
}
