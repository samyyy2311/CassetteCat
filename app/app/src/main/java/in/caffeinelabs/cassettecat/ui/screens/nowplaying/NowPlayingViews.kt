package `in`.caffeinelabs.cassettecat.ui.screens.nowplaying

import `in`.caffeinelabs.cassettecat.ui.screens.settings.listeningRoomStatus
import android.content.res.Configuration
import `in`.caffeinelabs.cassettecat.ui.navigation.AppBackHandler
import `in`.caffeinelabs.cassettecat.ui.navigation.BackLayer
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import `in`.caffeinelabs.cassettecat.ui.components.AlbumArt
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import com.composables.icons.lucide.R
import `in`.caffeinelabs.cassettecat.R as AppR
import `in`.caffeinelabs.cassettecat.data.library.Song
import `in`.caffeinelabs.cassettecat.data.listeningroom.ListeningRoomRole
import `in`.caffeinelabs.cassettecat.data.listeningroom.ListeningRoomState
import `in`.caffeinelabs.cassettecat.data.playback.AudioSpectrum
import `in`.caffeinelabs.cassettecat.data.playback.LyricLine
import `in`.caffeinelabs.cassettecat.data.playback.PlaybackUiState
import `in`.caffeinelabs.cassettecat.data.playback.SPECTRUM_BANDS
import `in`.caffeinelabs.cassettecat.data.playback.adjustLyricsSync
import `in`.caffeinelabs.cassettecat.data.settings.EffectsLevel
import `in`.caffeinelabs.cassettecat.data.settings.PlayerControlsStyle
import `in`.caffeinelabs.cassettecat.data.settings.VisualizerStyle
import `in`.caffeinelabs.cassettecat.ui.components.QueueList
import `in`.caffeinelabs.cassettecat.ui.playback.PlaybackViewModel
import `in`.caffeinelabs.cassettecat.ui.theme.IbmPlexMonoFontFamily
import `in`.caffeinelabs.cassettecat.ui.util.LocalAppPreferences
import `in`.caffeinelabs.cassettecat.ui.util.LocalEffectsLevel
import `in`.caffeinelabs.cassettecat.ui.util.hapticClick
import `in`.caffeinelabs.cassettecat.ui.util.rememberSystemAnimationsOff

