package `in`.caffeinelabs.cassettecat.data.streaming

import android.content.Context
import android.net.Uri
import `in`.caffeinelabs.cassettecat.data.backup.BackupSong
import `in`.caffeinelabs.cassettecat.data.backup.closestTo
import `in`.caffeinelabs.cassettecat.data.download.SongDownloadRepository
import `in`.caffeinelabs.cassettecat.data.library.FavoritesRepository
import `in`.caffeinelabs.cassettecat.data.library.LibraryRepository
import `in`.caffeinelabs.cassettecat.data.library.MusicSource
import `in`.caffeinelabs.cassettecat.data.library.PlaylistRepository
import `in`.caffeinelabs.cassettecat.data.library.Song
import `in`.caffeinelabs.cassettecat.data.library.SongMetadataOverridesRepository
import `in`.caffeinelabs.cassettecat.data.library.serverLikes
import `in`.caffeinelabs.cassettecat.data.library.songMatchKey
import `in`.caffeinelabs.cassettecat.data.stats.ListeningStatsRepository
import java.io.File
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/** Likes, playlists and plays hold only a song's id, which means nothing on another server. */
@Serializable
internal data class ServerSongs(val server: StreamingServerConfig, val songs: List<BackupSong>, val library: List<SavedSong> = emptyList()) {
    companion object {
        private val saving = Mutex()
        private val _saves = MutableStateFlow(0)

        /** Changes with every save, for whoever looked songs up before one. */
        val saves: StateFlow<Int> = _saves.asStateFlow()

        private fun file(context: Context, protocol: StreamingProtocol) = File(context.filesDir, "server_songs_${protocol.name}.json")

        suspend fun load(context: Context, protocol: StreamingProtocol): ServerSongs? = withContext(Dispatchers.IO) {
            runCatching { sharedJson.decodeFromString<ServerSongs>(file(context, protocol).readText()) }.getOrNull()
        }

        suspend fun save(context: Context, protocol: StreamingProtocol, server: StreamingServerConfig, songs: List<Song>, partial: Boolean = false) =
            withContext(Dispatchers.IO) {
                val loaded = songs.map { BackupSong(it.id, it.title, it.artist, it.album, it.durationMs) }
                val before = if (partial) load(context, protocol)?.takeIf { it.server.isSameAccountAs(server) } else null
                val library = songs.map(Song::saved).let { saved -> saved + before?.library.orEmpty().filterNot { old -> saved.any { it.id == old.id } } }
                save(context, protocol, ServerSongs(server, withMissingNames(loaded, before?.songs.orEmpty()), library))
            }

        suspend fun save(context: Context, protocol: StreamingProtocol, named: ServerSongs) =
            withContext(Dispatchers.IO) {
                val file = file(context, protocol)
                val next = File(file.path + ".new")
                saving.withLock {
                    next.writeText(sharedJson.encodeToString(named))
                    if (!next.renameTo(file)) throw IOException("Couldn't save the server's song names")
                }
                _saves.update { it + 1 }
            }
    }
}

/** Without addresses to play from, as saved at the last library load. */
internal suspend fun savedServerSongs(context: Context, servers: StreamingServerRepository): List<Song> =
    StreamingProtocol.entries.flatMap { protocol ->
        val source = if (protocol == StreamingProtocol.SUBSONIC) MusicSource.Subsonic else MusicSource.Jellyfin
        ServerSongs.load(context, protocol).ofAccount(servers.config(protocol).first(), source, Uri.EMPTY)
    }

/** They have no address to play from yet. */
internal fun ServerSongs?.ofAccount(current: StreamingServerConfig, source: MusicSource, noAddress: Uri): List<Song> =
    if (this == null || !current.connected || !server.isSameAccountAs(current)) emptyList()
    else songs.map { Song(it.id, it.title, it.artist, it.album, it.album, it.durationMs, noAddress, source) }

/** The whole library as last loaded, if [current] is still the account it came from. */
internal fun ServerSongs?.libraryOf(current: StreamingServerConfig): List<SavedSong> =
    if (this == null || !current.connected || !server.isSameAccountAs(current)) emptyList() else library

