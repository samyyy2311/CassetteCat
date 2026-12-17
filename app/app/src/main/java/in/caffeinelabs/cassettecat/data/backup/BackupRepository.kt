package `in`.caffeinelabs.cassettecat.data.backup

import `in`.caffeinelabs.cassettecat.data.library.SongMetadataOverridesRepository
import `in`.caffeinelabs.cassettecat.data.streaming.ServerSongs
import `in`.caffeinelabs.cassettecat.data.streaming.isSameAccountAs
import `in`.caffeinelabs.cassettecat.data.streaming.StreamingServerConfig
import `in`.caffeinelabs.cassettecat.data.streaming.ServerSwitch
import java.util.UUID
import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat
import android.net.Uri
import android.util.Base64
import `in`.caffeinelabs.cassettecat.data.download.DownloadSettingsRepository
import `in`.caffeinelabs.cassettecat.data.download.SongDownloadRepository
import `in`.caffeinelabs.cassettecat.data.library.FavoritesRepository
import `in`.caffeinelabs.cassettecat.data.library.LibraryFolderRepository
import `in`.caffeinelabs.cassettecat.data.library.Playlist
import `in`.caffeinelabs.cassettecat.data.library.PlaylistCoverStorage
import `in`.caffeinelabs.cassettecat.data.library.PlaylistCoverType
import `in`.caffeinelabs.cassettecat.data.library.PlaylistRepository
import `in`.caffeinelabs.cassettecat.data.library.Song
import `in`.caffeinelabs.cassettecat.data.library.local.LocalLibraryRepository
import `in`.caffeinelabs.cassettecat.data.playback.EqualizerSettingsRepository
import `in`.caffeinelabs.cassettecat.data.settings.AppPreferencesRepository
import `in`.caffeinelabs.cassettecat.data.settings.ExternalService
import `in`.caffeinelabs.cassettecat.data.settings.ServiceSettingsRepository
import `in`.caffeinelabs.cassettecat.data.stats.ListeningStatsRepository
import `in`.caffeinelabs.cassettecat.data.streaming.StreamingProtocol
import `in`.caffeinelabs.cassettecat.data.streaming.StreamingServerRepository
import `in`.caffeinelabs.cassettecat.data.streaming.sharedJson
import java.io.ByteArrayOutputStream
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

// A backup with years of plays and playlist covers runs to a few megabytes. The cap stops a wrongly picked
// video or disk image from being read into memory whole.
private const val MAX_BACKUP_BYTES = 64 * 1024 * 1024

private val restoreLock = Mutex()

// Excludes hardware-backed Keystore credentials (undecryptable across installs) and transient session state.
class BackupRepository(private val context: Context) {
    private val appPreferencesRepository = AppPreferencesRepository(context)
    private val serviceSettingsRepository = ServiceSettingsRepository(context)
    private val equalizerSettingsRepository = EqualizerSettingsRepository(context)
    private val favoritesRepository = FavoritesRepository(context)
    private val folderRepository = LibraryFolderRepository(context)
    private val playlistRepository = PlaylistRepository(context)
    private val statsRepository = ListeningStatsRepository(context)
    private val serverRepository = StreamingServerRepository(context)
    private val downloadSettingsRepository = DownloadSettingsRepository(context)
    private val coverStorage = PlaylistCoverStorage(context)

    // Waits for a restore under way, so it never saves half of one.
    suspend fun createBackup(): String = restoreLock.withLock { collectBackup() }

    private suspend fun collectBackup(): String = withContext(Dispatchers.IO) {
        val bundle = currentData()
        val named = bundle.localSongIds()
        val localSongs = localSongs().filter { it.id in named }
            .map { BackupSong(it.id, it.title, it.artist, it.album, it.durationMs) }
        sharedJson.encodeToString(bundle.copy(installId = installId(), localSongs = localSongs))
    }

    // Kept out of Android's own backups, so a phone set up from another one isn't taken for it.
    private fun installId(): String {
        val file = File(context.noBackupFilesDir, "install_id")
        return runCatching { file.readText() }.getOrNull()?.takeIf { it.isNotBlank() }
            ?: UUID.randomUUID().toString().also { file.writeText(it) }
    }