@Composable
internal fun NowPlayingPlayerView(
    song: Song,
    state: PlaybackUiState,
    positionMs: Long,
    isFavorite: Boolean,
    listeningRoomState: ListeningRoomState,
    expandFraction: Float,
    collapsedArtRect: State<Rect?>?,
    activeView: NowPlayingView,
    playbackViewModel: PlaybackViewModel,
    onActiveViewChange: (NowPlayingView) -> Unit,
    onToggleFavorite: () -> Unit,
    onShowMenu: () -> Unit,
    onShowGoToMenu: () -> Unit,
    onSkipNext: () -> Unit,
    onSkipPrevious: () -> Unit,
    deviceName: String? = null,
    onOpenDevices: (() -> Unit)? = null
) {
    val preferences = LocalAppPreferences.current
    val isLandscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
    val isClickWheel = preferences.playerControlsStyle == PlayerControlsStyle.CLICK_WHEEL
    // Like the app's other motion it needs full effects, and with system animations off it isn't drawn or analysed.
    val animationsOff = rememberSystemAnimationsOff()
    val visualizerStyle = preferences.nowPlayingVisualizer
        .takeUnless { animationsOff || LocalEffectsLevel.current != EffectsLevel.FULL } ?: VisualizerStyle.OFF
    var artWidthPx by remember { mutableIntStateOf(0) }
    val visualizer: @Composable ColumnScope.() -> Unit = {
        if (visualizerStyle != VisualizerStyle.OFF) {
            CoverVisualizer(
                style = visualizerStyle,
                width = with(LocalDensity.current) { artWidthPx.toDp() },
                listening = state.isPlaying && LocalNowPlayingShown.current
            )
        }
    }

    val art: @Composable (Modifier) -> Unit = { modifier ->
        AlbumArtCarousel(
            currentSong = song,
            previousSong = state.previousInQueue,
            nextSong = state.upNext.firstOrNull(),
            onSwipeNext = onSkipNext,
            onSwipePrevious = onSkipPrevious,
            collapsedArtRect = collapsedArtRect,
            expandFraction = expandFraction,
            onSwipeUp = {
                if (preferences.swipeUpLyricsEnabled) {
                    onActiveViewChange(NowPlayingView.LYRICS)
                }
            },
            isPlaying = state.isPlaying,
            modifier = modifier.onSizeChanged { artWidthPx = it.width }
        )
    }

    val info: @Composable () -> Unit = {
        TitleRow(
            song = song,
            isFavorite = isFavorite,
            showThumbnail = false,
            audioFormat = state.audioFormat,
            onToggleFavorite = onToggleFavorite,
            onShowMenu = onShowMenu,
            onArtistClick = onShowGoToMenu
        )
        if (listeningRoomState.role != ListeningRoomRole.NONE) {
            Spacer(Modifier.height(8.dp))
            StatusPill(R.drawable.lucide_ic_users, listeningRoomStatus(listeningRoomState))
        }
        // The scrubber's touch area already adds space above its track.
        Spacer(Modifier.height(8.dp))
        val chromeDragAlpha = ((expandFraction - CHROME_DRAG_FADE_FLOOR) / (1f - CHROME_DRAG_FADE_FLOOR))
            .coerceIn(0f, 1f)
        if (isClickWheel) {
            ClickWheelControlsRow(
                positionMs = positionMs,
                durationMs = state.durationMs,
                onSeek = { playbackViewModel.seekTo(it) },
                onSkipPrevious = onSkipPrevious,
                isPlaying = state.isPlaying,
                playWhenReady = state.playWhenReady,
                onTogglePlayPause = { playbackViewModel.togglePlayPause() },
                onSkipNext = onSkipNext,
                onMenu = onShowMenu,
                isShuffleEnabled = state.isShuffleEnabled,
                onToggleShuffle = { playbackViewModel.toggleShuffle() },
                repeatMode = state.repeatMode,
                onCycleRepeatMode = { playbackViewModel.cycleRepeatMode() },
                modifier = Modifier.graphicsLayer { alpha = chromeDragAlpha },
                waveform = rememberWaveform(song)
            )
        } else {
            PlaybackControls(
                state, positionMs, playbackViewModel, onSkipNext, onSkipPrevious,
                modifier = Modifier.graphicsLayer { alpha = chromeDragAlpha }
            )
        }
    }

    if (isLandscape) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 20.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.fillMaxHeight(0.85f), horizontalAlignment = Alignment.CenterHorizontally) {
                art(
                    Modifier
                        .weight(1f, fill = false)
                        .aspectRatio(1f, matchHeightConstraintsFirst = true)
                )
                visualizer()
            }
            Spacer(Modifier.width(28.dp))
            Column(
                modifier = Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState())
            ) {
                info()
                Spacer(Modifier.height(24.dp))
                LyricsQueueToggleRow(activeView, onActiveViewChange, onOpenDevices, deviceName)
            }
        }
    } else {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 20.dp)
        ) {
            if (isClickWheel) {
                // The wheel needs a fixed height, so the artwork gives up room instead of the gaps.
                Spacer(Modifier.height(16.dp))
                art(
                    Modifier
                        .align(Alignment.CenterHorizontally)
                        .weight(1f, fill = false)
                        .aspectRatio(1f, matchHeightConstraintsFirst = true)
                )
                visualizer()
                Spacer(Modifier.height(24.dp))
            } else {
                Spacer(Modifier.weight(4f))
                art(
                    Modifier
                        .align(Alignment.CenterHorizontally)
                        .aspectRatio(1f)
                )
                visualizer()
                Spacer(Modifier.weight(3f))
            }
            info()
            // The bottom row's touch targets already add 12 dp, so this evens the wheel's gaps above and below.
            Spacer(Modifier.height(if (isClickWheel) 8.dp else 64.dp))
            LyricsQueueToggleRow(activeView, onActiveViewChange, onOpenDevices, deviceName)
        }
    }
}

