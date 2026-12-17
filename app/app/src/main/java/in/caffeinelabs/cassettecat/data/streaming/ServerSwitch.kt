package `in`.caffeinelabs.cassettecat.data.streaming

import android.content.Context
import android.net.Uri
import `in`.caffeinelabs.cassettecat.data.backup.BackupSong
import `in`.caffeinelabs.cassettecat.data.backup.closestTo
import `in`.caffeinelabs.cassettecat.data.download.SongDownloadRepository
import `in`.caffeinelabs.cassettecat.data.library.FavoritesRepository
import `in`.caffeinelabs.cassettecat.data.library.MusicSource
import `in`.caffeinelabs.cassettecat.data.library.PlaylistRepository
import `in`.caffeinelabs.cassettecat.data.library.Song
import `in`.caffeinelabs.cassettecat.data.library.SongMetadataOverridesRepository
import `in`.caffeinelabs.cassettecat.data.library.songMatchKey
import `in`.caffeinelabs.cassettecat.data.stats.ListeningStatsRepository
import java.io.File
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/** Likes, playlists and plays hold only a song's id, which means nothing on another server. */
@Serializable
internal data class ServerSongs(val server: StreamingServerConfig, val songs: List<BackupSong>) {
    companion object {
        private val saving = Mutex()

        private fun file(context: Context, protocol: StreamingProtocol) = File(context.filesDir, "server_songs_${protocol.name}.json")

        suspend fun load(context: Context, protocol: StreamingProtocol): ServerSongs? = withContext(Dispatchers.IO) {
            runCatching { sharedJson.decodeFromString<ServerSongs>(file(context, protocol).readText()) }.getOrNull()
        }

        suspend fun save(context: Context, protocol: StreamingProtocol, server: StreamingServerConfig, songs: List<Song>, partial: Boolean = false) =
            withContext(Dispatchers.IO) {
                val loaded = songs.map { BackupSong(it.id, it.title, it.artist, it.album, it.durationMs) }
                val known = if (partial) load(context, protocol)?.takeIf { it.server.isSameAccountAs(server) }?.songs.orEmpty() else emptyList()
                save(context, protocol, ServerSongs(server, withMissingNames(loaded, known)))
            }

        suspend fun save(context: Context, protocol: StreamingProtocol, named: ServerSongs) =
            withContext(Dispatchers.IO) {
                val file = file(context, protocol)
                val next = File(file.path + ".new")
                saving.withLock {
                    next.writeText(sharedJson.encodeToString(named))
                    if (!next.renameTo(file)) throw IOException("Couldn't save the server's song names")
                }
            }
    }
}

/** They have no address to play from yet. */
internal fun ServerSongs?.ofAccount(current: StreamingServerConfig, source: MusicSource, noAddress: Uri): List<Song> =
    if (this == null || !current.connected || !server.isSameAccountAs(current)) emptyList()
    else songs.map { Song(it.id, it.title, it.artist, it.album, it.album, it.durationMs, noAddress, source) }

internal fun withMissingNames(loaded: List<BackupSong>, known: List<BackupSong>): List<BackupSong> {
    val ids = loaded.mapTo(HashSet()) { it.id }
    return loaded + known.filterNot { it.id in ids }
}

internal fun StreamingServerConfig.isSameAccountAs(other: StreamingServerConfig): Boolean {
    fun StreamingServerConfig.places() = listOf(serverUrl, awayUrl).filter { it.isNotBlank() }
        .map { address -> address.trimEnd('/').let { it.toHttpUrlOrNull()?.toString() ?: it } }
    return username.equals(other.username, ignoreCase = true) && places().any { it in other.places() }
}

/** Ids start with [prefix] on both. */
internal class ServerSongMatch(private val prefix: String, oldSongs: List<BackupSong>, library: List<Song>) {
    private val old = oldSongs.associateBy { it.id }
    private val byId = library.associateBy { it.id }
    private val byKey = library.groupBy { songMatchKey(it.title, it.artist) }
    private val setAside = "song:$prefix"

    /** The same server at a new address, where ids still match. */
    val sameSongs: Boolean = run {
        val shared = old.values.filter { it.id in byId }
        val same = shared.count { song -> byId.getValue(song.id).let { songMatchKey(it.title, it.artist) } == songMatchKey(song.title, song.artist) }
        same > 0 && same * 10 >= shared.size * 9 && same * 2 >= old.size
    }

    fun isFrom(id: String) = id.startsWith(prefix) || id.startsWith(setAside)

    fun isInLibrary(id: String) = id in byId

    fun foundAgain(id: String) = if (id.startsWith(setAside)) newId(id) else id

