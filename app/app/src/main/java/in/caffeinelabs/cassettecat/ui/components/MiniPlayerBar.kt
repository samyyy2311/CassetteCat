package `in`.caffeinelabs.cassettecat.ui.components

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerDefaults
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.R
import androidx.media3.common.Player
import `in`.caffeinelabs.cassettecat.R as AppR
import `in`.caffeinelabs.cassettecat.data.library.MusicSource
import `in`.caffeinelabs.cassettecat.data.library.Song
import `in`.caffeinelabs.cassettecat.data.settings.MiniPlayerAction
import `in`.caffeinelabs.cassettecat.ui.playback.PlaybackViewModel
import `in`.caffeinelabs.cassettecat.ui.util.LocalAppPreferences
import `in`.caffeinelabs.cassettecat.ui.util.hapticClick
import kotlinx.coroutines.launch

private const val MINI_PLAYER_SNAP_MS = 220
private val SmoothEasing = CubicBezierEasing(0.25f, 0.1f, 0.25f, 1f)

// The cover, its gap and enough of the title to read.
private val MIN_TRACK_WIDTH = 120.dp

@Composable
fun MiniPlayerRow(
    playbackViewModel: PlaybackViewModel,
    onExpand: () -> Unit,
    onOpenQueue: () -> Unit = {},
    modifier: Modifier = Modifier,
    onOpenDevices: (() -> Unit)? = null,
    onThumbnailBoundsChange: (Rect) -> Unit = {}
) {
    val state by playbackViewModel.playbackState.collectAsStateWithLifecycle()
    val song = state.currentSong ?: return
    val previousSong = state.previousInQueue
    val nextSong = state.upNext.firstOrNull()
    val isFavorite by playbackViewModel.isCurrentSongFavorite.collectAsStateWithLifecycle()
    val controlledDesktop by playbackViewModel.controlledDesktop.collectAsStateWithLifecycle()
    val deviceName = controlledDesktop?.let { it.name ?: stringResource(AppR.string.desktop_remote_your_computer) }

    val haptics = LocalHapticFeedback.current
    val preferences = LocalAppPreferences.current
    val isRadio = song.source == MusicSource.Radio
    val shownActions = preferences.miniPlayerButtons.filter { it.shown }.map { it.id }
    // A radio stream can't skip, queue or repeat, so it always gets one heart in place of the buttons.
    val actions = if (isRadio) listOf(MiniPlayerAction.FAVORITE) else shownActions

    BoxWithConstraints(modifier = modifier) {
        // Buttons that don't fit leave room for the song's title; each is also on Now Playing.
        val fixedWidth = 24.dp + 56.dp + (if (onOpenDevices != null) 48.dp else 0.dp) + MIN_TRACK_WIDTH
        val shown = actions.take(((maxWidth - fixedWidth) / 52.dp).toInt().coerceAtLeast(0))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(64.dp)
                .background(
                    MaterialTheme.colorScheme.surfaceContainerLow,
                    RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
                )
                .combinedClickable(
                    onClick = hapticClick(onExpand),
                    onDoubleClick = {
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        playbackViewModel.toggleFavoriteForCurrentSong()
                    }
                )
                .padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(modifier = Modifier.weight(1f)) {
                val canContinuePastQueueEnd = nextSong == null &&
                    (state.repeatMode == Player.REPEAT_MODE_ALL || preferences.autoplayEnabled)
                MiniPlayerArtRow(
                    currentSong = song,
                    previousSong = previousSong,
                    nextSong = nextSong,
                    showNextPlaceholder = canContinuePastQueueEnd,
                    swipeEnabled = preferences.miniPlayerSwipeToSkip,
                    onSwipeNext = { playbackViewModel.skipNext() },
                    onSwipePrevious = { playbackViewModel.skipPrevious() },
                    onThumbnailBoundsChange = onThumbnailBoundsChange,
                    deviceName = deviceName
                )
            }
            if (onOpenDevices != null) {
                Spacer(Modifier.width(8.dp))
                TransportButton(
                    iconRes = R.drawable.lucide_ic_monitor,
                    size = 40.dp,
                    tint = if (deviceName != null) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onSurfaceVariant,
                    onClick = onOpenDevices,
                    contentDescription = stringResource(AppR.string.desktop_remote_devices),
                    accented = deviceName != null
                )
            }
            Spacer(Modifier.width(12.dp))
            TransportButton(
                iconRes = if (state.playWhenReady) R.drawable.lucide_ic_pause else R.drawable.lucide_ic_play,
                size = 44.dp,
                tint = MaterialTheme.colorScheme.tertiary,
                contentDescription = stringResource(AppR.string.now_playing_play_pause),
                onClick = { playbackViewModel.togglePlayPause() },
                accented = state.playWhenReady
            )
            shown.forEach { action ->
                val selected = when (action) {
                    MiniPlayerAction.FAVORITE -> isFavorite
                    MiniPlayerAction.REPEAT -> state.repeatMode != Player.REPEAT_MODE_OFF
                    else -> false
                }
                Spacer(Modifier.width(12.dp))
                TransportButton(
                    iconRes = when (action) {
                        MiniPlayerAction.NEXT -> R.drawable.lucide_ic_skip_forward
                        MiniPlayerAction.PREVIOUS -> R.drawable.lucide_ic_skip_back
                        MiniPlayerAction.FAVORITE -> R.drawable.lucide_ic_heart
                        MiniPlayerAction.QUEUE -> R.drawable.lucide_ic_list_music
                        MiniPlayerAction.REPEAT ->
                            if (state.repeatMode == Player.REPEAT_MODE_ONE) R.drawable.lucide_ic_repeat_1 else R.drawable.lucide_ic_repeat
                    },
                    size = 40.dp,
                    tint = if (selected) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onSurfaceVariant,
                    onClick = when (action) {
                        MiniPlayerAction.NEXT -> playbackViewModel::skipNext
                        MiniPlayerAction.PREVIOUS -> playbackViewModel::skipPrevious
                        MiniPlayerAction.FAVORITE -> playbackViewModel::toggleFavoriteForCurrentSong
                        MiniPlayerAction.QUEUE -> onOpenQueue
                        MiniPlayerAction.REPEAT -> playbackViewModel::cycleRepeatMode
                    },
                    contentDescription = miniPlayerActionLabel(action),
                    accented = selected
                )
            }
        }

        if (preferences.showMiniPlayerProgress && state.durationMs > 0) {
            MiniPlayerProgressBar(
                positionFlow = playbackViewModel.positionMs,
                durationMs = state.durationMs,
                modifier = Modifier.align(Alignment.BottomStart)
            )
        }
    }
}

