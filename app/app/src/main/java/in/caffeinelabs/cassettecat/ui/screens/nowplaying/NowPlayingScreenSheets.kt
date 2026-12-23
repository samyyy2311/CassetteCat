package `in`.caffeinelabs.cassettecat.ui.screens.nowplaying

import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import androidx.core.content.FileProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import `in`.caffeinelabs.cassettecat.R as AppR
import `in`.caffeinelabs.cassettecat.data.download.SongDownloadRepository
import `in`.caffeinelabs.cassettecat.data.library.MusicSource
import `in`.caffeinelabs.cassettecat.data.library.Playlist
import `in`.caffeinelabs.cassettecat.data.library.Song
import `in`.caffeinelabs.cassettecat.data.listeningroom.ListeningRoomState
import `in`.caffeinelabs.cassettecat.data.playback.LyricLine
import `in`.caffeinelabs.cassettecat.data.streaming.sharedHttpClient
import `in`.caffeinelabs.cassettecat.ui.playback.PlaybackViewModel
import `in`.caffeinelabs.cassettecat.ui.screens.library.OnlineAlbumCoverSearchSheet
import `in`.caffeinelabs.cassettecat.ui.screens.library.PlaylistNameSheet
import `in`.caffeinelabs.cassettecat.ui.screens.library.SongTagEditorSheet
import `in`.caffeinelabs.cassettecat.ui.util.openSettings
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.Request

@Stable
internal class NowPlayingSheetState {
    var showMenu by mutableStateOf(false)
    var showGoToMenu by mutableStateOf(false)
    var showPlaylistPicker by mutableStateOf(false)
    var showSleepTimerPicker by mutableStateOf(false)
    var showCredits by mutableStateOf(false)
    var showOutputPicker by mutableStateOf(false)
    var showListeningRoom by mutableStateOf(false)
    var showPlaybackSpeed by mutableStateOf(false)
    var showScreenshotSuggestion by mutableStateOf(false)
    var showSaveQueue by mutableStateOf(false)
    var showTagEditor by mutableStateOf(false)
    var showCoverSearch by mutableStateOf(false)
}

@Composable
internal fun rememberNowPlayingSheetState(): NowPlayingSheetState = remember { NowPlayingSheetState() }