private const val VISUALIZER_EASE_NANOS = 70_000_000f
private const val VISUALIZER_FLAT = 0.01f
private const val METER_ROWS = 8
// Seconds a peak takes to fall the meter's full height.
private const val METER_PEAK_FALL_S = 1.6f
private const val DOT_ROWS = 4

@Composable
private fun ColumnScope.CoverVisualizer(style: VisualizerStyle, width: Dp, listening: Boolean) {
    LifecycleStartEffect(listening) {
        AudioSpectrum.listening = listening
        onStopOrDispose { AudioSpectrum.listening = false }
    }
    // The analysis updates 30 times a second; easing toward it on every frame keeps the motion from stepping.
    val levels = remember { FloatArray(SPECTRUM_BANDS) }
    val peaks = remember { FloatArray(SPECTRUM_BANDS) }
    var frameNanos by remember { mutableLongStateOf(0L) }
    LaunchedEffect(listening) {
        var last = 0L
        // On pause the shape eases down to flat before it disappears, rather than vanishing mid-movement.
        while (listening || levels.any { it > VISUALIZER_FLAT }) {
            withFrameNanos { now ->
                val seconds = if (last == 0L) 0f else (now - last) / 1e9f
                val step = if (last == 0L) 0f else 1f - exp(-(now - last) / VISUALIZER_EASE_NANOS)
                last = now
                val target = AudioSpectrum.bars.value
                for (i in levels.indices) {
                    levels[i] += ((if (listening) target[i] else 0f) - levels[i]) * step
                    peaks[i] = if (listening) max(levels[i], peaks[i] - seconds / METER_PEAK_FALL_S) else levels[i]
                }
                frameNanos = now
            }
        }
        levels.fill(0f)
        peaks.fill(0f)
        frameNanos = 0L
    }
    val accent = MaterialTheme.colorScheme.tertiary
    val peakColor = MaterialTheme.colorScheme.onSurface
    // The space stays while paused, so the controls below don't jump when the visualizer comes and goes.
    Canvas(
        Modifier
            .align(Alignment.CenterHorizontally)
            .padding(top = 20.dp, bottom = 8.dp)
            .width(width)
            .height(52.dp)
    ) {
        if (frameNanos == 0L) return@Canvas
        when (style) {
            VisualizerStyle.METER -> drawMeter(levels, peaks, accent, peakColor)
            VisualizerStyle.DOTS -> drawMirroredDots(levels, accent)
            VisualizerStyle.LINES -> drawLayeredLines(levels, accent, frameNanos)
            VisualizerStyle.OFF -> Unit
        }
    }
}

// One column per band, lit segment by segment; the top lit segment is partly lit so small changes still show.
private fun DrawScope.drawMeter(levels: FloatArray, peaks: FloatArray, accent: Color, peakColor: Color) {
    val columnGap = 3.dp.toPx()
    val rowGap = 3.dp.toPx()
    val cellWidth = (size.width - columnGap * (SPECTRUM_BANDS - 1)) / SPECTRUM_BANDS
    val cellHeight = (size.height - rowGap * (METER_ROWS - 1)) / METER_ROWS
    if (cellWidth <= 0f || cellHeight <= 0f) return
    val radius = CornerRadius(1.5.dp.toPx())
    val peakMarker = peakColor.copy(alpha = 0.7f)
    for (band in 0 until SPECTRUM_BANDS) {
        val left = band * (cellWidth + columnGap)
        val lit = levels[band] * METER_ROWS
        for (row in 0 until METER_ROWS) {
            val top = size.height - (row + 1) * cellHeight - row * rowGap
            val fill = (lit - row).coerceIn(0f, 1f)
            if (fill <= 0f) break
            drawRoundRect(accent.copy(alpha = fill), Offset(left, top), Size(cellWidth, cellHeight), radius)
        }
        if (peaks[band] > 0.02f) {
            val peakRow = (peaks[band] * METER_ROWS).toInt().coerceAtMost(METER_ROWS - 1)
            val top = size.height - (peakRow + 1) * cellHeight - peakRow * rowGap
            drawRoundRect(peakMarker, Offset(left, top), Size(cellWidth, cellHeight * 0.25f), radius)
        }
    }
}

