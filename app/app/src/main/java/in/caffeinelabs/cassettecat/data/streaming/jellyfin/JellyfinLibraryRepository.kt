package `in`.caffeinelabs.cassettecat.data.streaming.jellyfin

import `in`.caffeinelabs.cassettecat.data.stats.parseTime
import `in`.caffeinelabs.cassettecat.data.library.LibraryRepository
import `in`.caffeinelabs.cassettecat.data.library.MusicSource
import `in`.caffeinelabs.cassettecat.data.library.Song
import `in`.caffeinelabs.cassettecat.data.streaming.CredentialStore
import `in`.caffeinelabs.cassettecat.data.streaming.SavedSong
import `in`.caffeinelabs.cassettecat.data.streaming.StreamingProtocol
import `in`.caffeinelabs.cassettecat.data.streaming.StreamingServerConfig
import `in`.caffeinelabs.cassettecat.data.streaming.StreamingServerRepository
import `in`.caffeinelabs.cassettecat.data.streaming.isSignedInAs
import androidx.core.net.toUri
import kotlinx.coroutines.flow.first

private data class JellyfinSession(val client: JellyfinApiClient, val userId: String, val accessToken: String)

class JellyfinLibraryRepository(
    private val serverRepository: StreamingServerRepository,
    private val credentialStore: CredentialStore
) : LibraryRepository {

    override suspend fun getSongs(): List<Song> {
        val session = session() ?: return emptyList()
        return session.client.allSongs(session.userId, session.accessToken)
    }

    override suspend fun setFavorite(songId: String, favorite: Boolean, account: StreamingServerConfig?): Boolean {
        val session = session(account) ?: return false
        val rawId = songId.removePrefix("jellyfin:")
        session.client.setFavorite(session.userId, rawId, session.accessToken, favorite)
        return true
    }

    override suspend fun lyrics(songId: String): String? = session()?.let { session ->
        runCatching { session.client.getLyrics(songId.removePrefix("jellyfin:"), session.accessToken) }
            .onFailure { if (it is kotlinx.coroutines.CancellationException) throw it }.getOrNull()
    }

    override suspend fun streamUrl(songId: String): String? =
        session()?.let { it.client.streamUrl(songId.removePrefix("jellyfin:"), it.accessToken) }

    override suspend fun fromSaved(saved: List<SavedSong>): List<Song> {
        val (client, _, token) = session() ?: return emptyList()
        return saved.map { song ->
            song.toSong(MusicSource.Jellyfin, client.streamUrl(song.id.removePrefix("jellyfin:"), token).toUri(), song.artId?.let { client.imageUrl(it, token).toUri() })
        }
    }

    private suspend fun session(account: StreamingServerConfig? = null): JellyfinSession? {
        val config = serverRepository.config(StreamingProtocol.JELLYFIN).first()
        val accessToken = credentialStore.getJellyfinAccessToken()
        val userId = config.userId
        if (!config.isSignedInAs(account) || accessToken == null || userId == null) {
            return null
        }
        val client = JellyfinApiClient(config.serverUrl, serverRepository.deviceId())
        return JellyfinSession(client, userId, accessToken)
    }
}

internal suspend fun JellyfinApiClient.allSongs(userId: String, accessToken: String): List<Song> =
    getAllAudioItems(userId, accessToken).map { it.toSong(this, accessToken) }

private fun JellyfinItem.toSong(client: JellyfinApiClient, accessToken: String): Song {
    val artItemId = if (ImageTags?.Primary != null) Id else AlbumId
    val effectiveAlbum = (Album?.trim()?.ifBlank { null } ?: Name).trim()
    val effectiveArtist = (AlbumArtist?.trim()?.ifBlank { null }
        ?: Artists.firstOrNull()?.trim()?.ifBlank { null }
        ?: "Unknown artist").trim()
    val computedAlbumId = if (!Album.isNullOrBlank()) {
        "jellyfin:${effectiveArtist.lowercase()}:${effectiveAlbum.lowercase()}"
    } else {
        "jellyfin:${AlbumId ?: Id}"
    }
    return Song(
        id = "jellyfin:$Id",
        title = Name,
        artist = effectiveArtist,
        album = effectiveAlbum,
        albumId = computedAlbumId,
        durationMs = (RunTimeTicks ?: 0) / 10_000,
        contentUri = client.streamUrl(Id, accessToken).toUri(),
        source = MusicSource.Jellyfin,
        artUri = artItemId?.let { client.imageUrl(it, accessToken).toUri() },
        isFavorite = UserData?.IsFavorite ?: false,
        genres = Genres,
        releaseYear = ProductionYear?.takeIf { it > 0 },
        dateAddedMs = DateCreated?.let(::parseTime) ?: 0L,
        filePath = Path,
        trackNumber = IndexNumber?.takeIf { it > 0 },
        discNumber = ParentIndexNumber?.takeIf { it > 0 }
    )
}