@Composable
internal fun NowPlayingScreenSheetsHost(
    song: Song?,
    isFavorite: Boolean,
    sleepTimerEndMs: Long?,
    playlists: List<Playlist>,
    queueSongs: List<Song>,
    listeningRoom: ListeningRoomState,
    playbackViewModel: PlaybackViewModel,
    downloadRepository: SongDownloadRepository,
    context: Context,
    sheetState: NowPlayingSheetState,
    onNavigateToArtist: (String) -> Unit,
    onNavigateToAlbum: (String) -> Unit,
    onNavigateToPlaylist: (String) -> Unit,
    onNavigateToEqualizer: () -> Unit = {},
    onSaveQueue: (String, List<String>) -> Unit,
    syncedLyrics: List<LyricLine>? = null,
    fallbackLyrics: String? = null,
    onActiveViewChange: (NowPlayingView) -> Unit = {},
    onNavigateToDriveMode: () -> Unit = {}
) {
    val scope = rememberCoroutineScope()
    val movingCovers by remember { MovingCovers.all(context) }.collectAsStateWithLifecycle()
    LaunchedEffect(song?.movingCoverKey) { song?.let { MovingCovers.moveOldKey(context, it) } }
    var movingCoverAlbum by rememberSaveable { mutableStateOf<String?>(null) }
    val pickMovingCover = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        val album = movingCoverAlbum
        movingCoverAlbum = null
        if (uri != null && album != null) MovingCovers.set(context, album, uri)
    }

    if (sheetState.showMenu) {
        song?.let { currentSong ->
            val playbackSpeed by playbackViewModel.playbackSpeed.collectAsStateWithLifecycle()
            val instantMixSeed by playbackViewModel.instantMixSeed.collectAsStateWithLifecycle()
            val canLike by playbackViewModel.canLikeCurrentSong.collectAsStateWithLifecycle()
            NowPlayingActionsSheet(
                song = currentSong,
                isFavorite = isFavorite,
                sleepTimerEndMs = sleepTimerEndMs,
                listeningRoomState = listeningRoom,
                playbackSpeed = playbackSpeed,
                onToggleFavorite = playbackViewModel::toggleFavoriteForCurrentSong.takeIf { canLike },
                onShare = { sheetState.showScreenshotSuggestion = true },
                onShareFile = { scope.launch { shareAudioFile(context, currentSong) } },
                onAddToQueue = { playbackViewModel.addToUpNext(listOf(currentSong)) },
                instantMixOn = instantMixSeed != null,
                onToggleInstantMix = { playbackViewModel.toggleInstantMix(currentSong) },
                onDownload = { downloadRepository.download(currentSong) },
                onOpenCredits = { sheetState.showCredits = true },
                onOpenOutputPicker = { sheetState.showOutputPicker = true },
                onOpenEqualizer = onNavigateToEqualizer,
                onOpenTagEditor = { sheetState.showTagEditor = true },
                onOpenListeningRoom = { sheetState.showListeningRoom = true },
                onOpenPlaybackSpeed = { sheetState.showPlaybackSpeed = true },
                onOpenSleepTimer = { sheetState.showSleepTimerPicker = true },
                onOpenDriveMode = onNavigateToDriveMode,
                onSearchCoverOnline = { sheetState.showCoverSearch = true },
                hasMovingCover = currentSong.movingCoverKey in movingCovers,
                onPickMovingCover = {
                    movingCoverAlbum = currentSong.movingCoverKey
                    // Moving GIF and WebP need Android 9's image decoder.
                    val types = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) arrayOf("video/mp4", "image/gif", "image/webp") else arrayOf("video/mp4")
                    pickMovingCover.launch(types)
                },
                onRemoveMovingCover = { MovingCovers.remove(context, currentSong.movingCoverKey) },
                onDismiss = { sheetState.showMenu = false }
            )
        }
    }
    if (sheetState.showSaveQueue) {
        PlaylistNameSheet(
            title = stringResource(AppR.string.now_playing_save_queue),
            initialName = "",
            onConfirm = { name ->
                onSaveQueue(name, queueSongs.map { it.id })
                sheetState.showSaveQueue = false
            },
            onDismiss = { sheetState.showSaveQueue = false }
        )
    }
    if (sheetState.showPlaybackSpeed) {
        val playbackSpeed by playbackViewModel.playbackSpeed.collectAsStateWithLifecycle()
        val playbackPitch by playbackViewModel.playbackPitch.collectAsStateWithLifecycle()
        PlaybackSpeedSheet(
            currentSpeed = playbackSpeed,
            currentPitch = playbackPitch,
            onSelectSpeed = { playbackViewModel.setPlaybackSpeed(it) },
            onSelectPitch = { playbackViewModel.setPlaybackPitch(it) },
            onDismiss = { sheetState.showPlaybackSpeed = false }
        )
    }
    if (sheetState.showGoToMenu) {
        song?.let { currentSong ->
            NowPlayingGoToSheet(
                song = currentSong,
                playlists = playlists,
                onNavigateToArtist = { artist ->
                    sheetState.showGoToMenu = false
                    onNavigateToArtist(artist)
                },
                onNavigateToAlbum = { albumId ->
                    sheetState.showGoToMenu = false
                    onNavigateToAlbum(albumId)
                },
                onNavigateToPlaylist = { playlistId ->
                    sheetState.showGoToMenu = false
                    onNavigateToPlaylist(playlistId)
                },
                onOpenPlaylistPicker = {
                    sheetState.showGoToMenu = false
                    sheetState.showPlaylistPicker = true
                },
                onSearchCoverOnline = {
                    sheetState.showGoToMenu = false
                    sheetState.showCoverSearch = true
                },
                onDismiss = { sheetState.showGoToMenu = false }
            )
        }
    }
    if (sheetState.showPlaylistPicker) {
        NowPlayingPlaylistPicker(
            playlists = playlists,
            onSelect = { playlistId ->
                sheetState.showPlaylistPicker = false
                onNavigateToPlaylist(playlistId)
            },
            onDismiss = { sheetState.showPlaylistPicker = false }
        )
    }
    if (sheetState.showSleepTimerPicker) {
        SleepTimerPickerSheet(
            currentEndMs = sleepTimerEndMs,
            onSelect = { durationMs ->
                playbackViewModel.startSleepTimer(durationMs)
                sheetState.showSleepTimerPicker = false
            },
            onCancel = {
                playbackViewModel.cancelSleepTimer()
                sheetState.showSleepTimerPicker = false
            },
            onDismiss = { sheetState.showSleepTimerPicker = false }
        )
    }
    if (sheetState.showCredits) {
        song?.let { currentSong ->
            SongCreditsSheet(song = currentSong, onDismiss = { sheetState.showCredits = false })
        }
    }
    if (sheetState.showCoverSearch) {
        song?.let { currentSong ->
            OnlineAlbumCoverSearchSheet(
                initialAlbum = currentSong.album,
                initialArtist = currentSong.artist,
                albumId = currentSong.albumId,
                onDismiss = { sheetState.showCoverSearch = false }
            )
        }
    }
    if (sheetState.showOutputPicker) {
        AudioOutputSheet(
            onOpenBluetoothSettings = {
                sheetState.showOutputPicker = false
                openSettings(context, Intent(Settings.ACTION_BLUETOOTH_SETTINGS))
            },
            onDismiss = { sheetState.showOutputPicker = false }
        )
    }
    if (sheetState.showListeningRoom) {
        val soundOffsetMs by playbackViewModel.roomSoundOffsetMs.collectAsStateWithLifecycle()
        ListeningRoomSheet(
            state = listeningRoom,
            soundOffsetMs = soundOffsetMs,
            onSoundOffset = playbackViewModel::setRoomSoundOffset,
            onStart = playbackViewModel::startListeningRoom,
            onFindNearby = playbackViewModel::findNearbyListeningRooms,
            onJoin = playbackViewModel::joinListeningRoom,
            onJoinManual = playbackViewModel::joinListeningRoomManually,
            onLeave = playbackViewModel::leaveListeningRoom,
            onDismiss = {
                sheetState.showListeningRoom = false
                playbackViewModel.stopFindingNearbyListeningRooms()
            }
        )
    }
    if (sheetState.showScreenshotSuggestion) {
        song?.let { currentSong ->
            val positionMs by playbackViewModel.positionMs.collectAsStateWithLifecycle()
            ScreenshotShareSheet(
                song = currentSong,
                syncedLyrics = syncedLyrics,
                fallbackLyrics = fallbackLyrics,
                currentPositionMs = positionMs,
                onDismiss = { sheetState.showScreenshotSuggestion = false },
                onOpenFullLyricEditor = {
                    sheetState.showScreenshotSuggestion = false
                    onActiveViewChange(NowPlayingView.LYRICS)
                }
            )
        }
    }
    if (sheetState.showTagEditor) {
        song?.let { currentSong ->
            SongTagEditorSheet(
                songs = listOf(currentSong),
                onDismiss = { sheetState.showTagEditor = false },
                onSaved = { updated -> updated.forEach(playbackViewModel::updateSongMetadata) }
            )
        }
    }
}