// One column per band, growing up and down from a centre row; the outermost dot fades in with the level.
private fun DrawScope.drawMirroredDots(levels: FloatArray, accent: Color) {
    val step = size.width / SPECTRUM_BANDS
    val middle = size.height / 2
    val rowStep = middle / (DOT_ROWS + 0.5f)
    val radius = min(step, rowStep) * 0.32f
    for (band in 0 until SPECTRUM_BANDS) {
        val x = band * step + step / 2
        drawCircle(accent.copy(alpha = 0.25f), radius * 0.8f, Offset(x, middle))
        val lit = levels[band] * DOT_ROWS
        for (row in 1..DOT_ROWS) {
            val fill = (lit - row + 1).coerceIn(0f, 1f)
            if (fill <= 0f) break
            // Dots further out are a little fainter, so the shape reads from the centre.
            val color = accent.copy(alpha = fill * (1f - 0.12f * (row - 1)))
            drawCircle(color, radius, Offset(x, middle - row * rowStep))
            drawCircle(color, radius, Offset(x, middle + row * rowStep))
        }
    }
}

// Bass, mids and highs each drawn as a line whose height along its length follows those bands' levels.
private fun DrawScope.drawLayeredLines(levels: FloatArray, accent: Color, frameNanos: Long) {
    val seconds = frameNanos / 1e9
    val groups = listOf(0 until 8, 8 until 20, 20 until SPECTRUM_BANDS)
    val middle = size.height / 2
    groups.forEachIndexed { index, bands ->
        val path = Path()
        val points = 96
        for (point in 0..points) {
            val u = point.toFloat() / points
            val position = bands.first + u * (bands.count() - 1)
            val low = position.toInt().coerceAtMost(bands.last)
            val high = (low + 1).coerceAtMost(bands.last)
            val level = levels[low] + (levels[high] - levels[low]) * (position - low)
            // Tapered at both ends so each line starts and finishes on the centre.
            val envelope = sin(PI * u).toFloat()
            val wave = sin(u * (4 + index * 3) * PI + seconds * (2.4 + index * 0.9) + index).toFloat()
            val x = u * size.width
            val y = middle + wave * envelope * level * middle * 0.9f
            if (point == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        drawPath(path, accent.copy(alpha = 1f - index * 0.28f), style = Stroke(width = (if (index == 0) 2f else 1.5f).dp.toPx()))
    }
}

@Composable
internal fun StatusPill(iconRes: Int, text: String) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .clip(RoundedCornerShape(20.dp))
            .background(MaterialTheme.colorScheme.tertiary.copy(alpha = 0.15f))
            .padding(horizontal = 12.dp, vertical = 6.dp)
    ) {
        Icon(
            painter = painterResource(iconRes),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.tertiary,
            modifier = Modifier.height(14.dp).width(14.dp)
        )
        Spacer(Modifier.width(6.dp))
        Text(
            text,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.tertiary
        )
    }
}