@Composable
internal fun miniPlayerActionLabel(action: MiniPlayerAction): String = stringResource(
    when (action) {
        MiniPlayerAction.NEXT -> AppR.string.customization_mini_next
        MiniPlayerAction.PREVIOUS -> AppR.string.customization_mini_previous
        MiniPlayerAction.FAVORITE -> AppR.string.customization_mini_favorite
        MiniPlayerAction.QUEUE -> AppR.string.customization_mini_queue
        MiniPlayerAction.REPEAT -> AppR.string.customization_mini_repeat
    }
)

@Composable
private fun MiniPlayerProgressBar(
    positionFlow: kotlinx.coroutines.flow.StateFlow<Long>,
    durationMs: Long,
    modifier: Modifier = Modifier
) {
    val positionMs by positionFlow.collectAsStateWithLifecycle()
    val fraction = (positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
    val barColor = MaterialTheme.colorScheme.tertiary
    Spacer(
        modifier = modifier
            .fillMaxWidth()
            .height(2.dp)
            .drawBehind {
                drawRect(
                    color = barColor,
                    size = Size(size.width * fraction, size.height)
                )
            }
    )
}

@Composable
private fun MiniPlayerArtRow(
    currentSong: Song,
    previousSong: Song?,
    nextSong: Song?,
    showNextPlaceholder: Boolean,
    swipeEnabled: Boolean,
    onSwipeNext: () -> Unit,
    onSwipePrevious: () -> Unit,
    onThumbnailBoundsChange: (Rect) -> Unit,
    deviceName: String?
) {
    val context = LocalContext.current

    LaunchedEffect(currentSong.id, previousSong?.id, nextSong?.id) {
        launch { prefetchAlbumArt(context, currentSong, thumbnail = true) }
        launch { prefetchAlbumArt(context, previousSong, thumbnail = true) }
        launch { prefetchAlbumArt(context, nextSong, thumbnail = true) }
    }

    key(currentSong.id, previousSong?.id) {
        val (windowSongs, pagerState) =
            rememberSongSwipePager(currentSong, previousSong, nextSong, showNextPlaceholder, onSwipeNext, onSwipePrevious)
        val currentIndex = if (previousSong != null) 1 else 0

        HorizontalPager(
            state = pagerState,
            modifier = Modifier.fillMaxSize(),
            userScrollEnabled = swipeEnabled,
            beyondViewportPageCount = 1,
            flingBehavior = PagerDefaults.flingBehavior(
                state = pagerState,
                snapAnimationSpec = tween(MINI_PLAYER_SNAP_MS, easing = SmoothEasing)
            )
        ) { page ->
            MiniPlayerSongRow(
                song = windowSongs[page],
                onThumbnailBoundsChange = if (page == currentIndex) onThumbnailBoundsChange else { _ -> },
                deviceName = deviceName.takeIf { page == currentIndex }
            )
        }
    }
}

@Composable
private fun MiniPlayerSongRow(
    song: Song,
    modifier: Modifier = Modifier,
    onThumbnailBoundsChange: (Rect) -> Unit = {},
    deviceName: String? = null
) {
    val isRadio = song.source == MusicSource.Radio
    Row(modifier = modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
        Box(
            modifier = Modifier
                .size(40.dp)
                .clip(RoundedCornerShape(6.dp))
                .onGloballyPositioned { onThumbnailBoundsChange(it.boundsInWindow()) }
        ) {
            AlbumArt(song = song, modifier = Modifier.fillMaxSize())
        }
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                song.title,
                style = MaterialTheme.typography.bodyLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (deviceName != null) {
                    Icon(
                        painter = painterResource(R.drawable.lucide_ic_monitor),
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.tertiary,
                        modifier = Modifier.size(12.dp)
                    )
                    Spacer(Modifier.width(5.dp))
                } else if (isRadio) {
                    Box(
                        modifier = Modifier
                            .size(6.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.tertiary)
                    )
                    Spacer(Modifier.width(5.dp))
                }
                Text(
                    text = deviceName ?: if (isRadio) stringResource(AppR.string.mini_player_live, song.artist.ifEmpty { stringResource(AppR.string.source_radio) }) else song.artist,
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (deviceName != null || isRadio) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

// Pages over just the previous, current and next song. A settled swipe skips, then the pager snaps back to the
// middle so the next recomposition starts from the new current song.
@Composable
internal fun rememberSongSwipePager(
    currentSong: Song,
    previousSong: Song?,
    nextSong: Song?,
    padMissingNext: Boolean,
    onSwipeNext: () -> Unit,
    onSwipePrevious: () -> Unit
): Pair<List<Song>, PagerState> {
    val haptics = LocalHapticFeedback.current
    val windowSongs = remember(currentSong.id, previousSong?.id, nextSong?.id, padMissingNext) {
        buildList {
            if (previousSong != null) add(previousSong)
            add(currentSong)
            if (nextSong != null) add(nextSong) else if (padMissingNext) add(currentSong)
        }
    }
    val currentIndex = if (previousSong != null) 1 else 0
    val pagerState = rememberPagerState(initialPage = currentIndex) { windowSongs.size }
    LaunchedEffect(pagerState) {
        snapshotFlow { pagerState.settledPage }.collect { settled ->
            if (settled != currentIndex) {
                haptics.performHapticFeedback(HapticFeedbackType.VirtualKey)
                if (settled > currentIndex) onSwipeNext() else onSwipePrevious()
                pagerState.animateScrollToPage(currentIndex)
            }
        }
    }
    return windowSongs to pagerState
}