/** A server song as last loaded, without the signed-in links, which are made again from the account when it's read. */
@Serializable
data class SavedSong(
    val id: String,
    val title: String,
    val artist: String,
    val album: String,
    val albumId: String,
    val durationMs: Long,
    val artId: String? = null,
    val isFavorite: Boolean = false,
    val genres: List<String> = emptyList(),
    val releaseYear: Int? = null,
    val filePath: String? = null,
    val trackNumber: Int? = null,
    val discNumber: Int? = null,
    val dateAddedMs: Long = 0L
) {
    internal fun toSong(source: MusicSource, contentUri: Uri, artUri: Uri?) = Song(
        id, title, artist, album, albumId, durationMs, contentUri, source, artUri, isFavorite, genres, releaseYear,
        dateAddedMs = dateAddedMs, filePath = filePath, trackNumber = trackNumber, discNumber = discNumber
    )
}

internal fun Song.saved() =
    SavedSong(id, title, artist, album, albumId, durationMs, coverId(artUri?.toString()), isFavorite, genres, releaseYear, filePath, trackNumber, discNumber, dateAddedMs)

// Subsonic names the cover by its id parameter, Jellyfin by the item in its path.
internal fun coverId(link: String?): String? {
    val url = link?.toHttpUrlOrNull() ?: return null
    val items = url.pathSegments.indexOf("Items")
    return url.queryParameter("id") ?: url.pathSegments.getOrNull(items + 1)?.takeIf { items >= 0 }
}

/** The names just [loaded], and those [known] before for songs that were left out this time. */
internal fun withMissingNames(loaded: List<BackupSong>, known: List<BackupSong>): List<BackupSong> {
    val ids = loaded.mapTo(HashSet()) { it.id }
    return loaded + known.filterNot { it.id in ids }
}

internal fun StreamingServerConfig.isSameAccountAs(other: StreamingServerConfig): Boolean {
    fun StreamingServerConfig.places() = listOf(serverUrl, awayUrl).filter { it.isNotBlank() }
        .map { address -> address.trimEnd('/').let { it.toHttpUrlOrNull()?.toString() ?: it } }
    return username.equals(other.username, ignoreCase = true) && places().any { it in other.places() } &&
        (serverId == null || other.serverId == null || serverId == other.serverId)
}

/**
 * Sends the like to [library]'s server, then runs [save]. Fails if the server didn't take it, or if another account was
 * signed in to while it waited for other likes.
 * Songs from a listening room or the computer have no account here, so they're saved at once.
 */
internal suspend fun StreamingServerRepository.savingLike(
    songId: String,
    liked: Boolean,
    library: LibraryRepository?,
    account: StreamingServerConfig? = null,
    save: suspend () -> Unit
) {
    val protocol = StreamingProtocol.entries.firstOrNull { songId.startsWith("${it.name.lowercase()}:") } ?: return save()
    val before = config(protocol).first()
    serverLikes.withLock {
        if (!config(protocol).first().isStill(before)) throw IOException("Another account was signed in to")
        // The server's likes replace the phone's on refresh, so it takes the like first.
        if (library?.setFavorite(songId, liked, account) == false) throw IOException("Not signed in to this song's account")
        save()
    }
}

// Signed out has no address to compare.
internal fun StreamingServerConfig.isStill(before: StreamingServerConfig) = this == before || isSameAccountAs(before)