    private suspend fun currentData(): BackupBundle {
        val playlists = playlistRepository.playlists.first().map { playlist ->
            val coverImageBase64 = if (playlist.coverType == PlaylistCoverType.IMAGE) {
                playlist.coverValue?.let { path ->
                    runCatching { File(path).readBytes() }.getOrNull()?.let { Base64.encodeToString(it, Base64.NO_WRAP) }
                }
            } else {
                null
            }
            BackupPlaylist(
                id = playlist.id,
                name = playlist.name,
                songIds = playlist.songIds,
                coverType = playlist.coverType,
                coverValue = playlist.coverValue,
                coverImageBase64 = coverImageBase64,
                isSmart = playlist.isSmart,
                smartCriteria = playlist.smartCriteria
            )
        }

        val streamingServers = StreamingProtocol.entries.associate { protocol ->
            protocol.name to serverRepository.config(protocol).first()
        }

        return BackupBundle(
            createdAt = System.currentTimeMillis(),
            serviceSettings = serviceSettingsRepository.settings.first(),
            equalizer = equalizerSettingsRepository.levels.first(),
            favoriteIds = favoritesRepository.favoriteIds.first(),
            likedArtists = favoritesRepository.likedArtists.first(),
            folderFilter = folderRepository.folderFilterConfig.first(),
            playlists = playlists,
            listeningStatsMonthly = statsRepository.earlierMonthlyStats.first(),
            listeningMilestones = statsRepository.milestones.first(),
            listeningLog = statsRepository.listens.first(),
            streamingServers = streamingServers,
            appPreferences = appPreferencesRepository.exportForBackup(),
            downloadRules = downloadSettingsRepository.rules.first()
        )
    }

