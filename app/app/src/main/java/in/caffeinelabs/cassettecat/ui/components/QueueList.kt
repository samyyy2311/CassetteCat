package `in`.caffeinelabs.cassettecat.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import kotlin.math.abs
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.composables.icons.lucide.R
import `in`.caffeinelabs.cassettecat.R as AppR
import `in`.caffeinelabs.cassettecat.data.library.MusicSource
import `in`.caffeinelabs.cassettecat.data.library.Song
import `in`.caffeinelabs.cassettecat.ui.util.hapticClick
import `in`.caffeinelabs.cassettecat.ui.util.tapScale
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

private val SmoothEasing = CubicBezierEasing(0.42f, 0f, 0.58f, 1f)
private val EmphasizedAccelerate = CubicBezierEasing(0.3f, 0.0f, 0.8f, 0.15f)

private val QUEUE_ROW_HEIGHT = 68.dp

@Composable
fun QueueList(
    upNext: List<Song>,
    history: List<Song>,
    onSongClick: (Song) -> Unit,
    onReorderUpNext: (fromIndex: Int, toIndex: Int) -> Unit,
    onRemoveUpNext: (Song) -> Unit,
    onClearHistory: () -> Unit,
    onSaveQueue: (() -> Unit)?,
    modifier: Modifier = Modifier,
    instantMixSeed: Song? = null,
    onScrollDelta: (Float) -> Unit = {},
    onNearEnd: () -> Unit = {},
    bottomPaddingDp: Dp = 240.dp,
    controlsVisible: Boolean = true,
    onInteraction: () -> Unit = {},
    state: LazyListState = rememberLazyListState()
) {
    // Keyed by song and copy, so a swipe stays with its song when rows move.
    val rows = remember(upNext) {
        val copies = HashMap<String, Int>()
        upNext.map { song -> "${song.id}:${copies.merge(song.id, 1, Int::plus)}" to song }
    }
    var order by remember(rows) { mutableStateOf(rows) }
    var draggingIndex by remember(rows) { mutableIntStateOf(-1) }
    var dragStartIndex by remember(rows) { mutableIntStateOf(-1) }
    var dragOffsetPx by remember(rows) { mutableFloatStateOf(0f) }
    var isReordering by remember(rows) { mutableStateOf(false) }
    val rowHeightPx = with(LocalDensity.current) { QUEUE_ROW_HEIGHT.toPx() }
    val scrollThresholdPx = with(LocalDensity.current) { 1.5.dp.toPx() }
    val haptics = LocalHapticFeedback.current
    val currentOnScrollDelta by rememberUpdatedState(onScrollDelta)
    val scrollConnection = remember {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                // Ignores jitter, which would make the bar flicker.
                if (source == NestedScrollSource.UserInput && abs(available.y) > scrollThresholdPx) {
                    currentOnScrollDelta(available.y)
                }
                return Offset.Zero
            }
        }
    }

    LaunchedEffect(state, upNext) {
        snapshotFlow { state.layoutInfo.run { visibleItemsInfo.isNotEmpty() && visibleItemsInfo.last().index > totalItemsCount - 15 } }
            .collect { nearEnd -> if (nearEnd) onNearEnd() }
    }

    val fadeStart by animateFloatAsState(
        targetValue = if (controlsVisible) 0.48f else 0.85f,
        animationSpec = tween(220, easing = SmoothEasing),
        label = "queueFadeStart"
    )
    val fadeEnd by animateFloatAsState(
        targetValue = if (controlsVisible) 0.65f else 0.98f,
        animationSpec = tween(220, easing = SmoothEasing),
        label = "queueFadeEnd"
    )

    LazyColumn(
        modifier = modifier
            .fillMaxWidth()
            .nestedScroll(scrollConnection)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onInteraction
            )
            .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
            .drawWithContent {
                drawContent()
                // Ends above the section's title, which is often the first row.
                val topFade = 24.dp.toPx() / size.height
                drawRect(
                    brush = Brush.verticalGradient(
                        0.0f to Color.Transparent,
                        topFade / 2f to Color.Black.copy(alpha = 0.35f),
                        topFade to Color.Black,
                        fadeStart to Color.Black,
                        ((fadeStart + fadeEnd) / 2f) to Color.Black.copy(alpha = 0.35f),
                        fadeEnd to Color.Transparent,
                        1.0f to Color.Transparent
                    ),
                    blendMode = BlendMode.DstIn
                )
            },
        state = state,
        contentPadding = androidx.compose.foundation.layout.PaddingValues(
            top = 8.dp,
            bottom = bottomPaddingDp
        ),
        userScrollEnabled = !isReordering
    ) {
        if (history.isNotEmpty()) {
            item(key = "history-header") {
                SectionHeader(stringResource(AppR.string.queue_section_history)) {
                    Text(
                        stringResource(AppR.string.action_clear),
                        style = MaterialTheme.typography.bodyMedium.copy(
                            fontWeight = FontWeight.Medium,
                            fontSize = 14.sp
                        ),
                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.60f),
                        modifier = Modifier
                            .clickable(onClick = hapticClick(onClearHistory))
                            .padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
            }
            itemsIndexed(history.asReversed(), key = { index, song -> "history:${song.id}_$index" }) { _, song ->
                QueueRow(
                    song = song,
                    onClick = hapticClick { onSongClick(song) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(end = 20.dp)
                )
            }
        }
        item(key = "up-next-header") {
            SectionHeader(
                instantMixSeed?.let { stringResource(AppR.string.instant_mix_from, it.title) }
                    ?: stringResource(AppR.string.queue_section_playing_next)
            ) {
                onSaveQueue?.let { save ->
                    Text(
                        stringResource(AppR.string.action_save),
                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium, fontSize = 14.sp),
                        color = MaterialTheme.colorScheme.tertiary,
                        modifier = Modifier.clickable(onClick = hapticClick(save)).padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
            }
        }
        if (order.isNotEmpty()) {
            itemsIndexed(order, key = { _, entry -> "next:${entry.first}" }) { index, entry ->
                val song = entry.second
                val isDragging = index == draggingIndex
                var dismissed by remember { mutableStateOf(false) }
                val currentSong by rememberUpdatedState(song)
                val currentIndex by rememberUpdatedState(index)
                val currentRows by rememberUpdatedState(rows)
                @Suppress("DEPRECATION")
                val dismissState = rememberSwipeToDismissBoxState(
                    positionalThreshold = { distance -> distance * 0.40f },
                    confirmValueChange = { value ->
                        if (value == SwipeToDismissBoxValue.EndToStart && !dismissed) {
                            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                            dismissed = true
                        }
                        true
                    }
                )
                LaunchedEffect(dismissed) {
                    if (dismissed) {
                        delay(280)
                        // Already hidden, and the swipe is saved with the row, so an undo would bring it back swiped.
                        dismissState.snapTo(SwipeToDismissBoxValue.Settled)
                        val removed = currentSong
                        fun copies() = currentRows.count { it.second.id == removed.id }
                        val copiesBefore = copies()
                        onRemoveUpNext(removed)
                        // Another copy may take this row's place; still here a moment later means it wasn't removed.
                        withTimeoutOrNull(1_000) { snapshotFlow { copies() }.first { it < copiesBefore } }
                        dismissed = false
                    }
                }
                // Not on the dragged row, which follows the finger, and no fade out, as a swiped row has already gone.
                Box(
                    if (isDragging) Modifier.zIndex(1f)
                    else Modifier.animateItem(fadeOutSpec = null)
                ) {
                AnimatedVisibility(
                    visible = !dismissed,
                    exit = shrinkVertically(
                        shrinkTowards = Alignment.Top,
                        animationSpec = tween(280, easing = EmphasizedAccelerate)
                    ) + fadeOut(tween(180, easing = SmoothEasing))
                ) {
                SwipeToDismissBox(
                    state = dismissState,
                    enableDismissFromStartToEnd = false,
                    enableDismissFromEndToStart = true,
                    modifier = Modifier.fillMaxWidth(),
                    backgroundContent = {
                        val offsetPx: Float = runCatching { dismissState.requireOffset() }.getOrNull() ?: 0f
                        val isSwiping = offsetPx < -1f || dismissState.dismissDirection == SwipeToDismissBoxValue.EndToStart
                        if (isSwiping) {
                            val revealWidthDp = with(LocalDensity.current) { abs(offsetPx).toDp() }
                            Box(
                                modifier = Modifier
                                    .fillMaxSize(),
                                contentAlignment = Alignment.CenterEnd
                            ) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxHeight()
                                        .width(revealWidthDp)
                                        .padding(vertical = 4.dp, horizontal = 4.dp)
                                        .background(MaterialTheme.colorScheme.error, RoundedCornerShape(12.dp)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    val iconAlpha = (abs(offsetPx) / 100f).coerceIn(0f, 1f)
                                    val iconScale = (abs(offsetPx) / 120f).coerceIn(0.6f, 1.15f)
                                    Icon(
                                        painter = painterResource(R.drawable.lucide_ic_trash_2),
                                        contentDescription = stringResource(AppR.string.queue_remove_from_queue),
                                        tint = Color.White,
                                        modifier = Modifier
                                            .size(22.dp)
                                            .graphicsLayer {
                                                alpha = iconAlpha
                                                scaleX = iconScale
                                                scaleY = iconScale
                                            }
                                    )
                                }
                            }
                        }
                    }
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .graphicsLayer { translationY = if (isDragging) dragOffsetPx else 0f },
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        QueueRow(
                            song = song,
                            onClick = hapticClick { onSongClick(song) },
                            modifier = Modifier.weight(1f)
                        )
                        val handleAlpha by animateFloatAsState(
                            targetValue = if (isReordering) 1f else 0.35f,
                            animationSpec = tween(220, easing = SmoothEasing),
                            label = "dragHandleAlpha"
                        )
                        Icon(
                            painter = painterResource(R.drawable.lucide_ic_grip_vertical),
                            contentDescription = stringResource(AppR.string.queue_drag_to_reorder),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier
                                .graphicsLayer { alpha = handleAlpha }
                                .padding(end = 20.dp)
                                .size(20.dp)
                                .pointerInput(rows) {
                                    // detectDragGestures drops the first bit of the drag, so the row would land short.
                                    awaitEachGesture {
                                        val down = awaitFirstDown()
                                        down.consume()
                                        draggingIndex = currentIndex
                                        dragStartIndex = currentIndex
                                        dragOffsetPx = 0f
                                        isReordering = true
                                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                        val dropped = drag(down.id) { change ->
                                            dragOffsetPx += change.positionChange().y
                                            change.consume()
                                            // A little past half a row, so it doesn't flip back and forth on the edge.
                                            val steps = (dragOffsetPx / rowHeightPx + if (dragOffsetPx < 0) -0.4f else 0.4f).toInt()
                                            if (steps != 0 && draggingIndex != -1) {
                                                val newIndex = (draggingIndex + steps).coerceIn(0, order.lastIndex)
                                                if (newIndex != draggingIndex) {
                                                    order = order.toMutableList().apply {
                                                        add(newIndex, removeAt(draggingIndex))
                                                    }
                                                    dragOffsetPx -= (newIndex - draggingIndex) * rowHeightPx
                                                    draggingIndex = newIndex
                                                    haptics.performHapticFeedback(HapticFeedbackType.VirtualKey)
                                                }
                                            }
                                        }
                                        if (!dropped) order = rows
                                        else if (draggingIndex != dragStartIndex) onReorderUpNext(dragStartIndex, draggingIndex)
                                        draggingIndex = -1
                                        dragStartIndex = -1
                                        dragOffsetPx = 0f
                                        isReordering = false
                                    }
                                }
                        )
                    }
                }
                }
                }
            }
        }
        if (order.isEmpty() && history.isEmpty()) {
            item(key = "empty-queue") {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 48.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = stringResource(AppR.string.queue_empty),
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

@Composable
private fun SectionHeader(title: String, modifier: Modifier = Modifier, action: @Composable () -> Unit = {}) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(start = 20.dp, end = 20.dp, top = 20.dp, bottom = 8.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium.copy(
                fontWeight = FontWeight.Bold,
                fontSize = 18.sp,
                letterSpacing = (-0.2).sp
            ),
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f, fill = false)
        )
        action()
    }
}

@Composable
private fun QueueRow(song: Song, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .tapScale(onClick)
            .padding(start = 20.dp, end = 8.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(46.dp)
                .clip(RoundedCornerShape(8.dp))
        ) {
            AlbumArt(song = song, modifier = Modifier.fillMaxSize())
        }
        Spacer(Modifier.width(14.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = song.title,
                style = MaterialTheme.typography.bodyLarge.copy(
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 15.sp
                ),
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(2.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = song.artist,
                    style = MaterialTheme.typography.bodyMedium.copy(
                        fontSize = 13.sp
                    ),
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.60f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                if (song.source != MusicSource.Local && song.source != MusicSource.Desktop) {
                    Spacer(Modifier.width(6.dp))
                    SourceTag(song.source)
                }
            }
        }
    }
}