    /** Missing songs are set aside under title and artist, so a later server can find them again. */
    fun newId(id: String, named: BackupSong? = old[id]): String {
        if (id.startsWith(setAside)) return byKey[id.removePrefix(setAside)]?.first()?.id ?: id
        if (sameSongs || !id.startsWith(prefix)) return id
        val key = named?.let { songMatchKey(it.title, it.artist) }
        return byKey[key]?.closestTo(named!!)?.id
            ?: if (key != null || id in byId) setAside + (key ?: id) else id
    }

    /** Uses what the play names, as it can be from an older server. */
    fun newId(id: String, title: String, artist: String, album: String): String =
        newId(id, old[id]?.takeIf { songMatchKey(it.title, it.artist) == songMatchKey(title, artist) } ?: BackupSong(id, title, artist, album))
}

/** Worked out before changing anything, so it can be asked about first. */
internal class ServerSwitch private constructor(
    private val context: Context,
    private val protocol: StreamingProtocol,
    private val server: StreamingServerConfig,
    private val library: List<Song>,
    private val match: ServerSongMatch,
    val total: Int,
    val found: Int,
    val downloads: Int
) {
    suspend fun apply() {
        // First, as it can be refused before anything changes.
        if (!match.sameSongs) SongDownloadRepository.getInstance(context).removeFromOldServer(match::isFrom)
        SongMetadataOverridesRepository.getInstance(context).changeSongIds(match::newId)
        PlaylistRepository(context).changeSongIds(match::newId)
        ListeningStatsRepository(context).changeSongIds(
            ofListen = { listen -> listen.songId?.let { match.newId(it, listen.title, listen.artist, listen.album) } },
            ofTotal = match::newId
        )
        FavoritesRepository(context).moveToServer(match::isFrom, match::newId, match::isInLibrary)
        ServerSongs.save(context, protocol, server, library)
    }

    companion object {
        suspend fun lastServer(context: Context, protocol: StreamingProtocol): StreamingServerConfig? =
            StreamingServerRepository(context).config(protocol).first().takeIf { it.serverUrl.isNotBlank() }
                ?: ServerSongs.load(context, protocol)?.server

        /** Before signing in, so every song of the last one is set aside. */
        suspend fun leaveLastServer(context: Context, protocol: StreamingProtocol, server: StreamingServerConfig) {
            val match = ServerSongMatch("${protocol.name.lowercase()}:", ServerSongs.load(context, protocol)?.songs.orEmpty(), emptyList())
            ServerSwitch(context, protocol, server, emptyList(), match, total = 0, found = 0, downloads = 0).apply()
        }

        /** A restore leaves a server before the next one's songs are known. */
        suspend fun findSetAside(context: Context, protocol: StreamingProtocol, library: List<Song>) {
            if (ServerSongs.load(context, protocol)?.songs?.isEmpty() != true) return
            val match = ServerSongMatch("${protocol.name.lowercase()}:", emptyList(), library)
            SongMetadataOverridesRepository.getInstance(context).changeSongIds(match::foundAgain)
            PlaylistRepository(context).changeSongIds(match::foundAgain)
            ListeningStatsRepository(context).changeSongIds(ofListen = { it.songId?.let(match::foundAgain) }, ofTotal = match::foundAgain)
        }

        /** Null for the same server, or when nothing belongs to the last one. */
        suspend fun prepare(
            context: Context,
            protocol: StreamingProtocol,
            server: StreamingServerConfig,
            library: suspend () -> List<Song>
        ): ServerSwitch? = withContext(Dispatchers.Default) {
            val saved = ServerSongs.load(context, protocol)
            val last = lastServer(context, protocol) ?: return@withContext null
            if (last.isSameAccountAs(server)) return@withContext null

            val prefix = "${protocol.name.lowercase()}:"
            val songs = library()
            val match = ServerSongMatch(prefix, saved?.takeIf { it.server.isSameAccountAs(last) }?.songs.orEmpty(), songs)
            if (match.sameSongs && last.username.equals(server.username, ignoreCase = true)) return@withContext null

            val likes = FavoritesRepository(context).favoriteIds.first()
            val inPlaylists = PlaylistRepository(context).playlists.first().flatMap { it.songIds }
            val stats = ListeningStatsRepository(context)
            val played = stats.listens.first().any { it.songId?.let(match::isFrom) == true } ||
                stats.earlierMonthlyStats.first().values.any { month -> month.songPlayCounts.keys.any(match::isFrom) }
            val named = (likes + inPlaylists).filter(match::isFrom)
            val edited = SongMetadataOverridesRepository.getInstance(context).overrides.value.keys.any(match::isFrom)
            val downloads = if (match.sameSongs) 0 else SongDownloadRepository.getInstance(context).downloads.value.keys.count(match::isFrom)
            if (named.isEmpty() && downloads == 0 && !played && !edited) return@withContext null
            ServerSwitch(context, protocol, server, songs, match, named.size, named.count { match.isInLibrary(match.newId(it)) }, downloads)
        }
    }
}
