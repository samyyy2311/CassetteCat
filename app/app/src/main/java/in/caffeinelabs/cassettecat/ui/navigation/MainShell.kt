@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package `in`.caffeinelabs.cassettecat.ui.navigation

import `in`.caffeinelabs.cassettecat.ui.components.AppDialog
import `in`.caffeinelabs.cassettecat.data.library.FavoritesRepository
import `in`.caffeinelabs.cassettecat.data.ResetSettings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.TextButton
import androidx.core.net.toUri
import `in`.caffeinelabs.cassettecat.BuildConfig
import `in`.caffeinelabs.cassettecat.data.settings.ExternalService
import `in`.caffeinelabs.cassettecat.data.settings.ServiceSettingsRepository
import `in`.caffeinelabs.cassettecat.data.update.GitHubUpdateChecker
import `in`.caffeinelabs.cassettecat.data.update.UpdateCheckResult
import `in`.caffeinelabs.cassettecat.data.update.markUpdatePrompted
import `in`.caffeinelabs.cassettecat.data.update.markReleaseNotesSeen
import `in`.caffeinelabs.cassettecat.data.update.ReleaseSection
import `in`.caffeinelabs.cassettecat.data.update.unseenReleaseNotes
import `in`.caffeinelabs.cassettecat.ui.components.UpdateSheet
import `in`.caffeinelabs.cassettecat.ui.components.DiscordInviteSheet
import `in`.caffeinelabs.cassettecat.ui.components.WhatsNewSheet
import `in`.caffeinelabs.cassettecat.ui.components.LoadingBar
import `in`.caffeinelabs.cassettecat.data.update.updateToPrompt
import androidx.compose.material3.Text
import android.net.Uri
import android.provider.OpenableColumns
import android.media.MediaMetadataRetriever
import android.content.Context
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.BottomSheetScaffold
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SheetValue
import androidx.compose.material3.rememberBottomSheetScaffoldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.lerp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import `in`.caffeinelabs.cassettecat.AppShortcutAction
import `in`.caffeinelabs.cassettecat.R as AppR
import `in`.caffeinelabs.cassettecat.data.library.MusicSource
import `in`.caffeinelabs.cassettecat.data.library.Playlist
import `in`.caffeinelabs.cassettecat.data.library.Song
import `in`.caffeinelabs.cassettecat.data.library.songsIn
import `in`.caffeinelabs.cassettecat.data.streaming.StreamingProtocol
import `in`.caffeinelabs.cassettecat.data.radio.RadioFavoritesRepository
import `in`.caffeinelabs.cassettecat.data.radio.toSong
import `in`.caffeinelabs.cassettecat.data.scrobble.ScrobbleAccount
import `in`.caffeinelabs.cassettecat.data.scrobble.ScrobbleSettingsRepository
import `in`.caffeinelabs.cassettecat.ui.components.MiniPlayerRow
import `in`.caffeinelabs.cassettecat.ui.components.loadSongArtwork
import `in`.caffeinelabs.cassettecat.ui.playback.PlaybackViewModel
import `in`.caffeinelabs.cassettecat.ui.screens.home.HomeScreen
import `in`.caffeinelabs.cassettecat.ui.screens.library.AlbumDetailScreen
import `in`.caffeinelabs.cassettecat.ui.screens.library.ArtistDetailScreen
import `in`.caffeinelabs.cassettecat.ui.screens.library.ComputerLibraryScreen
import `in`.caffeinelabs.cassettecat.ui.screens.library.FolderDetailScreen
import `in`.caffeinelabs.cassettecat.ui.screens.library.GenreDetailScreen
import `in`.caffeinelabs.cassettecat.ui.screens.library.LibraryScreen
import `in`.caffeinelabs.cassettecat.ui.screens.library.LikedSongsScreen
import `in`.caffeinelabs.cassettecat.ui.screens.library.LibraryUiState
import `in`.caffeinelabs.cassettecat.ui.screens.library.LibraryViewModel
import `in`.caffeinelabs.cassettecat.ui.screens.library.PlaylistDetailScreen
import `in`.caffeinelabs.cassettecat.ui.screens.library.PlaylistViewModel
import `in`.caffeinelabs.cassettecat.ui.screens.library.SmartPlaylistScreen
import `in`.caffeinelabs.cassettecat.ui.screens.library.SmartPlaylistType
import `in`.caffeinelabs.cassettecat.ui.screens.nowplaying.DriveModeScreen
import `in`.caffeinelabs.cassettecat.ui.screens.nowplaying.LocalNowPlayingShown
import `in`.caffeinelabs.cassettecat.ui.screens.nowplaying.NowPlayingContent
import `in`.caffeinelabs.cassettecat.ui.screens.nowplaying.NowPlayingView
import `in`.caffeinelabs.cassettecat.ui.screens.onboarding.PairingScreen
import `in`.caffeinelabs.cassettecat.ui.screens.onboarding.PairingViewModel
import `in`.caffeinelabs.cassettecat.ui.screens.radio.RadioScreen
import `in`.caffeinelabs.cassettecat.ui.screens.search.SearchScreen
import `in`.caffeinelabs.cassettecat.ui.screens.settings.AboutLegalScreen
import `in`.caffeinelabs.cassettecat.ui.screens.settings.BackupRestoreScreen
import `in`.caffeinelabs.cassettecat.ui.screens.settings.ConnectServerScreen
import `in`.caffeinelabs.cassettecat.ui.screens.settings.DesktopRemoteScreen
import androidx.lifecycle.compose.LifecycleResumeEffect
import `in`.caffeinelabs.cassettecat.ui.screens.settings.DeviceConnectSheet
import `in`.caffeinelabs.cassettecat.data.backup.BackupRepository
import `in`.caffeinelabs.cassettecat.data.device.DesktopRemoteRepository
import `in`.caffeinelabs.cassettecat.ui.screens.settings.CreditsScreen
import `in`.caffeinelabs.cassettecat.ui.screens.settings.DeviceFirmwareScreen
import `in`.caffeinelabs.cassettecat.ui.screens.settings.DeviceNowPlayingScreen
import `in`.caffeinelabs.cassettecat.ui.screens.settings.DeviceSettingsScreen
import `in`.caffeinelabs.cassettecat.ui.screens.settings.DeviceStorageScreen
import `in`.caffeinelabs.cassettecat.ui.screens.settings.DeviceSyncScreen
import `in`.caffeinelabs.cassettecat.ui.screens.settings.DownloadsScreen
import `in`.caffeinelabs.cassettecat.ui.screens.settings.DuplicatesScreen
import `in`.caffeinelabs.cassettecat.ui.screens.settings.FixTagsScreen
import `in`.caffeinelabs.cassettecat.ui.screens.settings.EqualizerScreen
import `in`.caffeinelabs.cassettecat.ui.screens.settings.ExternalServicesScreen
import `in`.caffeinelabs.cassettecat.ui.screens.settings.ManageScanFoldersScreen
import `in`.caffeinelabs.cassettecat.ui.screens.settings.PlaybackPreferencesScreen
import `in`.caffeinelabs.cassettecat.ui.screens.settings.PrivacyScreen
import `in`.caffeinelabs.cassettecat.ui.screens.settings.ScrobbleSettingsScreen
import `in`.caffeinelabs.cassettecat.ui.screens.settings.SettingsScreen
import `in`.caffeinelabs.cassettecat.ui.screens.stats.StatsScreen
import java.time.LocalDate
import `in`.caffeinelabs.cassettecat.data.stats.ListeningStatsRepository
import `in`.caffeinelabs.cassettecat.ui.screens.stats.RewindReadySheet
import `in`.caffeinelabs.cassettecat.data.settings.AppPreferences
import androidx.compose.foundation.isSystemInDarkTheme
import `in`.caffeinelabs.cassettecat.data.settings.shownTheme
import `in`.caffeinelabs.cassettecat.data.settings.AppPreferencesRepository
import `in`.caffeinelabs.cassettecat.data.settings.DefaultStartScreen
import `in`.caffeinelabs.cassettecat.data.settings.ThemeAccent
import `in`.caffeinelabs.cassettecat.data.settings.NavTab
import `in`.caffeinelabs.cassettecat.ui.screens.settings.CustomizationAudioEngineScreen
import `in`.caffeinelabs.cassettecat.ui.screens.settings.CustomizationHomeFeedScreen
import `in`.caffeinelabs.cassettecat.ui.util.isCarAudioDevice
import `in`.caffeinelabs.cassettecat.ui.util.rememberConnectedBluetoothDevice
import `in`.caffeinelabs.cassettecat.ui.screens.settings.CustomizationLyricsScreen
import `in`.caffeinelabs.cassettecat.ui.screens.settings.CustomizationGesturesScreen
import `in`.caffeinelabs.cassettecat.ui.screens.settings.CustomizationLibraryTabsScreen
import `in`.caffeinelabs.cassettecat.ui.screens.settings.CustomizationNavTabsScreen
import `in`.caffeinelabs.cassettecat.ui.screens.settings.CustomizationPlaybackScreen
import `in`.caffeinelabs.cassettecat.ui.screens.settings.CustomizationNowPlayingScreen
import `in`.caffeinelabs.cassettecat.ui.screens.settings.CustomizationRoute
import `in`.caffeinelabs.cassettecat.ui.screens.settings.CustomizationStartupLibraryScreen
import `in`.caffeinelabs.cassettecat.ui.screens.settings.CustomizationScreen
import `in`.caffeinelabs.cassettecat.ui.screens.settings.CustomizationStorageScreen
import `in`.caffeinelabs.cassettecat.ui.screens.settings.CustomizationThemeScreen
import `in`.caffeinelabs.cassettecat.ui.util.LocalAppPreferences
import androidx.compose.ui.platform.LocalContext
import `in`.caffeinelabs.cassettecat.ui.util.LocalPlayingSong
import `in`.caffeinelabs.cassettecat.ui.util.PlayingSong
import `in`.caffeinelabs.cassettecat.ui.theme.CassetteCatTheme
import `in`.caffeinelabs.cassettecat.ui.theme.dominantArtworkAccent
import `in`.caffeinelabs.cassettecat.ui.util.DISCORD_INVITE_URL
import `in`.caffeinelabs.cassettecat.ui.util.openLink
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