private suspend fun shareAudioFile(context: Context, song: Song) {
    if (song.source == MusicSource.Local) {
        launchAudioShareIntent(context, song, song.contentUri)
        return
    }

    Toast.makeText(
        context,
        context.getString(AppR.string.now_playing_share_preparing, song.title),
        Toast.LENGTH_SHORT
    ).show()
    val shareUri = withContext(Dispatchers.IO) {
        runCatching {
            sharedHttpClient.newCall(Request.Builder().url(song.contentUri.toString()).build()).execute().use { response ->
                if (!response.isSuccessful) return@runCatching null
                val extension = extensionForMimeType(response.header("Content-Type"))
                val file = File(sharedFilesDir(context, "shared_audio"), "share_${song.id.hashCode()}.$extension")
                response.body.byteStream().use { input -> file.outputStream().use { output -> input.copyTo(output) } }
                FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
            }
        }.getOrNull()
    }

    if (shareUri != null) {
        launchAudioShareIntent(context, song, shareUri)
    } else {
        Toast.makeText(
            context,
            context.getString(AppR.string.now_playing_share_prepare_failed, song.title),
            Toast.LENGTH_SHORT
        ).show()
    }
}

private fun launchAudioShareIntent(context: Context, song: Song, uri: android.net.Uri) {
    val intent = Intent(Intent.ACTION_SEND).apply {
        type = "audio/*"
        putExtra(Intent.EXTRA_STREAM, uri)
        putExtra(Intent.EXTRA_TEXT, context.getString(AppR.string.share_track_credit, song.title, song.artist))
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    runCatching {
        context.startActivity(
            Intent.createChooser(intent, context.getString(AppR.string.now_playing_share_title, song.title))
        )
    }
}

private fun extensionForMimeType(mimeType: String?): String = when {
    mimeType == null -> "mp3"
    mimeType.contains("flac") -> "flac"
    mimeType.contains("ogg") -> "ogg"
    mimeType.contains("wav") -> "wav"
    mimeType.contains("mp4") || mimeType.contains("m4a") || mimeType.contains("aac") -> "m4a"
    else -> "mp3"
}