@Composable
internal fun NowPlayingQueueView(
    song: Song,
    state: PlaybackUiState,
    positionMs: Long,
    isFavorite: Boolean,
    chromeVisible: Boolean,
    queueListState: LazyListState,
    activeView: NowPlayingView,
    playbackViewModel: PlaybackViewModel,
    onActiveViewChange: (NowPlayingView) -> Unit,
    onToggleFavorite: () -> Unit,
    onShowMenu: () -> Unit,
    onShowGoToMenu: () -> Unit,
    onCollapseRequest: () -> Unit,
    onSkipNext: () -> Unit,
    onSkipPrevious: () -> Unit,
    onPlaySong: (Song) -> Unit,
    onSaveQueue: (() -> Unit)?,
    onQueueInteraction: () -> Unit,
    onQueueScrollDelta: (Float) -> Unit
) {
    LaunchedEffect(Unit) {
        val upNextHeaderIndex = if (state.history.isNotEmpty()) state.history.size + 1 else 0
        queueListState.scrollToItem(upNextHeaderIndex)
    }
    Column(modifier = Modifier.fillMaxSize()) {
        TitleRow(
            song = song,
            isFavorite = isFavorite,
            showThumbnail = true,
            audioFormat = state.audioFormat,
            onToggleFavorite = onToggleFavorite,
            onShowMenu = onShowMenu,
            onArtistClick = onShowGoToMenu,
            onThumbnailClick = { onActiveViewChange(NowPlayingView.PLAYER) },
            onCollapseRequest = onCollapseRequest,
            enableHeaderDrag = true,
            modifier = Modifier.padding(horizontal = 20.dp)
        )
        Spacer(Modifier.height(16.dp))
        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            QueueList(
                upNext = state.upNext,
                history = state.history,
                onSongClick = onPlaySong,
                onReorderUpNext = { from, to -> playbackViewModel.moveInUpNext(from, to) },
                onRemoveUpNext = { playbackViewModel.removeFromUpNext(it.id) },
                onClearHistory = { playbackViewModel.clearHistory() },
                onSaveQueue = onSaveQueue,
                instantMixSeed = playbackViewModel.instantMixSeed.collectAsStateWithLifecycle().value,
                onScrollDelta = onQueueScrollDelta,
                bottomPaddingDp = 200.dp,
                controlsVisible = chromeVisible,
                onInteraction = onQueueInteraction,
                state = queueListState,
                modifier = Modifier.fillMaxSize()
            )
            NowPlayingBottomControls(
                state = state,
                positionMs = positionMs,
                chromeVisible = chromeVisible,
                activeView = activeView,
                playbackViewModel = playbackViewModel,
                onActiveViewChange = onActiveViewChange,
                onSkipNext = onSkipNext,
                onSkipPrevious = onSkipPrevious
            )
            val removal by playbackViewModel.queueRemoval.collectAsStateWithLifecycle()
            // Called by its full name: the Column around this Box would otherwise pick ColumnScope's version.
            androidx.compose.animation.AnimatedVisibility(
                visible = removal != null,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier.align(Alignment.TopCenter).padding(top = 8.dp)
            ) {
                removal?.let { QueueUndoBar(it.song.title, onUndo = { playbackViewModel.undoQueueRemoval() }) }
            }
        }
    }
}

@Composable
private fun QueueUndoBar(title: String, onUndo: () -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .padding(horizontal = 20.dp)
            .clip(RoundedCornerShape(20.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(20.dp))
            .padding(start = 16.dp, end = 4.dp)
    ) {
        Text(
            stringResource(AppR.string.queue_removed, title),
            style = MaterialTheme.typography.bodyMedium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f, fill = false)
        )
        TextButton(onClick = hapticClick(onUndo)) {
            Text(stringResource(AppR.string.queue_undo), color = MaterialTheme.colorScheme.tertiary)
        }
    }
}

@Composable
internal fun PlaybackControls(
    state: PlaybackUiState,
    positionMs: Long,
    playbackViewModel: PlaybackViewModel,
    onSkipNext: () -> Unit,
    onSkipPrevious: () -> Unit,
    modifier: Modifier = Modifier
) {
    PlaybackControlsRow(
        positionMs = positionMs,
        durationMs = state.durationMs,
        onSeek = { playbackViewModel.seekTo(it) },
        isShuffleEnabled = state.isShuffleEnabled,
        onToggleShuffle = { playbackViewModel.toggleShuffle() },
        onSkipPrevious = onSkipPrevious,
        isPlaying = state.isPlaying,
        playWhenReady = state.playWhenReady,
        onTogglePlayPause = { playbackViewModel.togglePlayPause() },
        onSkipNext = onSkipNext,
        repeatMode = state.repeatMode,
        onCycleRepeatMode = { playbackViewModel.cycleRepeatMode() },
        modifier = modifier,
        waveform = rememberWaveform(state.currentSong)
    )
}