object MainRoute {
    const val HOME = "main/home"
    const val LIBRARY = "main/library"
    const val SEARCH = "main/search"
    const val RADIO = "main/radio"
    const val SETTINGS = "main/settings"
    const val CUSTOMIZATION = "main/settings/customization"
    const val CONNECT_SERVER = "main/connect/{protocol}"
    fun connectServer(protocol: StreamingProtocol) = "main/connect/${protocol.name}"
    const val ARTIST_DETAIL = "main/library/artist/{artist}"
    fun artistDetail(artist: String) = "main/library/artist/${Uri.encode(artist)}"
    const val ALBUM_DETAIL = "main/library/album/{albumId}"
    fun albumDetail(albumId: String) = "main/library/album/${Uri.encode(albumId)}"
    const val GENRE_DETAIL = "main/library/genre/{genre}"
    fun genreDetail(genre: String) = "main/library/genre/${Uri.encode(genre)}"
    val BOTTOM_TABS = listOf(HOME, LIBRARY, RADIO, SEARCH, STATS, SETTINGS)
    const val FOLDER_DETAIL = "main/library/folder/{folderPath}"
    fun folderDetail(folderPath: String) = "main/library/folder/${Uri.encode(folderPath)}"
    const val PLAYLIST_DETAIL = "main/library/playlist/{playlistId}"
    fun playlistDetail(playlistId: String) = "main/library/playlist/${Uri.encode(playlistId)}"
    const val SMART_PLAYLIST_DETAIL = "main/library/smart_playlist/{type}"
    fun smartPlaylistDetail(type: String) = "main/library/smart_playlist/$type"
    const val LIKED_SONGS = "main/library/liked"
    const val DRIVE_MODE = "main/drive_mode"
    const val STATS = "main/stats"
    const val MANAGE_SCAN_FOLDERS = "main/settings/scan_folders"
    const val EXTERNAL_SERVICES = "main/settings/external_services"
    const val EQUALIZER = "main/settings/equalizer"
    const val BACKUP_RESTORE = "main/settings/backup_restore"
    const val DOWNLOADS = "main/settings/downloads"
    const val DUPLICATES = "main/settings/duplicates"
    const val FIX_TAGS = "main/settings/fix_tags"
    const val SLEEP_TIMER = "main/settings/sleep_timer"
    const val PRIVACY = "main/settings/privacy"
    // Nothing links to the CassetteCat Player until the hardware is ready: its row in Settings and its entry in
    // settings search come back then.
    const val COMPANION_DEVICE = "main/settings/companion"
    const val DESKTOP_REMOTE = "main/settings/desktop_remote"
    const val COMPUTER_LIBRARY = "main/computer_library"
    const val DEVICE_SYNC = "main/settings/companion/sync"
    const val DEVICE_NOW_PLAYING = "main/settings/companion/now_playing"
    const val DEVICE_STORAGE = "main/settings/companion/storage"
    const val DEVICE_FIRMWARE = "main/settings/companion/firmware"
    const val DEVICE_SETTINGS = "main/settings/companion/device_settings"
    const val ABOUT_LEGAL = "main/settings/about_legal"
    const val CREDITS = "main/settings/credits"
    const val SCROBBLING = "main/settings/scrobbling"
}

private fun tabAwareEnter(tabOrder: List<String>): AnimatedContentTransitionScope<NavBackStackEntry>.() -> EnterTransition = {
    val fromIndex = tabOrder.indexOf(initialState.destination.route)
    val toIndex = tabOrder.indexOf(targetState.destination.route)
    slideEnter(fromRight = fromIndex == -1 || toIndex == -1 || toIndex > fromIndex)
}

private fun tabAwareExit(tabOrder: List<String>): AnimatedContentTransitionScope<NavBackStackEntry>.() -> ExitTransition = {
    val fromIndex = tabOrder.indexOf(initialState.destination.route)
    val toIndex = tabOrder.indexOf(targetState.destination.route)
    slideExit(toRight = fromIndex != -1 && toIndex != -1 && toIndex < fromIndex)
}

private fun resolvePlaylistMatch(q: String, songs: List<Song>, playlists: List<Playlist>): List<Song>? {
    val playlist = playlists.firstOrNull { it.name.equals(q, ignoreCase = true) } ?: return null
    return playlist.songsIn(songs, songs.filter { it.isFavorite }.mapTo(HashSet()) { it.id })
}

private suspend fun songForOpenedFile(context: Context, uri: Uri, librarySongs: List<Song>): Song? {
    // A file manager may hand over the file's path rather than the library's content address.
    librarySongs.firstOrNull { it.contentUri == uri || (uri.scheme == "file" && it.filePath == uri.path) }?.let { return it }
    return withContext(Dispatchers.IO) {
        val name = runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0) else null
            }
        }.getOrNull() ?: uri.lastPathSegment
        val retriever = MediaMetadataRetriever()
        try {
            retriever.setDataSource(context, uri)
            fun tag(key: Int) = retriever.extractMetadata(key)?.takeIf { it.isNotBlank() }
            Song(
                id = uri.toString(),
                title = tag(MediaMetadataRetriever.METADATA_KEY_TITLE) ?: name?.substringBeforeLast('.').orEmpty(),
                artist = tag(MediaMetadataRetriever.METADATA_KEY_ARTIST).orEmpty(),
                album = tag(MediaMetadataRetriever.METADATA_KEY_ALBUM).orEmpty(),
                albumId = "",
                durationMs = tag(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L,
                contentUri = uri,
                source = MusicSource.Local
            )
        } catch (e: RuntimeException) {
            null
        } finally {
            retriever.release()
        }
    }
}

private fun resolvePlayMediaQueue(
    query: String?,
    songs: List<Song>,
    playlists: List<Playlist>,
    mediaType: String? = null,
    artist: String? = null
): List<Song> {
    val q = query?.trim().orEmpty()
    if (q.isEmpty()) return songs
    when (mediaType?.uppercase()) {
        "PLAYLIST" -> return resolvePlaylistMatch(q, songs, playlists).orEmpty()
        "ARTIST" -> return songs.filter { it.artist.contains(q, ignoreCase = true) }
        "ALBUM" -> return songs.filter { it.album.contains(q, ignoreCase = true) }
        "SONG", "TRACK" -> return songs.filter {
            it.title.contains(q, ignoreCase = true) && (artist == null || it.artist.contains(artist, ignoreCase = true))
        }
    }
    resolvePlaylistMatch(q, songs, playlists)?.let { return it }
    songs.filter { it.artist.contains(q, ignoreCase = true) }.takeIf { it.isNotEmpty() }?.let { return it }
    songs.filter { it.album.contains(q, ignoreCase = true) }.takeIf { it.isNotEmpty() }?.let { return it }
    return songs.filter { it.title.contains(q, ignoreCase = true) }
}