/** Any account when [account] is null. */
internal fun StreamingServerConfig.isSignedInAs(account: StreamingServerConfig?) =
    connected && serverUrl.isNotBlank() && (account == null || isSameAccountAs(account))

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

    fun isSetAside(id: String) = id.startsWith(setAside)

    /** Whether [id] still names the same song. One missing from the saved names is checked by the title its download kept. */
    fun isSameSong(id: String, downloadedTitle: String? = null): Boolean {
        val now = byId[id] ?: return false
        val was = old[id] ?: return downloadedTitle != null && downloadedTitle.trim().equals(now.title.trim(), ignoreCase = true)
        return songMatchKey(now.title, now.artist) == songMatchKey(was.title, was.artist)
    }

    /** Downloads that have to go: all of the old server's, or at the same server only those whose id now names another song. */
    fun leavingDownloads(downloadedTitle: (String) -> String?): (String) -> Boolean = { id ->
        isFrom(id) && !(sameSongs && isSameSong(id, downloadedTitle(id)))
    }

    /** A song set aside earlier that this server has goes to its id here; every other id stays as it is. */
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
    val downloads: Int,
    /** False when there's nothing to ask about, but an unlike the computer hasn't heard of may have to go along. */
    val asks: Boolean = true
) {
    suspend fun moveLikes() = FavoritesRepository(context).moveToServer(match::isFrom, match::newId, match::isInLibrary)

    suspend fun apply() {
        // First, as it can be refused, and nothing else has changed yet.
        val downloads = SongDownloadRepository.getInstance(context)
        val leaving = match.leavingDownloads(downloads::savedTitle)
        if (downloads.downloads.value.keys.any(leaving)) downloads.removeFromOldServer(leaving)
        SongMetadataOverridesRepository.getInstance(context).changeSongIds(match::newId)
        PlaylistRepository(context).changeSongIds(match::newId)
        ListeningStatsRepository(context).changeSongIds(
            ofListen = { listen -> listen.songId?.let { match.newId(it, listen.title, listen.artist, listen.album) } },
            ofTotal = match::newId
        )
        moveLikes()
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

        /**
         * A restore leaves a server before the next one's songs are known, so they're looked for whenever its [library]
         * brings new ones. Returns the likes found again, which still have to be sent to the server.
         */
        suspend fun findSetAside(context: Context, protocol: StreamingProtocol, library: List<Song>): Set<String> {
            val match = ServerSongMatch("${protocol.name.lowercase()}:", emptyList(), library)
            // On every load, not only when the library changed, so a like set aside earlier still comes back.
            val liked = FavoritesRepository(context).findAgain(match::isSetAside, match::foundAgain)
            val known = ServerSongs.load(context, protocol)?.songs?.associate { it.id to songMatchKey(it.title, it.artist) } ?: return liked
            if (library.all { known[it.id] == songMatchKey(it.title, it.artist) }) return liked
            SongMetadataOverridesRepository.getInstance(context).changeSongIds(match::foundAgain)
            PlaylistRepository(context).changeSongIds(match::foundAgain)
            ListeningStatsRepository(context).changeSongIds(ofListen = { it.songId?.let(match::foundAgain) }, ofTotal = match::foundAgain)
            return liked
        }

        /** Null for the same server. */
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
            if (match.sameSongs && last.username.equals(server.username, ignoreCase = true)) {
                // An id that names another song on this server would otherwise download it under the old song.
                val downloads = SongDownloadRepository.getInstance(context)
                val leaving = match.leavingDownloads(downloads::savedTitle)
                if (downloads.downloads.value.keys.any(leaving)) downloads.removeFromOldServer(leaving)
                return@withContext null
            }

            val likes = FavoritesRepository(context).favoriteIds.first()
            val inPlaylists = PlaylistRepository(context).playlists.first().flatMap { it.songIds }
            val stats = ListeningStatsRepository(context)
            val played = stats.listens.first().any { it.songId?.let(match::isFrom) == true } ||
                stats.earlierMonthlyStats.first().values.any { month -> month.songPlayCounts.keys.any(match::isFrom) }
            val named = (likes + inPlaylists).filter(match::isFrom)
            val edited = SongMetadataOverridesRepository.getInstance(context).overrides.value.keys.any(match::isFrom)
            val downloads = SongDownloadRepository.getInstance(context).let { it.downloads.value.keys.count(match.leavingDownloads(it::savedTitle)) }
            val asks = named.isNotEmpty() || downloads > 0 || played || edited
            ServerSwitch(context, protocol, server, songs, match, named.size, named.count { match.isInLibrary(match.newId(it)) }, downloads, asks)
        }
    }
}