    private fun canReadMusic(): Boolean {
        val permission = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            Manifest.permission.READ_MEDIA_AUDIO
        } else {
            Manifest.permission.READ_EXTERNAL_STORAGE
        }
        return ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED
    }

    // Empty without access to the phone's music.
    private suspend fun localSongs(): List<Song> {
        LocalLibraryRepository.invalidateCache()
        return LocalLibraryRepository(context).allSongs()
    }

    // Null when the file can't be opened or is too large to be a backup.
    suspend fun readBackup(uri: Uri): String? = withContext(Dispatchers.IO) {
        runCatching {
            context.contentResolver.openInputStream(uri)?.use { input ->
                val bytes = ByteArrayOutputStream()
                val chunk = ByteArray(DEFAULT_BUFFER_SIZE)
                while (true) {
                    val read = input.read(chunk)
                    if (read < 0) break
                    bytes.write(chunk, 0, read)
                    if (bytes.size() > MAX_BACKUP_BYTES) return@use null
                }
                bytes.toString(Charsets.UTF_8.name())
            }
        }.getOrNull()
    }

    /**
     * Carries on if the screen is left, so it's never half restored. Fails with a [SecurityException] when the backup
     * names songs on the phone and the app may not read them. True when Offline Blackout Mode stays on, though the
     * backup had it off.
     */
    suspend fun restoreBackup(content: String): Result<Boolean> = withContext(Dispatchers.IO + NonCancellable) {
        restoreLock.withLock { restore(content) }
    }

    private suspend fun restore(content: String): Result<Boolean> =
        runCatching {
            val saved = sharedJson.decodeFromString<BackupBundle>(content)
            // Without the phone's songs to match, the likes and playlists would end up on whichever songs have those ids.
            if (saved.localSongIds().isNotEmpty() && !canReadMusic()) throw SecurityException("No access to the phone's music")
            val bundle = saved.withSongIdsOf(localSongs(), anotherInstall = saved.installId != installId())
            // The covers are the most there is to write, so a full disk stops this before anything has changed.
            val playlists = bundle.playlists.map { it.withSavedCover() }
            val startedAt = System.currentTimeMillis()
            val previous = currentData()
            val previousPlaylists = playlistRepository.playlists.first()
            val previousServerSongs = StreamingProtocol.entries.associateWith { ServerSongs.load(context, it) }
            val edits = SongMetadataOverridesRepository.getInstance(context)
            val previousEdits = edits.overrides.value
            val leaving = otherServers(bundle)
            val downloaded = SongDownloadRepository.getInstance(context).downloads.value.keys
            var left = false
            applyOrPutBack(
                apply = {
                    // Before the backup's own playlists and likes, whose songs are on its server.
                    leaving.forEach { (protocol, server) -> ServerSwitch.leaveLastServer(context, protocol, server) }
                    left = true
                    applySettings(bundle, puttingBack = false)
                    statsRepository.restore(bundle.listeningLog, bundle.listeningStatsMonthly, bundle.listeningMilestones)
                    playlistRepository.restore(playlists)
                },
                putBack = {
                    applySettings(previous, puttingBack = true)
                    playlistRepository.replaceAll(previousPlaylists)
                    edits.removeOverrides(edits.overrides.value.keys - previousEdits.keys)
                    edits.saveOverrides(previousEdits.values.toList())
                    previousServerSongs.forEach { (protocol, songs) -> if (songs != null) ServerSongs.save(context, protocol, songs) }
                    playlists.forEach { if (it.coverType == PlaylistCoverType.IMAGE) it.coverValue?.let(coverStorage::delete) }
                    // The most there is to write, so last: if a full disk stops it, the rest is back already.
                    statsRepository.replaceAll(previous.listeningLog, previous.listeningStatsMonthly, previous.listeningMilestones, keepSince = startedAt)
                },
                downloadsGone = { left && leaving.keys.any { protocol -> downloaded.any { it.startsWith(protocol.name.lowercase() + ":") } } }
            )
            previous.serviceSettings.offlineBlackoutMode && !bundle.serviceSettings.offlineBlackoutMode
        }

    /** Whether restoring [content] changes the music server, which removes the songs downloaded from the current one. */
    suspend fun changesServer(content: String): Boolean = withContext(Dispatchers.Default) {
        runCatching { otherServers(sharedJson.decodeFromString<BackupBundle>(content)).isNotEmpty() }.getOrDefault(false)
    }

    private suspend fun otherServers(bundle: BackupBundle): Map<StreamingProtocol, StreamingServerConfig> =
        StreamingProtocol.entries.mapNotNull { protocol ->
            val restored = bundle.streamingServers[protocol.name]?.takeIf { it.serverUrl.isNotBlank() } ?: return@mapNotNull null
            val last = ServerSwitch.lastServer(context, protocol) ?: return@mapNotNull null
            if (last.isSameAccountAs(restored)) null else protocol to restored
        }.toMap()

    private suspend fun applySettings(bundle: BackupBundle, puttingBack: Boolean) {
        bundle.appPreferences?.let { appPreferencesRepository.restoreFromBackup(it) }
        bundle.downloadRules?.let { downloadSettingsRepository.setRules(it.validated()) }

        // Blackout mode reads as every service being off, so each service's own choice is read without it.
        if (puttingBack || bundle.serviceSettings.offlineBlackoutMode) {
            serviceSettingsRepository.setOfflineBlackoutMode(bundle.serviceSettings.offlineBlackoutMode)
        }
        val services = bundle.serviceSettings.copy(offlineBlackoutMode = false)
        ExternalService.entries.forEach { service ->
            serviceSettingsRepository.setEnabled(service, services.isEnabled(service))
        }
        equalizerSettingsRepository.restore(bundle.equalizer)
        favoritesRepository.replaceAll(bundle.favoriteIds)
        bundle.likedArtists?.let { favoritesRepository.replaceLikedArtists(it) }
        folderRepository.setFolderFilter(bundle.folderFilter)
        bundle.streamingServers.forEach { (protocolName, config) ->
            runCatching { StreamingProtocol.valueOf(protocolName) }.getOrNull()?.let { protocol ->
                serverRepository.setConfig(protocol, config.copy(connected = puttingBack && config.connected))
            }
        }
    }

    private suspend fun BackupPlaylist.withSavedCover(): Playlist {
        val cover = if (coverType == PlaylistCoverType.IMAGE) {
            coverImageBase64
                ?.let { runCatching { Base64.decode(it, Base64.NO_WRAP) }.getOrNull() }
                ?.let { bytes -> coverStorage.restore(id, bytes) }
        } else {
            coverValue
        }
        return Playlist(
            id = id,
            name = name,
            songIds = songIds,
            coverType = if (cover == null) PlaylistCoverType.NONE else coverType,
            coverValue = cover,
            isSmart = isSmart,
            smartCriteria = smartCriteria
        )
    }
}