// Fades and slides with the rest of the chrome; while shown it takes taps so they don't fall through to the list.
@Composable
private fun BoxScope.NowPlayingBottomControls(
    state: PlaybackUiState,
    positionMs: Long,
    chromeVisible: Boolean,
    activeView: NowPlayingView,
    playbackViewModel: PlaybackViewModel,
    onActiveViewChange: (NowPlayingView) -> Unit,
    onSkipNext: () -> Unit,
    onSkipPrevious: () -> Unit
) {
    val density = LocalDensity.current
    val controlsAlpha by animateFloatAsState(
        targetValue = if (chromeVisible) 1f else 0f,
        animationSpec = tween(220, easing = SmoothEasing),
        label = "controlsAlpha"
    )
    val controlsSlideY by animateFloatAsState(
        targetValue = if (chromeVisible) 0f else with(density) { 16.dp.toPx() },
        animationSpec = tween(220, easing = SmoothEasing),
        label = "controlsSlide"
    )
    if (!chromeVisible && controlsAlpha <= 0.001f) return
    Box(
        modifier = Modifier
            .align(Alignment.BottomCenter)
            .fillMaxWidth()
            .padding(horizontal = 20.dp)
            .graphicsLayer {
                alpha = controlsAlpha
                translationY = controlsSlideY
            }
            .then(
                if (chromeVisible) {
                    Modifier.clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = { }
                    )
                } else {
                    Modifier
                }
            )
    ) {
        Column(Modifier.fillMaxWidth()) {
            PlaybackControls(state, positionMs, playbackViewModel, onSkipNext, onSkipPrevious)
            Spacer(Modifier.height(64.dp))
            LyricsQueueToggleRow(activeView = activeView, onActiveViewChange = onActiveViewChange)
        }
    }
}