private val MINI_PLAYER_HEIGHT = 64.dp
private val SHEET_CORNER_RADIUS = 28.dp
// Keep in sync with BottomNavBar to prevent a seam between mini player and navigation.
private val NAV_BAR_TOTAL_HEIGHT = 68.dp
private val NAV_RAIL_WIDTH = 80.dp
// From this width, as on tablets and phones held sideways, the tabs move to a rail down the side.
private const val NAV_RAIL_MIN_WIDTH_DP = 600
// How long a finished move waits for the saved device choice to catch up before the next one runs.
private const val TRANSFER_SETTLE_MS = 5_000L
private const val DISCORD_INVITE_DELAY_MS = 3 * 24 * 60 * 60 * 1000L

// Nav bar is an overlay to avoid a measurement loop with the bottom sheet scaffold.
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MainShell(
    playbackViewModel: PlaybackViewModel,
    modifier: Modifier = Modifier,
    shortcutAction: String? = null,
    shortcutQuery: String? = null,
    shortcutMediaType: String? = null,
    shortcutArtist: String? = null,
    onShortcutHandled: () -> Unit = {}
) {
    val navController = rememberNavController()
    val currentRoute = navController.currentBackStackEntryAsState().value?.destination?.route
    val context = LocalContext.current
    val radioArtist = stringResource(AppR.string.source_radio)
    val appPreferencesRepository = remember { AppPreferencesRepository(context) }
    val preferences = LocalAppPreferences.current
    val scope = rememberCoroutineScope()

    // Tabs replace each other instead of piling up, each keeping its own pages: back from a page lands on its tab,
    // and from any other tab back goes to the start tab before leaving the app.
    var startTab by rememberSaveable { mutableStateOf(MainRoute.LIBRARY) }
    // A page's own route can't say which tab it's under, as pages opened from Home are library pages, so the tab is
    // kept here. It follows any tab's own page too, since back to the start tab is the NavHost's, not navigateToTab.
    var currentTab by rememberSaveable { mutableStateOf(MainRoute.LIBRARY) }
    // Listening Record is also a page of Settings, so it's only the tab when opened as one.
    LaunchedEffect(currentRoute) {
        if (currentRoute in MainRoute.BOTTOM_TABS && (currentRoute != MainRoute.STATS || currentRoute == startTab)) {
            currentTab = currentRoute ?: return@LaunchedEffect
        }
    }

    fun navigateToTab(route: String) {
        scope.launch { appPreferencesRepository.setLastOpenedRoute(route) }
        if (route == currentTab) {
            navController.popBackStack(route, inclusive = false)
            return
        }
        currentTab = route
        navController.navigate(route) {
            popUpTo(startTab) { saveState = true }
            launchSingleTop = true
            restoreState = true
        }
    }

    val visibleNavTabs = remember(preferences.navTabOrder, preferences.hiddenNavTabs) {
        preferences.navTabOrder.filterNot { it in preferences.hiddenNavTabs }
    }
    val visibleTabRoutes = remember(visibleNavTabs) { visibleNavTabs.map { it.route() } }
    var initialTabHandled by rememberSaveable { mutableStateOf(false) }
    val libraryViewModel: LibraryViewModel = viewModel()
    val playlistViewModel: PlaylistViewModel = viewModel()
    val pairingViewModel: PairingViewModel = viewModel()
    val radioFavoritesRepository = remember { RadioFavoritesRepository(context) }
    val libraryState by libraryViewModel.uiState.collectAsStateWithLifecycle()
    val libraryRefreshing by libraryViewModel.isRefreshing.collectAsStateWithLifecycle()
    val librarySongs = (libraryState as? LibraryUiState.Loaded)?.songs.orEmpty()
    val playlists by playlistViewModel.playlists.collectAsStateWithLifecycle()
    val skipRestoreForLaunchShortcut = remember { shortcutAction != null && shortcutAction != AppShortcutAction.OPEN_REWIND && shortcutAction != AppShortcutAction.OPEN_UPDATE }
    LaunchedEffect(libraryState) {
        if (!skipRestoreForLaunchShortcut) {
            (libraryState as? LibraryUiState.Loaded)?.let { playbackViewModel.restoreIfNeeded(it.songs) }
        }
    }
    val isHeroRoute = currentRoute == MainRoute.ARTIST_DETAIL || currentRoute == MainRoute.ALBUM_DETAIL
    val showChrome = currentRoute != null && currentRoute != MainRoute.CONNECT_SERVER && currentRoute != MainRoute.DRIVE_MODE
    val playbackState by playbackViewModel.playbackState.collectAsStateWithLifecycle()
    val hasSong = playbackState.currentSong != null
    val desktopRemote = remember { DesktopRemoteRepository.getInstance(context) }
    val desktopState by desktopRemote.state.collectAsStateWithLifecycle()
    val nearbyDesktops by desktopRemote.found.collectAsStateWithLifecycle()
    val showDevicesButton = desktopState.address != null || (nearbyDesktops.isNotEmpty() && !desktopState.offlineBlackout)
    var showDevices by remember { mutableStateOf(false) }
    LifecycleResumeEffect(Unit) {
        desktopRemote.setInFront(true)
        onPauseOrDispose { desktopRemote.setInFront(false) }
    }
    // The computer is polled only while this phone controls it and the app is in front.
    LifecycleResumeEffect(desktopState.controlling) {
        if (desktopState.controlling) desktopRemote.startPolling()
        onPauseOrDispose { if (desktopState.controlling) desktopRemote.stopPolling() }
    }
    // Offered once per version; Settings keeps showing the update after "Later".
    var updatePrompt by remember { mutableStateOf<UpdateCheckResult.UpdateAvailable?>(null) }
    var whatsNew by remember { mutableStateOf(emptyList<ReleaseSection>()) }
    var discordInvite by remember { mutableStateOf(false) }
    var resetSettings by remember { mutableStateOf(emptySet<String>()) }
    // On New Year's Eve the year's Rewind is offered once, if there's any listening in it.
    var rewindOffer by rememberSaveable { mutableStateOf<Int?>(null) }
    var rewindToOpen by rememberSaveable { mutableStateOf<String?>(null) }
    var rewindOnHome by rememberSaveable { mutableStateOf<String?>(null) }
    fun openRewind(key: String) {
        rewindToOpen = key
        if (MainRoute.STATS in visibleTabRoutes) navigateToTab(MainRoute.STATS) else navController.navigate(MainRoute.STATS) { launchSingleTop = true }
    }
    LaunchedEffect(Unit) {
        val today = LocalDate.now()
        // The saved setting, as the first composition only has the defaults, which have stats on.
        if (today.monthValue == 12 && today.dayOfMonth == 31 && appPreferencesRepository.preferences.first().listeningStatsEnabled &&
            appPreferencesRepository.rewindOfferedYear() != today.year &&
            ListeningStatsRepository(context).monthlyStats.first().any { (month, stats) -> month.startsWith("${today.year}-") && stats.listeningMs > 0 }
        ) {
            rewindOffer = today.year
            // Saved as it's shown, so it's offered once even if the app is closed before it's answered.
            appPreferencesRepository.setRewindOfferedYear(today.year)
        }
    }
    LaunchedEffect(Unit) {
        // Read first, as a damaged file is only found by reading it.
        FavoritesRepository(context).favoriteIds.first()
        resetSettings = withContext(Dispatchers.IO) { ResetSettings.read() }
        whatsNew = unseenReleaseNotes(context, BuildConfig.VERSION_NAME)
        if (BuildConfig.UPDATE_CHECKS && ServiceSettingsRepository(context).settings.first().isEnabled(ExternalService.GITHUB_UPDATES)) {
            // Kept when the check fails, so a sheet a notification just opened stays.
            updateToPrompt(context, BuildConfig.VERSION_NAME)?.let { updatePrompt = it }
        }
        // Never stacked on another launch sheet, and only once the app has been in use for a few days.
        val installedAt = context.packageManager.getPackageInfo(context.packageName, 0).firstInstallTime
        val now = System.currentTimeMillis()
        if (resetSettings.isEmpty() && whatsNew.isEmpty() && updatePrompt == null && rewindOffer == null &&
            appPreferencesRepository.discordInviteDue(installedAt + DISCORD_INVITE_DELAY_MS, now)
        ) {
            discordInvite = true
            appPreferencesRepository.setDiscordInviteShown(now)
        }
    }
    LaunchedEffect(desktopRemote) {
        if (!desktopRemote.state.first { it.loaded }.offlineBlackout) desktopRemote.refind()
        desktopRemote.backUpIfDue { BackupRepository(context).createBackup() }
        desktopRemote.syncLikes()
        desktopRemote.syncListens()
    }
    val currentLibrarySongs by rememberUpdatedState(librarySongs)
    // Likes are loved on every account in use: at launch, whenever an account is connected or turned on, and when
    // songs join the library, such as a music server that answers late.
    val scrobbleAccounts by remember {
        ScrobbleSettingsRepository(context).settings.map { settings ->
            val listenBrainz = settings.listenBrainz.userToken.takeIf { settings.listenBrainz.enabled }
            (listOf(listenBrainz) + ScrobbleAccount.entries.map { settings.account(it).run { sessionKey.takeIf { enabled } } })
                .filterNot { it.isNullOrBlank() }
        }
    }.collectAsStateWithLifecycle(initialValue = emptyList())
    val librarySongIds = remember(librarySongs) { librarySongs.mapTo(HashSet()) { it.id } }
    LaunchedEffect(scrobbleAccounts, librarySongIds) {
        if (librarySongIds.isNotEmpty() && scrobbleAccounts.isNotEmpty()) playbackViewModel.syncLikes(currentLibrarySongs)
    }
    LaunchedEffect(desktopRemote) {
        // One move at a time; a request made meanwhile is carried out next, so the last device picked wins.
        desktopRemote.transferRequest.filterNotNull().collect { toDesktop ->
            val controlling = desktopRemote.state.value.controlling
            val moved = when {
                toDesktop && !controlling -> playbackViewModel.transferToDesktop()
                !toDesktop && controlling -> true.also { playbackViewModel.transferToPhone(currentLibrarySongs) }
                else -> false
            }
            if (moved) withTimeoutOrNull(TRANSFER_SETTLE_MS) { desktopRemote.state.first { it.controlling == toDesktop } }
            desktopRemote.transferDone(toDesktop)
        }
    }
    var artworkAccent by remember { mutableStateOf<Long?>(null) }
    LaunchedEffect(preferences.artworkAccentEnabled, playbackState.currentSong?.id) {
        artworkAccent = if (preferences.artworkAccentEnabled) {
            playbackState.currentSong?.let { song ->
                runCatching {
                    loadSongArtwork(context, song, thumbnail = true)?.let { bitmap ->
                        withContext(Dispatchers.Default) { dominantArtworkAccent(bitmap) }
                    }
                }.getOrNull()
            }
        } else {
            null
        }
    }
    val density = LocalDensity.current
    // Yield to the IME so the overlay bar does not hover above the keyboard.
    val imeVisible = WindowInsets.ime.getBottom(density) > 0
    val navigationBarInset = with(density) { WindowInsets.navigationBars.getBottom(density).toDp() }

    val useRail = LocalConfiguration.current.screenWidthDp >= NAV_RAIL_MIN_WIDTH_DP
    // Sideways, the system bars and camera cutout sit at the sides.
    val safeDrawing = WindowInsets.safeDrawing.asPaddingValues()
    val layoutDirection = LocalLayoutDirection.current
    val startInset = safeDrawing.calculateStartPadding(layoutDirection)
    val endInset = safeDrawing.calculateEndPadding(layoutDirection)
    val railReservation = if (showChrome && useRail) NAV_RAIL_WIDTH + startInset else startInset

    val navBarReservation = when {
        !showChrome || imeVisible -> 0.dp
        useRail -> navigationBarInset
        else -> NAV_BAR_TOTAL_HEIGHT + navigationBarInset
    }
    // fixed height, not animated, to avoid a feedback loop with `fraction`
    val peekHeight = if (showChrome) navBarReservation + (if (hasSong) MINI_PLAYER_HEIGHT else 0.dp) else 0.dp
    val scaffoldState = rememberBottomSheetScaffoldState()

    var fraction by remember { mutableFloatStateOf(0f) }
    // State, not by: per-frame drag updates shouldn't recompose MainShell
    val collapsedArtRect = remember { mutableStateOf<Rect?>(null) }
    var nowPlayingView by remember { mutableStateOf(NowPlayingView.PLAYER) }
    var searchFocusRequestId by remember { mutableIntStateOf(0) }

    val btDevice = rememberConnectedBluetoothDevice()
    val isCarConnected = remember(btDevice) { isCarAudioDevice(btDevice, context) }
    var previousCarConnected by remember { mutableStateOf(isCarConnected) }
    LaunchedEffect(isCarConnected, preferences.autoDriveModeBluetooth) {
        if (preferences.autoDriveModeBluetooth && isCarConnected && !previousCarConnected) {
            if (currentRoute != MainRoute.DRIVE_MODE) {
                navController.navigate(MainRoute.DRIVE_MODE)
            }
        }
        previousCarConnected = isCarConnected
    }

    LaunchedEffect(shortcutAction, libraryState, initialTabHandled) {
        val action = shortcutAction ?: return@LaunchedEffect
        if (action == AppShortcutAction.OPEN_UPDATE) {
            // Outside this effect, which clearing the shortcut restarts.
            scope.launch {
                if (BuildConfig.UPDATE_CHECKS && ServiceSettingsRepository(context).settings.first().isEnabled(ExternalService.GITHUB_UPDATES)) {
                    updatePrompt = GitHubUpdateChecker().checkForUpdate(BuildConfig.VERSION_NAME) as? UpdateCheckResult.UpdateAvailable
                }
            }
            onShortcutHandled()
            return@LaunchedEffect
        }
        if (action == AppShortcutAction.OPEN_REWIND) {
            // After the start tab, which would otherwise take Home off the back stack.
            if (!initialTabHandled) return@LaunchedEffect
            rewindOnHome = shortcutQuery
            onShortcutHandled()
            if (MainRoute.HOME in visibleTabRoutes) navigateToTab(MainRoute.HOME) else navController.navigate(MainRoute.HOME) { launchSingleTop = true }
            return@LaunchedEffect
        }
        if (libraryState is LibraryUiState.Loading) return@LaunchedEffect
        val (songs, isShuffle) = when (action) {
            AppShortcutAction.SHUFFLE_ALL -> librarySongs to true
            AppShortcutAction.PLAY_FAVORITES -> librarySongs.filter { it.isFavorite } to false
            AppShortcutAction.PLAY_RADIO_FAVORITES -> radioFavoritesRepository.favoriteStations.first().shuffled().take(1).map { it.toSong(radioArtist) } to false
            AppShortcutAction.PLAY_MEDIA -> resolvePlayMediaQueue(shortcutQuery, librarySongs, playlists, shortcutMediaType, shortcutArtist) to false
            AppShortcutAction.PLAY_FILE -> listOfNotNull(shortcutQuery?.let { songForOpenedFile(context, it.toUri(), librarySongs) }) to false
            else -> emptyList<Song>() to false
        }
        onShortcutHandled()
        if (songs.isEmpty()) {
            Toast.makeText(context, AppR.string.toast_nothing_to_play, Toast.LENGTH_SHORT).show()
        } else {
            if (isShuffle) {
                playbackViewModel.shuffleAll(songs)
            } else {
                playbackViewModel.playQueue(songs, 0, shuffle = false)
            }
            nowPlayingView = NowPlayingView.PLAYER
            scaffoldState.bottomSheetState.expand()
        }
    }
    val queueSavedMessageFormat = stringResource(AppR.string.toast_queue_saved)

    val isSheetExpanded = scaffoldState.bottomSheetState.currentValue == SheetValue.Expanded ||
            scaffoldState.bottomSheetState.targetValue == SheetValue.Expanded ||
            fraction > 0.4f

    // resets sub-view only when fully collapsed so it doesn't flip views mid-animation
    LaunchedEffect(fraction) {
        if (fraction <= 0.01f && nowPlayingView != NowPlayingView.PLAYER) {
            nowPlayingView = NowPlayingView.PLAYER
        }
    }

    val backSteps = remember { AppBackSteps() }

    CassetteCatTheme(
        accent = if (artworkAccent != null) ThemeAccent.CUSTOM else preferences.themeAccent,
        customAccentColor = artworkAccent ?: preferences.customAccentColor,
        appTheme = preferences.shownTheme(isSystemInDarkTheme()),
        appFontFamily = preferences.appFontFamily
    ) {
    CompositionLocalProvider(
        LocalPlayingSong provides PlayingSong(playbackState.currentSong?.id, playbackState.isPlaying),
        LocalAppBackSteps provides backSteps
    ) {
    Box(modifier.fillMaxSize()) {
        BoxWithConstraints(
            Modifier.fillMaxSize()
        ) {
            val scaffoldHeight = maxHeight

            BottomSheetScaffold(
                modifier = Modifier.fillMaxSize(),
                scaffoldState = scaffoldState,
                sheetPeekHeight = peekHeight,
                // Sideways, Now Playing lays out across the whole window; upright, it keeps its own width.
                sheetMaxWidth = Dp.Unspecified,
                sheetShape = RoundedCornerShape(
                    topStart = lerp(SHEET_CORNER_RADIUS, 0.dp, fraction),
                    topEnd = lerp(SHEET_CORNER_RADIUS, 0.dp, fraction)
                ),
                sheetContainerColor = MaterialTheme.colorScheme.surface,
                sheetTonalElevation = 0.dp,
                sheetDragHandle = null,
                sheetSwipeEnabled = showChrome && hasSong && nowPlayingView == NowPlayingView.PLAYER,
                containerColor = Color.Transparent,
                sheetContent = {
                    var offsetPx by remember { mutableFloatStateOf(Float.NaN) }
                    LaunchedEffect(scaffoldState.bottomSheetState) {
                        snapshotFlow { runCatching { scaffoldState.bottomSheetState.requireOffset() }.getOrNull() }
                            .filterNotNull()
                            .collect { offsetPx = it }
                    }
                    val scaffoldHeightPx = with(density) { scaffoldHeight.toPx() }
                    val peekHeightPx = with(density) { peekHeight.toPx() }
                    val peekOffsetPx = (scaffoldHeightPx - peekHeightPx).coerceAtLeast(1f)
                    fraction = if (offsetPx.isNaN()) {
                        0f
                    } else {
                        (1f - (offsetPx / peekOffsetPx)).coerceIn(0f, 1f)
                    }

                    Box(Modifier.fillMaxWidth().height(scaffoldHeight)) {
                        if (hasSong) {
                            val miniPlayerAlpha = ((1f - fraction) / 0.45f).coerceIn(0f, 1f)
                            Box(
                                Modifier
                                    .fillMaxWidth()
                                    .padding(start = railReservation, end = endInset)
                                    .graphicsLayer { alpha = miniPlayerAlpha }
                            ) {
                                MiniPlayerRow(
                                    playbackViewModel = playbackViewModel,
                                    onExpand = { scope.launch { scaffoldState.bottomSheetState.expand() } },
                                    onOpenQueue = {
                                        nowPlayingView = NowPlayingView.QUEUE
                                        scope.launch { scaffoldState.bottomSheetState.expand() }
                                    },
                                    onThumbnailBoundsChange = { collapsedArtRect.value = it },
                                    onOpenDevices = if (showDevicesButton) { { showDevices = true } } else null
                                )
                            }
                            Box(
                                Modifier
                                    .fillMaxSize()
                                    .graphicsLayer { alpha = fraction }
                            ) {
                                fun navigateFromNowPlaying(route: String) {
                                    nowPlayingView = NowPlayingView.PLAYER
                                    scope.launch { scaffoldState.bottomSheetState.partialExpand() }
                                    navController.navigate(route) { launchSingleTop = true }
                                }

                                CompositionLocalProvider(LocalNowPlayingShown provides (fraction > 0f)) {
                                    NowPlayingContent(
                                        playbackViewModel = playbackViewModel,
                                        fraction = fraction,
                                        collapsedArtRect = collapsedArtRect,
                                        activeView = nowPlayingView,
                                        onActiveViewChange = { nowPlayingView = it },
                                        onCollapseRequest = { scope.launch { scaffoldState.bottomSheetState.partialExpand() } },
                                        onNavigateToArtist = { artist -> navigateFromNowPlaying(MainRoute.artistDetail(artist)) },
                                        onNavigateToAlbum = { albumId -> navigateFromNowPlaying(MainRoute.albumDetail(albumId)) },
                                        playlists = playlists,
                                        onSaveQueue = { name, songIds ->
                                            playlistViewModel.create(name, songIds)
                                            Toast.makeText(context, String.format(queueSavedMessageFormat, name), Toast.LENGTH_SHORT).show()
                                        },
                                        onNavigateToPlaylist = { playlistId -> navigateFromNowPlaying(MainRoute.playlistDetail(playlistId)) },
                                        onNavigateToEqualizer = { navigateFromNowPlaying(MainRoute.EQUALIZER) },
                                        onNavigateToDriveMode = { navigateFromNowPlaying(MainRoute.DRIVE_MODE) },
                                        onOpenDevices = if (showDevicesButton) { { showDevices = true } } else null
                                    )
                                }
                            }
                        }
                    }
                }
            ) { contentPadding ->
                NavHost(
                    navController = navController,
                    startDestination = MainRoute.LIBRARY,
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(start = railReservation, end = endInset)
                        .then(if (isHeroRoute) Modifier else Modifier.statusBarsPadding()),
                    enterTransition = tabAwareEnter(visibleTabRoutes),
                    exitTransition = tabAwareExit(visibleTabRoutes),
                    popEnterTransition = mechanicalPopEnter,
                    popExitTransition = mechanicalPopExit,
                    predictivePopEnterTransition = { mechanicalPopEnter() },
                    predictivePopExitTransition = { mechanicalPopExit() }
                ) {
                    composable(MainRoute.HOME) {
                        HomeScreen(
                            playbackViewModel = playbackViewModel,
                            libraryViewModel = libraryViewModel,
                            onNavigateToNowPlaying = { scope.launch { scaffoldState.bottomSheetState.expand() } },
                            onNavigateToLibrary = { navigateToTab(MainRoute.LIBRARY) },
                            onNavigateToArtist = { artist -> navController.navigate(MainRoute.artistDetail(artist)) },
                            onNavigateToDriveMode = { navController.navigate(MainRoute.DRIVE_MODE) },
                            onNavigateToScanFolders = { navController.navigate(MainRoute.MANAGE_SCAN_FOLDERS) },
                            onSaveRewindPlaylist = { name, songIds ->
                                playlistViewModel.create(name, songIds) { playlist -> navController.navigate(MainRoute.playlistDetail(playlist.id)) }
                            },
                            openRewind = rewindOnHome,
                            onRewindOpened = { rewindOnHome = null },
                            listBottomPadding = contentPadding.calculateBottomPadding()
                        )
                    }
                    composable(MainRoute.LIBRARY) {
                        LibraryScreen(
                            playbackViewModel = playbackViewModel,
                            onBrowseComputer = { navController.navigate(MainRoute.COMPUTER_LIBRARY) },
                            onNavigateToNowPlaying = { scope.launch { scaffoldState.bottomSheetState.expand() } },
                            onNavigateToArtist = { artist -> navController.navigate(MainRoute.artistDetail(artist)) },
                            onNavigateToAlbum = { albumId -> navController.navigate(MainRoute.albumDetail(albumId)) },
                            onNavigateToGenre = { genre -> navController.navigate(MainRoute.genreDetail(genre)) },
                            onNavigateToFolder = { folderPath -> navController.navigate(MainRoute.folderDetail(folderPath)) },
                            onNavigateToPlaylist = { playlistId -> navController.navigate(MainRoute.playlistDetail(playlistId)) },
                            onNavigateToLikedSongs = { navController.navigate(MainRoute.LIKED_SONGS) },
                            onNavigateToSmartPlaylist = { type -> navController.navigate(MainRoute.smartPlaylistDetail(type.id)) },
                            listBottomPadding = contentPadding.calculateBottomPadding(),
                            viewModel = libraryViewModel,
                            playlistViewModel = playlistViewModel
                        )
                    }
                    composable(
                        MainRoute.ARTIST_DETAIL,
                        arguments = listOf(navArgument("artist") { type = NavType.StringType })
                    ) { entry ->
                        val artist = entry.arguments?.getString("artist").orEmpty()
                        ArtistDetailScreen(
                            artist = artist,
                            libraryViewModel = libraryViewModel,
                            playbackViewModel = playbackViewModel,
                            onBack = { navController.popBackStack() },
                            onNavigateToNowPlaying = { scope.launch { scaffoldState.bottomSheetState.expand() } },
                            onNavigateToAlbum = { albumId -> navController.navigate(MainRoute.albumDetail(albumId)) },
                            listBottomPadding = contentPadding.calculateBottomPadding()
                        )
                    }
                    composable(
                        MainRoute.ALBUM_DETAIL,
                        arguments = listOf(navArgument("albumId") { type = NavType.StringType })
                    ) { entry ->
                        val albumId = entry.arguments?.getString("albumId").orEmpty()
                        AlbumDetailScreen(
                            albumId = albumId,
                            libraryViewModel = libraryViewModel,
                            playbackViewModel = playbackViewModel,
                            playlistViewModel = playlistViewModel,
                            onBack = { navController.popBackStack() },
                            onNavigateToNowPlaying = { scope.launch { scaffoldState.bottomSheetState.expand() } },
                            onNavigateToAlbum = { navController.navigate(MainRoute.albumDetail(it)) },
                            listBottomPadding = contentPadding.calculateBottomPadding()
                        )
                    }
                    composable(
                        MainRoute.GENRE_DETAIL,
                        arguments = listOf(navArgument("genre") { type = NavType.StringType })
                    ) { entry ->
                        val genre = entry.arguments?.getString("genre").orEmpty()
                        GenreDetailScreen(
                            genre = genre,
                            libraryViewModel = libraryViewModel,
                            playlistViewModel = playlistViewModel,
                            playbackViewModel = playbackViewModel,
                            onBack = { navController.popBackStack() },
                            onNavigateToNowPlaying = { scope.launch { scaffoldState.bottomSheetState.expand() } },
                            listBottomPadding = contentPadding.calculateBottomPadding()
                        )
                    }
                    composable(
                        MainRoute.FOLDER_DETAIL,
                        arguments = listOf(navArgument("folderPath") { type = NavType.StringType })
                    ) { entry ->
                        val folderPath = entry.arguments?.getString("folderPath").orEmpty()
                        FolderDetailScreen(
                            folderPath = folderPath,
                            libraryViewModel = libraryViewModel,
                            playbackViewModel = playbackViewModel,
                            playlistViewModel = playlistViewModel,
                            onBack = { navController.popBackStack() },
                            onNavigateToNowPlaying = { scope.launch { scaffoldState.bottomSheetState.expand() } },
                            listBottomPadding = contentPadding.calculateBottomPadding()
                        )
                    }
                    composable(
                        MainRoute.PLAYLIST_DETAIL,
                        arguments = listOf(navArgument("playlistId") { type = NavType.StringType })
                    ) { entry ->
                        val playlistId = entry.arguments?.getString("playlistId").orEmpty()
                        PlaylistDetailScreen(
                            playlistId = playlistId,
                            libraryViewModel = libraryViewModel,
                            playlistViewModel = playlistViewModel,
                            playbackViewModel = playbackViewModel,
                            onBack = { navController.popBackStack() },
                            onNavigateToNowPlaying = { scope.launch { scaffoldState.bottomSheetState.expand() } },
                            listBottomPadding = contentPadding.calculateBottomPadding()
                        )
                    }
                    composable(MainRoute.LIKED_SONGS) {
                        LikedSongsScreen(
                            libraryViewModel = libraryViewModel,
                            playbackViewModel = playbackViewModel,
                            onBack = { navController.popBackStack() },
                            onNavigateToNowPlaying = { scope.launch { scaffoldState.bottomSheetState.expand() } },
                            listBottomPadding = contentPadding.calculateBottomPadding()
                        )
                    }
                    composable(MainRoute.DRIVE_MODE) {
                        DriveModeScreen(
                            playbackViewModel = playbackViewModel,
                            onBack = { navController.popBackStack() }
                        )
                    }
                    composable(
                        MainRoute.SMART_PLAYLIST_DETAIL,
                        arguments = listOf(navArgument("type") { type = NavType.StringType })
                    ) { entry ->
                        val typeId = entry.arguments?.getString("type").orEmpty()
                        val type = SmartPlaylistType.fromId(typeId)
                        SmartPlaylistScreen(
                            playlistType = type,
                            libraryViewModel = libraryViewModel,
                            playbackViewModel = playbackViewModel,
                            onBack = { navController.popBackStack() },
                            onNavigateToNowPlaying = { scope.launch { scaffoldState.bottomSheetState.expand() } },
                            listBottomPadding = contentPadding.calculateBottomPadding()
                        )
                    }
                    composable(MainRoute.SEARCH) {
                        SearchScreen(
                            playbackViewModel = playbackViewModel,
                            libraryViewModel = libraryViewModel,
                            onNavigateToNowPlaying = { scope.launch { scaffoldState.bottomSheetState.expand() } },
                            onNavigateToArtist = { artist -> navController.navigate(MainRoute.artistDetail(artist)) },
                            onNavigateToAlbum = { albumId -> navController.navigate(MainRoute.albumDetail(albumId)) },
                            onNavigateToGenre = { genre -> navController.navigate(MainRoute.genreDetail(genre)) },
                            onNavigateToFolder = { folderPath -> navController.navigate(MainRoute.folderDetail(folderPath)) },
                            focusRequestId = searchFocusRequestId,
                            listBottomPadding = contentPadding.calculateBottomPadding()
                        )
                    }
                    composable(MainRoute.RADIO) {
                        RadioScreen(
                            playbackViewModel = playbackViewModel,
                            onNavigateToNowPlaying = { scope.launch { scaffoldState.bottomSheetState.expand() } },
                            listBottomPadding = contentPadding.calculateBottomPadding()
                        )
                    }
                    composable(MainRoute.SETTINGS) {
                        SettingsScreen(
                            playbackViewModel = playbackViewModel,
                            libraryViewModel = libraryViewModel,
                            onConnectServer = { protocol -> navController.navigate(MainRoute.connectServer(protocol)) },
                            onNavigateToStats = { navController.navigate(MainRoute.STATS) },
                            onManageScanFolders = { navController.navigate(MainRoute.MANAGE_SCAN_FOLDERS) },
                            onManageExternalServices = { navController.navigate(MainRoute.EXTERNAL_SERVICES) },
                            onNavigateToEqualizer = { navController.navigate(MainRoute.EQUALIZER) },
                            onNavigateToBackupRestore = { navController.navigate(MainRoute.BACKUP_RESTORE) },
                            onNavigateToDownloads = { navController.navigate(MainRoute.DOWNLOADS) },
                            onNavigateToStorage = { navController.navigate(CustomizationRoute.STORAGE) },
                            onNavigateToPrivacy = { navController.navigate(MainRoute.PRIVACY) },
                            onNavigateToCustomization = { navController.navigate(MainRoute.CUSTOMIZATION) },
                            onNavigateToDesktopRemote = { navController.navigate(MainRoute.DESKTOP_REMOTE) },
                            onNavigateToAboutLegal = { navController.navigate(MainRoute.ABOUT_LEGAL) },
                            onNavigateToCredits = { navController.navigate(MainRoute.CREDITS) },
                            onNavigateToScrobbling = { navController.navigate(MainRoute.SCROBBLING) },
                            onOpenSetting = { route -> navController.navigate(route) },
                            listBottomPadding = contentPadding.calculateBottomPadding()
                        )
                    }
                    composable(MainRoute.CUSTOMIZATION) {
                        CustomizationScreen(
                            viewModel = viewModel(),
                            onBack = { navController.popBackStack() },
                            onNavigate = { route -> navController.navigate(route) },
                            listBottomPadding = contentPadding.calculateBottomPadding()
                        )
                    }
                    composable(CustomizationRoute.THEME) {
                        CustomizationThemeScreen(
                            viewModel = viewModel(),
                            onBack = { navController.popBackStack() },
                            listBottomPadding = contentPadding.calculateBottomPadding()
                        )
                    }
                    composable(CustomizationRoute.STARTUP_LIBRARY) {
                        CustomizationStartupLibraryScreen(
                            viewModel = viewModel(),
                            onBack = { navController.popBackStack() },
                            onNavigateToLibraryTabs = { navController.navigate(CustomizationRoute.LIBRARY_TABS) },
                            onNavigateToNavTabs = { navController.navigate(CustomizationRoute.NAV_TABS) },
                            listBottomPadding = contentPadding.calculateBottomPadding()
                        )
                    }
                    composable(CustomizationRoute.LIBRARY_TABS) {
                        CustomizationLibraryTabsScreen(
                            viewModel = viewModel(),
                            onBack = { navController.popBackStack() },
                            listBottomPadding = contentPadding.calculateBottomPadding()
                        )
                    }
                    composable(CustomizationRoute.NAV_TABS) {
                        CustomizationNavTabsScreen(
                            viewModel = viewModel(),
                            onBack = { navController.popBackStack() },
                            listBottomPadding = contentPadding.calculateBottomPadding()
                        )
                    }
                    composable(CustomizationRoute.NOW_PLAYING) {
                        CustomizationNowPlayingScreen(
                            viewModel = viewModel(),
                            onBack = { navController.popBackStack() },
                            listBottomPadding = contentPadding.calculateBottomPadding()
                        )
                    }
                    composable(CustomizationRoute.GESTURES) {
                        CustomizationGesturesScreen(
                            viewModel = viewModel(),
                            onBack = { navController.popBackStack() },
                            listBottomPadding = contentPadding.calculateBottomPadding()
                        )
                    }
                    composable(CustomizationRoute.PLAYBACK) {
                        CustomizationPlaybackScreen(
                            viewModel = viewModel(),
                            onBack = { navController.popBackStack() },
                            onOpenSleepTimer = { navController.navigate(MainRoute.SLEEP_TIMER) },
                            listBottomPadding = contentPadding.calculateBottomPadding()
                        )
                    }
                    composable(CustomizationRoute.AUDIO_ENGINE) {
                        CustomizationAudioEngineScreen(
                            viewModel = viewModel(),
                            onBack = { navController.popBackStack() },
                            listBottomPadding = contentPadding.calculateBottomPadding()
                        )
                    }
                    composable(CustomizationRoute.LYRICS) {
                        CustomizationLyricsScreen(
                            viewModel = viewModel(),
                            onBack = { navController.popBackStack() },
                            listBottomPadding = contentPadding.calculateBottomPadding()
                        )
                    }
                    composable(CustomizationRoute.STORAGE) {
                        CustomizationStorageScreen(
                            viewModel = viewModel(),
                            onBack = { navController.popBackStack() },
                            listBottomPadding = contentPadding.calculateBottomPadding()
                        )
                    }
                    composable(CustomizationRoute.HOME_FEED) {
                        CustomizationHomeFeedScreen(
                            viewModel = viewModel(),
                            onBack = { navController.popBackStack() },
                            listBottomPadding = contentPadding.calculateBottomPadding()
                        )
                    }
                    composable(MainRoute.SCROBBLING) {
                        ScrobbleSettingsScreen(
                            onBack = { navController.popBackStack() },
                            listBottomPadding = contentPadding.calculateBottomPadding()
                        )
                    }
                    composable(MainRoute.ABOUT_LEGAL) {
                        AboutLegalScreen(
                            onBack = { navController.popBackStack() },
                            listBottomPadding = contentPadding.calculateBottomPadding()
                        )
                    }
                    composable(MainRoute.CREDITS) {
                        CreditsScreen(
                            onBack = { navController.popBackStack() },
                            listBottomPadding = contentPadding.calculateBottomPadding()
                        )
                    }
                    composable(MainRoute.COMPANION_DEVICE) {
                        PairingScreen(
                            onFinish = { navController.popBackStack() },
                            onNavigateToSync = { navController.navigate(MainRoute.DEVICE_SYNC) },
                            onNavigateToNowPlaying = { navController.navigate(MainRoute.DEVICE_NOW_PLAYING) },
                            onNavigateToStorage = { navController.navigate(MainRoute.DEVICE_STORAGE) },
                            onNavigateToFirmware = { navController.navigate(MainRoute.DEVICE_FIRMWARE) },
                            onNavigateToDeviceSettings = { navController.navigate(MainRoute.DEVICE_SETTINGS) },
                            listBottomPadding = contentPadding.calculateBottomPadding(),
                            viewModel = pairingViewModel
                        )
                    }
                    composable(MainRoute.DEVICE_SYNC) {
                        DeviceSyncScreen(
                            libraryViewModel = libraryViewModel,
                            pairingViewModel = pairingViewModel,
                            onBack = { navController.popBackStack() },
                            listBottomPadding = contentPadding.calculateBottomPadding()
                        )
                    }
                    composable(MainRoute.DESKTOP_REMOTE) {
                        DesktopRemoteScreen(
                            desktop = desktopRemote,
                            onBack = { navController.popBackStack() },
                            onBrowseComputer = { navController.navigate(MainRoute.COMPUTER_LIBRARY) },
                            listBottomPadding = contentPadding.calculateBottomPadding()
                        )
                    }
                    composable(MainRoute.COMPUTER_LIBRARY) {
                        ComputerLibraryScreen(
                            playbackViewModel = playbackViewModel,
                            onBack = { navController.popBackStack() },
                            listBottomPadding = contentPadding.calculateBottomPadding()
                        )
                    }
                    composable(MainRoute.DEVICE_NOW_PLAYING) {
                        DeviceNowPlayingScreen(
                            pairingViewModel = pairingViewModel,
                            onBack = { navController.popBackStack() },
                            listBottomPadding = contentPadding.calculateBottomPadding()
                        )
                    }
                    composable(MainRoute.DEVICE_STORAGE) {
                        DeviceStorageScreen(
                            pairingViewModel = pairingViewModel,
                            onBack = { navController.popBackStack() },
                            listBottomPadding = contentPadding.calculateBottomPadding()
                        )
                    }
                    composable(MainRoute.DEVICE_FIRMWARE) {
                        DeviceFirmwareScreen(
                            pairingViewModel = pairingViewModel,
                            onBack = { navController.popBackStack() },
                            listBottomPadding = contentPadding.calculateBottomPadding()
                        )
                    }
                    composable(MainRoute.DEVICE_SETTINGS) {
                        DeviceSettingsScreen(
                            pairingViewModel = pairingViewModel,
                            onBack = { navController.popBackStack() },
                            listBottomPadding = contentPadding.calculateBottomPadding()
                        )
                    }
                    composable(MainRoute.MANAGE_SCAN_FOLDERS) {
                        ManageScanFoldersScreen(onBack = { navController.popBackStack() }, listBottomPadding = contentPadding.calculateBottomPadding())
                    }
                    composable(MainRoute.EXTERNAL_SERVICES) {
                        ExternalServicesScreen(onBack = { navController.popBackStack() }, listBottomPadding = contentPadding.calculateBottomPadding())
                    }
                    composable(MainRoute.EQUALIZER) {
                        EqualizerScreen(
                            onBack = { navController.popBackStack() },
                            listBottomPadding = contentPadding.calculateBottomPadding()
                        )
                    }
                    composable(MainRoute.BACKUP_RESTORE) {
                        BackupRestoreScreen(onBack = { navController.popBackStack() }, listBottomPadding = contentPadding.calculateBottomPadding())
                    }
                    composable(MainRoute.FIX_TAGS) {
                        FixTagsScreen(
                            libraryViewModel = libraryViewModel,
                            onBack = { navController.popBackStack() },
                            listBottomPadding = contentPadding.calculateBottomPadding()
                        )
                    }
                    composable(MainRoute.DUPLICATES) {
                        DuplicatesScreen(
                            libraryViewModel = libraryViewModel,
                            onBack = { navController.popBackStack() },
                            listBottomPadding = contentPadding.calculateBottomPadding()
                        )
                    }
                    composable(MainRoute.DOWNLOADS) {
                        DownloadsScreen(
                            libraryViewModel = libraryViewModel,
                            onBack = { navController.popBackStack() },
                            listBottomPadding = contentPadding.calculateBottomPadding()
                        )
                    }
                    composable(MainRoute.SLEEP_TIMER) {
                        PlaybackPreferencesScreen(
                            playbackViewModel = playbackViewModel,
                            onBack = { navController.popBackStack() },
                            listBottomPadding = contentPadding.calculateBottomPadding()
                        )
                    }
                    composable(MainRoute.PRIVACY) {
                        PrivacyScreen(viewModel = viewModel(), onBack = { navController.popBackStack() }, listBottomPadding = contentPadding.calculateBottomPadding())
                    }
                    composable(MainRoute.STATS) {
                        // Opened from Settings, Settings is behind it; as a tab, nothing is or the start tab is.
                        val openedAsTab = currentTab == MainRoute.STATS &&
                            (startTab == MainRoute.SETTINGS || navController.previousBackStackEntry?.destination?.route != MainRoute.SETTINGS)
                        StatsScreen(
                            libraryViewModel = libraryViewModel,
                            playlistViewModel = playlistViewModel,
                            playbackViewModel = playbackViewModel,
                            onBack = if (openedAsTab) null else { { navController.popBackStack() } },
                            onNavigateToNowPlaying = { scope.launch { scaffoldState.bottomSheetState.expand() } },
                            onNavigateToArtist = { artist -> navController.navigate(MainRoute.artistDetail(artist)) },
                            onNavigateToAlbum = { albumId -> navController.navigate(MainRoute.albumDetail(albumId)) },
                            onNavigateToPlaylist = { playlistId -> navController.navigate(MainRoute.playlistDetail(playlistId)) },
                            listBottomPadding = contentPadding.calculateBottomPadding(),
                            openRewindOf = rewindToOpen,
                            onRewindOpened = { rewindToOpen = null }
                        )
                    }
                    composable(
                        MainRoute.CONNECT_SERVER,
                        arguments = listOf(navArgument("protocol") { type = NavType.StringType })
                    ) { entry ->
                        val protocol = StreamingProtocol.valueOf(
                            entry.arguments?.getString("protocol") ?: StreamingProtocol.SUBSONIC.name
                        )
                        ConnectServerScreen(
                            protocol = protocol,
                            onDone = {
                                libraryViewModel.refresh()
                                navController.popBackStack()
                            },
                            onCancel = { navController.popBackStack() },
                            listBottomPadding = contentPadding.calculateBottomPadding()
                        )
                    }
                }
                // Here, as only the NavHost above makes the tabs, and it's composed later than the rest of the shell.
                LaunchedEffect(Unit) {
                    if (!initialTabHandled) {
                        // The composition starts with default preferences, so read the saved ones.
                        val saved = appPreferencesRepository.preferences.first()
                        val wantedRoute = when (saved.defaultStartScreen) {
                            DefaultStartScreen.HOME -> MainRoute.HOME
                            DefaultStartScreen.LIBRARY -> MainRoute.LIBRARY
                            DefaultStartScreen.LAST_OPENED -> saved.lastOpenedRoute
                                .takeIf { it in MainRoute.BOTTOM_TABS } ?: MainRoute.LIBRARY
                        }
                        val visible = saved.navTabOrder.filterNot { it in saved.hiddenNavTabs }.map { it.route() }
                        val targetRoute = wantedRoute.takeIf { it in visible } ?: MainRoute.LIBRARY
                        startTab = targetRoute
                        if (targetRoute != MainRoute.LIBRARY) {
                            navController.navigate(targetRoute) {
                                popUpTo(MainRoute.LIBRARY) {
                                    inclusive = true
                                }
                                launchSingleTop = true
                            }
                        }
                        // Only once the tab is picked, so a shell rebuilt while the settings were read picks it again.
                        initialTabHandled = true
                    }
                }
            }
        }

        AnimatedVisibility(
            visible = showChrome && (libraryState is LibraryUiState.Loading || libraryRefreshing),
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.TopCenter).statusBarsPadding()
        ) {
            LoadingBar()
        }

        // The handler added last gets back first, and the NavHost adds its own again as pages change, so this one
        // is added again whenever its state or the page changes. Plain page-to-page back, a tab back to the start tab
        // included, is left to the NavHost, which animates the predictive back gesture.
        val playerStep = backSteps.latest(BackLayer.PLAYER)
        val pageStep = backSteps.latest(BackLayer.PAGE)
        key(currentRoute, isSheetExpanded, nowPlayingView, playerStep, pageStep) {
            BackHandler(enabled = isSheetExpanded || pageStep != null) {
                when {
                    isSheetExpanded && playerStep != null -> playerStep.action()
                    isSheetExpanded && nowPlayingView != NowPlayingView.PLAYER -> nowPlayingView = NowPlayingView.PLAYER
                    isSheetExpanded -> scope.launch { scaffoldState.bottomSheetState.partialExpand() }
                    pageStep != null -> pageStep.action()
                }
            }
        }

        val navRoute = currentRoute.takeIf { it in MainRoute.BOTTOM_TABS && it != MainRoute.STATS } ?: currentTab
        val onSearchLongPress: () -> Unit = {
            if (currentRoute != MainRoute.SEARCH) navigateToTab(MainRoute.SEARCH)
            searchFocusRequestId++
        }
        if (showChrome && useRail) {
            Box(
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .fillMaxHeight()
                    .width(NAV_RAIL_WIDTH * (1f - fraction) + startInset)
                    .padding(start = startInset)
                    .clipToBounds()
            ) {
                NavRail(
                    tabs = visibleNavTabs,
                    currentRoute = navRoute,
                    contentAlpha = 1f - fraction,
                    onNavigate = ::navigateToTab,
                    onSearchLongPress = onSearchLongPress
                )
            }
        } else if (showChrome && !imeVisible) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .height(NAV_BAR_TOTAL_HEIGHT * (1f - fraction) + navigationBarInset)
                    .padding(start = startInset, end = endInset, bottom = navigationBarInset)
                    .clipToBounds()
            ) {
                BottomNavBar(
                    tabs = visibleNavTabs,
                    currentRoute = navRoute,
                    contentAlpha = 1f - fraction,
                    onNavigate = ::navigateToTab,
                    onSearchLongPress = onSearchLongPress
                )
            }
        }

        rewindOffer?.let { year ->
            RewindReadySheet(
                year = year,
                onOpen = {
                    rewindOffer = null
                    openRewind(year.toString())
                },
                onDismiss = { rewindOffer = null }
            )
        }

        if (whatsNew.isNotEmpty()) {
            WhatsNewSheet(notes = whatsNew, onDismiss = {
                whatsNew = emptyList()
                scope.launch { markReleaseNotesSeen(context, BuildConfig.VERSION_NAME) }
            })
        }

        updatePrompt?.let { update ->
            UpdateSheet(
                version = update.version,
                notes = update.notes,
                onDownload = {
                    openLink(context, update.url)
                    updatePrompt = null
                    scope.launch { markUpdatePrompted(context, update.version) }
                },
                // Shown again on the next daily check, until it's downloaded.
                onDismiss = { updatePrompt = null }
            )
        }

        if (resetSettings.isNotEmpty()) {
            fun dismiss() {
                resetSettings = emptySet()
                scope.launch(Dispatchers.IO) { ResetSettings.clear() }
            }
            val blackoutOn = ResetSettings.SERVICES in resetSettings
            AppDialog(
                title = stringResource(AppR.string.settings_reset_title),
                message = listOfNotNull(
                    stringResource(AppR.string.settings_reset_message),
                    stringResource(AppR.string.settings_reset_services).takeIf { blackoutOn },
                    stringResource(AppR.string.settings_reset_preferences).takeIf { ResetSettings.PREFERENCES in resetSettings },
                    stringResource(AppR.string.settings_reset_likes).takeIf { ResetSettings.LIKES in resetSettings }
                ).joinToString("\n\n"),
                onDismiss = ::dismiss,
                dismissLabel = stringResource(AppR.string.action_ok).takeIf { blackoutOn },
                confirmLabel = stringResource(if (blackoutOn) AppR.string.settings_reset_open_services else AppR.string.action_ok),
                onConfirm = {
                    dismiss()
                    if (blackoutOn) navController.navigate(MainRoute.EXTERNAL_SERVICES) { launchSingleTop = true }
                }
            )
        }

        if (discordInvite) {
            DiscordInviteSheet(
                onJoin = {
                    openLink(context, DISCORD_INVITE_URL)
                    discordInvite = false
                    scope.launch { appPreferencesRepository.setDiscordInviteJoined() }
                },
                onDismiss = { discordInvite = false }
            )
        }

        if (showDevices) {
            DeviceConnectSheet(
                desktop = desktopRemote,
                phoneSong = playbackState.currentSong.takeIf { !desktopState.controlling },
                onSelectPhone = {
                    desktopRemote.requestTransfer(toDesktop = false)
                    showDevices = false
                },
                onSelectDesktop = {
                    desktopRemote.requestTransfer(toDesktop = true)
                    showDevices = false
                },
                onSetUpDesktop = {
                    showDevices = false
                    navController.navigate(MainRoute.DESKTOP_REMOTE) { launchSingleTop = true }
                },
                onDismiss = { showDevices = false }
            )
        }
    }
    }
    }
}
