package `in`.caffeinelabs.cassettecat.ui.screens.nowplaying

import android.content.res.Configuration
import androidx.compose.foundation.layout.widthIn
import androidx.compose.ui.Alignment
import androidx.compose.animation.Crossfade
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.ui.unit.Dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.lerp
import `in`.caffeinelabs.cassettecat.R as AppR
import `in`.caffeinelabs.cassettecat.data.download.SongDownloadRepository
import `in`.caffeinelabs.cassettecat.data.library.MusicSource
import `in`.caffeinelabs.cassettecat.data.library.isFromAnotherDevice
import `in`.caffeinelabs.cassettecat.data.library.Playlist
import `in`.caffeinelabs.cassettecat.ui.components.EmptyState
import `in`.caffeinelabs.cassettecat.ui.playback.PlaybackViewModel
import `in`.caffeinelabs.cassettecat.ui.util.LocalAppPreferences
import `in`.caffeinelabs.cassettecat.ui.util.ScreenshotCaptureEvents
import `in`.caffeinelabs.cassettecat.ui.theme.artScrim
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch

enum class NowPlayingView { PLAYER, QUEUE, LYRICS }

/**
 * Whether the player can be seen. It stays composed behind the mini player so it opens at once, but its animations rest
 * while it's out of sight, so they don't keep the screen redrawing all through playback.
 */
val LocalNowPlayingShown = compositionLocalOf { true }