@Composable
internal fun NowPlayingLyricsView(
    song: Song,
    state: PlaybackUiState,
    positionMs: Long,
    syncedLyrics: List<LyricLine>?,
    fallbackLyrics: String?,
    lyricsProvider: String?,
    isLoadingLyrics: Boolean,
    isFavorite: Boolean,
    chromeVisible: Boolean,
    lyricsScrollState: ScrollState,
    lyricsListState: LazyListState,
    activeView: NowPlayingView,
    playbackViewModel: PlaybackViewModel,
    onActiveViewChange: (NowPlayingView) -> Unit,
    onToggleFavorite: () -> Unit,
    onShowMenu: () -> Unit,
    onShowGoToMenu: () -> Unit,
    onCollapseRequest: () -> Unit,
    onSkipNext: () -> Unit,
    onSkipPrevious: () -> Unit,
    onUserSeekOrInteraction: (Boolean) -> Unit,
    onScrollDelta: (Float) -> Unit
) {
    var syncOffsetMs by remember(song.id, syncedLyrics) { mutableLongStateOf(0L) }
    var showSyncTuner by remember(song.id) { mutableStateOf(false) }
    var selectionMode by remember(song.id) { mutableStateOf(false) }
    var selectedIndices by remember(song.id) { mutableStateOf(setOf<Int>()) }
    var showShareSheet by remember { mutableStateOf(false) }
    var showLrcLibSearchSheet by remember { mutableStateOf(false) }

    AppBackHandler(enabled = selectionMode, layer = BackLayer.PLAYER) {
        selectionMode = false
        selectedIndices = emptySet()
    }

    val isLandscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
    Row(modifier = Modifier.fillMaxSize()) {
        // Sideways there's room for the cover beside the lyrics, so the header drops its thumbnail.
        if (isLandscape) {
            AlbumArt(
                song = song,
                thumbnail = false,
                modifier = Modifier
                    .align(Alignment.CenterVertically)
                    .padding(start = 20.dp)
                    .fillMaxHeight(0.85f)
                    .aspectRatio(1f, matchHeightConstraintsFirst = true)
                    .clip(RoundedCornerShape(LocalAppPreferences.current.albumArtCornerRadiusDp.dp))
                    .clickable(onClickLabel = stringResource(AppR.string.now_playing_back_to_player)) {
                        onActiveViewChange(NowPlayingView.PLAYER)
                    }
                    .semantics { contentDescription = song.title }
            )
        }
        Column(modifier = Modifier.weight(1f).fillMaxHeight()) {
            TitleRow(
                song = song,
                isFavorite = isFavorite,
                showThumbnail = !isLandscape,
                audioFormat = state.audioFormat,
                onToggleFavorite = onToggleFavorite,
                onShowMenu = onShowMenu,
                onArtistClick = onShowGoToMenu,
                onThumbnailClick = { onActiveViewChange(NowPlayingView.PLAYER) },
                onCollapseRequest = onCollapseRequest,
                enableHeaderDrag = true,
                modifier = Modifier.padding(horizontal = 20.dp)
            )
            if (!syncedLyrics.isNullOrEmpty()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 2.dp),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (showSyncTuner) {
                        LyricsSyncTunerBar(
                            syncOffsetMs = syncOffsetMs,
                            onNudge = { delta -> syncOffsetMs = (syncOffsetMs + delta).coerceIn(-10_000L, 10_000L) },
                            onReset = { syncOffsetMs = 0L },
                            onClose = { showSyncTuner = false }
                        )
                    } else {
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.7f))
                                .clickable { showSyncTuner = true }
                                .padding(horizontal = 8.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                painter = painterResource(R.drawable.lucide_ic_timer),
                                contentDescription = stringResource(AppR.string.lyrics_sync_tune),
                                tint = if (syncOffsetMs != 0L) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(13.dp)
                            )
                            Spacer(Modifier.width(4.dp))
                            Text(
                                text = if (syncOffsetMs == 0L) {
                                    stringResource(AppR.string.lyrics_sync_label)
                                } else {
                                    stringResource(AppR.string.lyrics_sync_offset_short, syncOffsetMs)
                                },
                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = IbmPlexMonoFontFamily),
                                color = if (syncOffsetMs != 0L) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
            Spacer(Modifier.height(4.dp))
            Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                LyricsView(
                    // The player's raw tag text may be timed LRC, which is shown as synced lyrics once read.
                    lyrics = fallbackLyrics,
                    syncedLyrics = syncedLyrics,
                    positionMs = positionMs,
                    durationMs = state.durationMs,
                    syncOffsetMs = syncOffsetMs,
                    artist = song.artist,
                    lyricsProvider = lyricsProvider,
                    isLoading = isLoadingLyrics,
                    isPlaying = state.isPlaying,
                    scrollState = lyricsScrollState,
                    listState = lyricsListState,
                    controlsVisible = chromeVisible && !selectionMode,
                    selectionMode = selectionMode,
                    selectedIndices = selectedIndices,
                    onToggleLineSelection = { idx ->
                        selectedIndices = if (selectedIndices.contains(idx)) {
                            val remaining = selectedIndices - idx
                            if (remaining.isEmpty()) {
                                selectionMode = false
                                emptySet()
                            } else {
                                remaining
                            }
                        } else {
                            if (selectedIndices.size < 5) {
                                selectedIndices + idx
                            } else {
                                selectedIndices
                            }
                        }
                    },
                    onStartSelection = { idx ->
                        selectionMode = true
                        selectedIndices = setOf(idx)
                    },
                    onSeekToLine = {
                        playbackViewModel.seekTo(it)
                        onUserSeekOrInteraction(true)
                    },
                    onInteraction = {
                        if (selectionMode) {
                            selectionMode = false
                            selectedIndices = emptySet()
                        } else {
                            onUserSeekOrInteraction(false)
                        }
                    },
                    onScrollDelta = onScrollDelta,
                    onSearchLyrics = { showLrcLibSearchSheet = true },
                    onReturnToPlayer = { onActiveViewChange(NowPlayingView.PLAYER) },
                    modifier = Modifier.fillMaxSize()
                )

                if (selectionMode) {
                    FloatingLyricSelectionBar(
                        selectedCount = selectedIndices.size,
                        onCancel = {
                            selectionMode = false
                            selectedIndices = emptySet()
                        },
                        onShare = {
                            if (selectedIndices.isNotEmpty()) {
                                showShareSheet = true
                            }
                        },
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .navigationBarsPadding()
                            .padding(horizontal = 20.dp, vertical = 24.dp)
                    )
                } else {
                    NowPlayingBottomControls(
                        state = state,
                        positionMs = positionMs,
                        chromeVisible = chromeVisible,
                        activeView = activeView,
                        playbackViewModel = playbackViewModel,
                        onActiveViewChange = onActiveViewChange,
                        onSkipNext = onSkipNext,
                        onSkipPrevious = onSkipPrevious
                    )
                }
            }
        }
    }

    if (showShareSheet) {
        val lines = remember(selectedIndices, syncedLyrics, syncOffsetMs, fallbackLyrics) {
            if (!syncedLyrics.isNullOrEmpty()) {
                val effective = adjustLyricsSync(syncedLyrics, syncOffsetMs)
                selectedIndices.sorted().mapNotNull { idx -> effective.getOrNull(idx)?.text }
            } else {
                val plainLines = fallbackLyrics?.lines()?.filter { it.isNotBlank() } ?: emptyList()
                selectedIndices.sorted().mapNotNull { idx -> plainLines.getOrNull(idx) }
            }
        }
        LyricShareSheet(
            song = song,
            selectedLines = lines,
            onDismiss = {
                showShareSheet = false
                selectionMode = false
                selectedIndices = emptySet()
            }
        )
    }

    if (showLrcLibSearchSheet) {
        // Stays on the song it was opened for, so its lyrics aren't saved to the next one when the song changes.
        val searchedSong = remember { song }
        LrcLibSearchSheet(
            song = searchedSong,
            playbackViewModel = playbackViewModel,
            onDismiss = { showLrcLibSearchSheet = false }
        )
    }
}