@OptIn(ExperimentalSharedTransitionApi::class)
@Suppress("ConfigurationScreenWidthHeight")
@Composable
fun NowPlayingContent(
    playbackViewModel: PlaybackViewModel,
    modifier: Modifier = Modifier,
    fraction: Float = 1f,
    collapsedArtRect: State<Rect?>? = null,
    activeView: NowPlayingView = NowPlayingView.PLAYER,
    onActiveViewChange: (NowPlayingView) -> Unit = {},
    onCollapseRequest: () -> Unit = {},
    onNavigateToArtist: (String) -> Unit = {},
    onNavigateToAlbum: (String) -> Unit = {},
    playlists: List<Playlist> = emptyList(),
    onSaveQueue: (String, List<String>) -> Unit = { _, _ -> },
    onNavigateToPlaylist: (String) -> Unit = {},
    onNavigateToEqualizer: () -> Unit = {},
    onNavigateToDriveMode: () -> Unit = {},
    drawBehindSystemBars: Boolean = false,
    onHeaderDragProgressChange: (Float) -> Unit = {},
    onOpenDevices: (() -> Unit)? = null
) {
    val preferences = LocalAppPreferences.current
    val state by playbackViewModel.playbackState.collectAsStateWithLifecycle()
    // Out of sight it keeps the place it last showed, so playback's ticks don't rebuild it several times a second.
    val shown = LocalNowPlayingShown.current
    val positionFlow = remember(shown) { if (shown) playbackViewModel.positionMs else MutableStateFlow(playbackViewModel.positionMs.value) }
    val positionMs by positionFlow.collectAsStateWithLifecycle()
    val isFavorite by playbackViewModel.isCurrentSongFavorite.collectAsStateWithLifecycle()
    val syncedLyrics by playbackViewModel.syncedLyrics.collectAsStateWithLifecycle()
    val fallbackLyrics by playbackViewModel.fallbackLyrics.collectAsStateWithLifecycle()
    val lyricsProvider by playbackViewModel.lyricsProvider.collectAsStateWithLifecycle()
    val isLoadingLyrics by playbackViewModel.isLoadingLyrics.collectAsStateWithLifecycle()
    val lyricsSongId by playbackViewModel.lyricsSongId.collectAsStateWithLifecycle()
    val sleepTimerEndMs by playbackViewModel.sleepTimerEndMs.collectAsStateWithLifecycle()
    val listeningRoom by playbackViewModel.listeningRoom.collectAsStateWithLifecycle()
    val controlledDesktop by playbackViewModel.controlledDesktop.collectAsStateWithLifecycle()
    val deviceName = controlledDesktop?.let { it.name ?: stringResource(AppR.string.desktop_remote_your_computer) }
    val song = state.currentSong

    val sheetState = rememberNowPlayingSheetState()
    val context = LocalContext.current
    val downloadRepository = remember { SongDownloadRepository.getInstance(context) }
    val latestSong by rememberUpdatedState(song)
    val isNowPlayingExpanded = fraction > 0.6f
    val latestExpanded by rememberUpdatedState(isNowPlayingExpanded)

    LaunchedEffect(Unit) {
        ScreenshotCaptureEvents.events.collect {
            if (latestSong != null && latestExpanded) {
                sheetState.showScreenshotSuggestion = true
            }
        }
    }

    val hasLyrics = remember(syncedLyrics, state.currentLyrics, fallbackLyrics) {
        !syncedLyrics.isNullOrEmpty() || !state.currentLyrics.isNullOrBlank() || !fallbackLyrics.isNullOrBlank()
    }

    val queueListState = rememberLazyListState()
    val lyricsScrollState = rememberScrollState()
    val lyricsListState = rememberLazyListState()
    val density = LocalDensity.current

    var lyricsControlsVisible by remember(activeView) { mutableStateOf(false) }
    var queueControlsVisible by remember(activeView) { mutableStateOf(false) }
    var userInteractionCounter by remember { mutableIntStateOf(0) }

    val chromeVisible = when (activeView) {
        NowPlayingView.PLAYER -> true
        NowPlayingView.QUEUE -> queueControlsVisible || !state.playWhenReady
        NowPlayingView.LYRICS -> lyricsControlsVisible || !state.playWhenReady
    }

    LaunchedEffect(userInteractionCounter, state.isPlaying, activeView, queueControlsVisible, lyricsControlsVisible) {
        if (state.isPlaying) {
            if (activeView == NowPlayingView.QUEUE && queueControlsVisible) {
                delay(4_000L)
                queueControlsVisible = false
            } else if (activeView == NowPlayingView.LYRICS && lyricsControlsVisible) {
                delay(4_000L)
                lyricsControlsVisible = false
            }
        }
    }

    var headerDragOffsetPx by remember { mutableFloatStateOf(0f) }
    val dragScope = rememberCoroutineScope()
    val headerDragCapPx = with(density) { LocalConfiguration.current.screenHeightDp.dp.toPx() }
    val headerDragRevealPx = with(density) { HEADER_DRAG_REVEAL_DISTANCE.toPx() }
    val currentOnHeaderDragProgressChange by rememberUpdatedState(onHeaderDragProgressChange)

    LaunchedEffect(headerDragOffsetPx, headerDragRevealPx) {
        currentOnHeaderDragProgressChange((headerDragOffsetPx / headerDragRevealPx).coerceIn(0f, 1f))
    }
    DisposableEffect(Unit) {
        onDispose { currentOnHeaderDragProgressChange(0f) }
    }

    val skipNext: () -> Unit = { playbackViewModel.skipNext() }
    val skipPrevious: () -> Unit = { playbackViewModel.skipPrevious() }
    val handleCollapseRequest: () -> Unit = {
        dragScope.launch {
            animate(
                headerDragOffsetPx,
                headerDragCapPx,
                animationSpec = tween(HEADER_COLLAPSE_EXIT_MS, easing = SmoothEasing)
            ) { value, _ ->
                headerDragOffsetPx = value
            }
            onActiveViewChange(NowPlayingView.PLAYER)
            headerDragOffsetPx = 0f
        }
    }
    val handleHeaderDrag: (Float) -> Unit = { delta ->
        headerDragOffsetPx = (headerDragOffsetPx + delta).coerceIn(0f, headerDragCapPx)
    }
    val handleHeaderSpringBack: () -> Unit = {
        val start = headerDragOffsetPx
        dragScope.launch {
            animate(start, 0f, animationSpec = tween(HEADER_SPRING_BACK_MS, easing = SmoothEasing)) { value, _ ->
                headerDragOffsetPx = value
            }
        }
    }

    val cornerRadius = lerp(28.dp, 0.dp, fraction)
    Box(
        modifier = modifier
            .fillMaxSize()
            .then(
                if (fraction < 0.99f) {
                    Modifier.clip(RoundedCornerShape(topStart = cornerRadius, topEnd = cornerRadius))
                } else {
                    Modifier
                }
            )
            .background(MaterialTheme.colorScheme.surface)
    ) {
        if (song != null) NowPlayingBackdrop(song)
        val lyricsScrimAlpha by animateFloatAsState(
            targetValue = if (activeView == NowPlayingView.LYRICS) 0.52f else 0f,
            animationSpec = tween(VIEW_TRANSITION_MS, easing = SmoothEasing),
            label = "lyricsScrimAlpha"
        )
        if (lyricsScrimAlpha > 0.01f) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(MaterialTheme.colorScheme.artScrim.copy(alpha = lyricsScrimAlpha))
            )
        }
        // Upright on a tablet, the player keeps a phone's width; sideways it lays out across the window.
        val isLandscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
        Column(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .widthIn(max = if (isLandscape) Dp.Unspecified else NOW_PLAYING_MAX_WIDTH)
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.statusBars)
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))
                .padding(top = 12.dp, bottom = 20.dp)
        ) {
            if (song == null) {
                EmptyState(
                    useVinyl = true,
                    title = stringResource(AppR.string.now_playing_empty_title),
                    message = stringResource(AppR.string.now_playing_empty_message),
                    actionLabel = stringResource(AppR.string.now_playing_browse_library),
                    onAction = onCollapseRequest,
                    modifier = Modifier.fillMaxSize()
                )
                return@Column
            }

            if (song.source == MusicSource.Radio) {
                RadioNowPlayingView(
                    song = song,
                    state = state,
                    isFavorite = isFavorite,
                    listeningRoomState = listeningRoom,
                    expandFraction = fraction,
                    collapsedArtRect = collapsedArtRect,
                    onToggleFavorite = { playbackViewModel.toggleFavoriteForCurrentSong() },
                    onShowMenu = { sheetState.showMenu = true },
                    onTogglePlayPause = { playbackViewModel.togglePlayPause() },
                    onSkipPrevious = { playbackViewModel.skipPrevious() },
                    onSkipNext = { playbackViewModel.skipNext() }
                )
                return@Column
            }

            Crossfade(
                targetState = activeView,
                modifier = Modifier.fillMaxSize(),
                animationSpec = tween(VIEW_TRANSITION_MS, easing = SmoothEasing),
                label = "nowPlayingView"
            ) { view ->
                when (view) {
                    NowPlayingView.QUEUE -> NowPlayingQueueView(
                        song = song,
                        state = state,
                        positionMs = positionMs,
                        isFavorite = isFavorite,
                        chromeVisible = chromeVisible,
                        queueListState = queueListState,
                        activeView = activeView,
                        playbackViewModel = playbackViewModel,
                        onActiveViewChange = onActiveViewChange,
                        onToggleFavorite = { playbackViewModel.toggleFavoriteForCurrentSong() },
                        onShowMenu = { sheetState.showMenu = true },
                        onShowGoToMenu = { sheetState.showGoToMenu = true },
                        onCollapseRequest = onCollapseRequest,
                        onHeaderDrag = {},
                        onHeaderSpringBack = {},
                        onSkipNext = skipNext,
                        onSkipPrevious = skipPrevious,
                        onPlaySong = { playbackViewModel.playFromQueue(it) },
                        onSaveQueue = if (!song.isFromAnotherDevice) {
                            { sheetState.showSaveQueue = true }
                        } else {
                            null
                        },
                        onQueueInteraction = {
                            queueControlsVisible = !queueControlsVisible
                            userInteractionCounter++
                        },
                        onQueueScrollDelta = { delta ->
                            if (delta > 1.5f) {
                                queueControlsVisible = true
                                userInteractionCounter++
                            } else if (delta < -1.5f) {
                                queueControlsVisible = false
                            }
                        }
                    )

                    NowPlayingView.LYRICS -> NowPlayingLyricsView(
                        song = song,
                        state = state,
                        positionMs = positionMs,
                        syncedLyrics = syncedLyrics.takeIf { lyricsSongId == song.id },
                        fallbackLyrics = fallbackLyrics.takeIf { lyricsSongId == song.id },
                        lyricsProvider = lyricsProvider,
                        isLoadingLyrics = isLoadingLyrics || lyricsSongId != song.id,
                        isFavorite = isFavorite,
                        chromeVisible = chromeVisible,
                        lyricsScrollState = lyricsScrollState,
                        lyricsListState = lyricsListState,
                        activeView = activeView,
                        playbackViewModel = playbackViewModel,
                        onActiveViewChange = onActiveViewChange,
                        onToggleFavorite = { playbackViewModel.toggleFavoriteForCurrentSong() },
                        onShowMenu = { sheetState.showMenu = true },
                        onShowGoToMenu = { sheetState.showGoToMenu = true },
                        onCollapseRequest = onCollapseRequest,
                        onHeaderDrag = {},
                        onHeaderSpringBack = {},
                        onSkipNext = skipNext,
                        onSkipPrevious = skipPrevious,
                        onUserSeekOrInteraction = { isSeek ->
                            if (isSeek) {
                                lyricsControlsVisible = true
                            } else {
                                lyricsControlsVisible = !lyricsControlsVisible
                            }
                            userInteractionCounter++
                        },
                        onScrollDelta = { deltaY ->
                            if (deltaY > 1.5f) {
                                lyricsControlsVisible = true
                                userInteractionCounter++
                            } else if (deltaY < -1.5f) {
                                lyricsControlsVisible = false
                            }
                        }
                    )

                    NowPlayingView.PLAYER -> NowPlayingPlayerView(
                        song = song,
                        state = state,
                        positionMs = positionMs,
                        isFavorite = isFavorite,
                        listeningRoomState = listeningRoom,
                        expandFraction = fraction,
                        collapsedArtRect = collapsedArtRect,
                        activeView = activeView,
                        playbackViewModel = playbackViewModel,
                        onActiveViewChange = onActiveViewChange,
                        onToggleFavorite = { playbackViewModel.toggleFavoriteForCurrentSong() },
                        onShowMenu = { sheetState.showMenu = true },
                        onShowGoToMenu = { sheetState.showGoToMenu = true },
                        onSkipNext = skipNext,
                        onSkipPrevious = skipPrevious,
                        deviceName = deviceName,
                        onOpenDevices = onOpenDevices
                    )
                }
            }
        }
    }

    val queueSongs = remember(state.currentSong?.id, state.upNext) {
        (listOfNotNull(state.currentSong) + state.upNext)
            .filter { !it.isFromAnotherDevice && it.source != MusicSource.Radio }
            .distinctBy { it.id }
    }

    NowPlayingScreenSheetsHost(
        song = song,
        isFavorite = isFavorite,
        sleepTimerEndMs = sleepTimerEndMs,
        playlists = playlists,
        queueSongs = queueSongs,
        listeningRoom = listeningRoom,
        playbackViewModel = playbackViewModel,
        downloadRepository = downloadRepository,
        context = context,
        sheetState = sheetState,
        onNavigateToArtist = onNavigateToArtist,
        onNavigateToAlbum = onNavigateToAlbum,
        onNavigateToPlaylist = onNavigateToPlaylist,
        onNavigateToEqualizer = onNavigateToEqualizer,
        onSaveQueue = onSaveQueue,
        syncedLyrics = syncedLyrics,
        fallbackLyrics = fallbackLyrics,
        onActiveViewChange = onActiveViewChange,
        onNavigateToDriveMode = onNavigateToDriveMode
    )
}

private val NOW_PLAYING_MAX_WIDTH = 640.dp
internal val HEADER_COLLAPSE_DRAG_THRESHOLD = 80.dp
private val HEADER_DRAG_REVEAL_DISTANCE = 250.dp
internal val HEADER_COLLAPSE_FLING_VELOCITY = 900.dp
private const val HEADER_COLLAPSE_EXIT_MS = 400
private const val HEADER_SPRING_BACK_MS = 320
private const val VIEW_TRANSITION_MS = 550
internal const val CHROME_DRAG_FADE_FLOOR = 0.6f

internal val SmoothEasing = CubicBezierEasing(0.42f, 0f, 0.58f, 1f)