@Composable
private fun LyricsSyncTunerBar(
    syncOffsetMs: Long,
    onNudge: (Long) -> Unit,
    onReset: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier
) {
    val haptic = LocalHapticFeedback.current
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(20.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.95f))
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f), RoundedCornerShape(20.dp))
            .padding(horizontal = 8.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(10.dp))
                .background(MaterialTheme.colorScheme.surfaceContainerLow)
                .clickable {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onNudge(-100L)
                }
                .padding(horizontal = 8.dp, vertical = 5.dp)
        ) {
            Text(
                stringResource(AppR.string.lyrics_sync_nudge_back),
                style = MaterialTheme.typography.labelSmall.copy(fontFamily = IbmPlexMonoFontFamily)
            )
        }

        val isAdjusted = syncOffsetMs != 0L
        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(8.dp))
                .background(if (isAdjusted) MaterialTheme.colorScheme.surfaceContainerHighest else MaterialTheme.colorScheme.surfaceContainerLow)
                .border(
                    if (isAdjusted) 1.dp else 0.5.dp,
                    if (isAdjusted) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f),
                    RoundedCornerShape(8.dp)
                )
                .clickable {
                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    onReset()
                }
                .padding(horizontal = 8.dp, vertical = 5.dp)
        ) {
            val text = if (syncOffsetMs == 0L) {
                stringResource(AppR.string.lyrics_sync_zero)
            } else {
                stringResource(AppR.string.lyrics_sync_value, syncOffsetMs)
            }
            Text(
                text,
                style = MaterialTheme.typography.labelSmall.copy(fontFamily = IbmPlexMonoFontFamily),
                color = if (isAdjusted) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onSurface
            )
        }

        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(10.dp))
                .background(MaterialTheme.colorScheme.surfaceContainerLow)
                .clickable {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onNudge(100L)
                }
                .padding(horizontal = 8.dp, vertical = 5.dp)
        ) {
            Text(
                stringResource(AppR.string.lyrics_sync_nudge_forward),
                style = MaterialTheme.typography.labelSmall.copy(fontFamily = IbmPlexMonoFontFamily)
            )
        }

        Box(
            modifier = Modifier
                .size(26.dp)
                .clip(CircleShape)
                .clickable(onClick = onClose),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                painter = painterResource(R.drawable.lucide_ic_x),
                contentDescription = stringResource(AppR.string.lyrics_sync_close),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(13.dp)
            )
        }
    }
}
