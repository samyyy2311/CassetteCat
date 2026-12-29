package `in`.caffeinelabs.cassettecat.ui.screens.nowplaying

import android.os.SystemClock
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerDefaults
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.changedToUpIgnoreConsumed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import `in`.caffeinelabs.cassettecat.R as AppR
import `in`.caffeinelabs.cassettecat.data.library.Song
import `in`.caffeinelabs.cassettecat.data.settings.NowPlayingBackdropStyle
import `in`.caffeinelabs.cassettecat.ui.components.rememberSongSwipePager
import `in`.caffeinelabs.cassettecat.ui.components.AlbumArt
import `in`.caffeinelabs.cassettecat.ui.components.loadSongArtwork
import `in`.caffeinelabs.cassettecat.ui.components.prefetchAlbumArt
import `in`.caffeinelabs.cassettecat.ui.theme.artScrim
import `in`.caffeinelabs.cassettecat.ui.theme.ArtworkAtmospherePalette
import `in`.caffeinelabs.cassettecat.ui.theme.extractArtworkAtmospherePalette
import `in`.caffeinelabs.cassettecat.data.settings.EffectsLevel
import `in`.caffeinelabs.cassettecat.ui.util.LocalEffectsLevel
import `in`.caffeinelabs.cassettecat.ui.util.LocalAppPreferences
import `in`.caffeinelabs.cassettecat.ui.util.rememberSystemAnimationsOff
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.delay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt

private const val CAROUSEL_SNAP_MS = 380
private const val SWIPE_UP_TRIGGER_DISTANCE = 80f
private const val PULSE_MS = 16_000L

@Composable
internal fun AlbumArtCarousel(
    currentSong: Song,
    previousSong: Song?,
    nextSong: Song?,
    onSwipeNext: () -> Unit,
    onSwipePrevious: () -> Unit,
    collapsedArtRect: State<Rect?>?,
    expandFraction: Float,
    modifier: Modifier = Modifier,
    onSwipeUp: (() -> Unit)? = null,
    isPlaying: Boolean = true
) {
    val context = LocalContext.current
    LaunchedEffect(previousSong?.id, nextSong?.id) {
        launch { prefetchAlbumArt(context, previousSong) }
        launch { prefetchAlbumArt(context, nextSong) }
    }
    key(currentSong.id, previousSong?.id) {
        val (windowSongs, pagerState) =
            rememberSongSwipePager(currentSong, previousSong, nextSong, false, onSwipeNext, onSwipePrevious)

        HorizontalPager(
            state = pagerState,
            modifier = modifier,
            flingBehavior = PagerDefaults.flingBehavior(
                state = pagerState,
                snapAnimationSpec = tween(CAROUSEL_SNAP_MS, easing = SmoothEasing)
            )
        ) { page ->
            val isCurrentSong = windowSongs[page].id == currentSong.id
            AlbumArtCard(
                song = windowSongs[page],
                collapsedArtRect = if (isCurrentSong) collapsedArtRect else null,
                expandFraction = if (isCurrentSong) expandFraction else 1f,
                onSwipeUp = if (isCurrentSong) onSwipeUp else null,
                isPlaying = isPlaying,
                isCurrentSong = isCurrentSong,
                showsMovingCover = isCurrentSong,
                modifier = Modifier.fillMaxSize()
            )
        }
    }
}

@Composable
internal fun AlbumArtCard(
    song: Song,
    modifier: Modifier = Modifier,
    collapsedArtRect: State<Rect?>? = null,
    expandFraction: Float = 1f,
    onSwipeUp: (() -> Unit)? = null,
    isPlaying: Boolean = true,
    isCurrentSong: Boolean = true,
    showsMovingCover: Boolean = false
) {
    val preferences = LocalAppPreferences.current
    val cornerRadius = preferences.albumArtCornerRadiusDp.dp
    val cardElevation = 20.dp
    val haptics = LocalHapticFeedback.current

    var expandedArtRect by remember(song.id) { mutableStateOf<Rect?>(null) }
    val targetRect = expandedArtRect
    Box(
        modifier = modifier
            .onGloballyPositioned { coordinates ->
                val bounds = coordinates.boundsInWindow()
                if (expandedArtRect != bounds) expandedArtRect = bounds
            }
            .pointerInput(preferences.swipeUpLyricsEnabled) {
                if (preferences.swipeUpLyricsEnabled && onSwipeUp != null) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        var totalDragY = 0f
                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == down.id } ?: break
                            if (change.changedToUpIgnoreConsumed()) {
                                if (totalDragY < -SWIPE_UP_TRIGGER_DISTANCE) {
                                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                    onSwipeUp.invoke()
                                }
                                break
                            }
                            totalDragY += change.positionChange().y
                            if (totalDragY < -SWIPE_UP_TRIGGER_DISTANCE) change.consume()
                        }
                    }
                }
            }
            .graphicsLayer {
                val sourceRect = collapsedArtRect?.value
                val localTargetRect = targetRect
                val progress = SmoothEasing.transform(expandFraction.coerceIn(0f, 1f))
                val (startScale, startX, startY) = if (sourceRect != null && localTargetRect != null && localTargetRect.width > 0f) {
                    Triple(
                        (sourceRect.width / localTargetRect.width).coerceIn(0.05f, 1f),
                        sourceRect.left - localTargetRect.left,
                        sourceRect.top - localTargetRect.top
                    )
                } else {
                    Triple(1f, 0f, 0f)
                }
                val inverseProgress = 1f - progress
                scaleX = startScale + (1f - startScale) * progress
                scaleY = startScale + (1f - startScale) * progress
                translationX = startX * inverseProgress
                translationY = startY * inverseProgress
                transformOrigin = TransformOrigin(0f, 0f)
            }
    ) {
        Box(
            Modifier
                .fillMaxSize()
                .then(
                    if (cardElevation > 0.dp) {
                        Modifier.shadow(
                            elevation = cardElevation,
                            shape = RoundedCornerShape(cornerRadius),
                            ambientColor = Color.Black.copy(alpha = 0.45f),
                            spotColor = Color.Black.copy(alpha = 0.70f)
                        )
                    } else Modifier
                )
                .clip(RoundedCornerShape(cornerRadius))
        ) {
            AlbumArt(song = song, modifier = Modifier.fillMaxSize(), thumbnail = false) {
                TurningRecord(isPlaying = isPlaying, isCurrentSong = isCurrentSong)
            }
            if (showsMovingCover) MovingCover(song, isPlaying && LocalNowPlayingShown.current, Modifier.fillMaxSize())
        }
    }
}

private const val VINYL_ROTATION_MS = 6000

private const val TONEARM_PLAYING_DEGREES = 12.6f

@Composable
private fun TurningRecord(isPlaying: Boolean, isCurrentSong: Boolean) {
    val still = LocalEffectsLevel.current != EffectsLevel.FULL || rememberSystemAnimationsOff()
    val turning = isPlaying && isCurrentSong && LocalNowPlayingShown.current && !still
    val rotation = remember { Animatable(0f) }
    LaunchedEffect(turning) {
        if (turning) {
            rotation.animateTo(
                targetValue = rotation.value + 360f,
                animationSpec = infiniteRepeatable(tween(VINYL_ROTATION_MS, easing = LinearEasing))
            )
        }
    }
    val armAngle = animateFloatAsState(
        targetValue = if (isPlaying) TONEARM_PLAYING_DEGREES else 0f,
        animationSpec = if (still) snap() else tween(durationMillis = 500, easing = FastOutSlowInEasing),
        label = "tonearm"
    )
    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceContainerHigh)) {
        Image(painterResource(AppR.drawable.vinyl_record), contentDescription = null, modifier = Modifier.fillMaxSize())
        RecordPart(AppR.drawable.vinyl_label, Rect(0.31481f, 0.36481f, 0.61481f, 0.66481f), Offset(0.465f, 0.515f)) { rotation.value }
        RecordPart(AppR.drawable.vinyl_tonearm, Rect(0.85f, 0.03333f, 0.97685f, 0.81852f), Offset(0.905f, 0.165f)) { armAngle.value }
    }
}

/** [bounds] and [pivot] are fractions of the whole picture. */
@Composable
private fun RecordPart(picture: Int, bounds: Rect, pivot: Offset, degrees: () -> Float) {
    Image(
        painter = painterResource(picture),
        contentDescription = null,
        contentScale = ContentScale.FillBounds,
        modifier = Modifier
            .layout { measurable, constraints ->
                val width = constraints.maxWidth
                val height = constraints.maxHeight
                val part = measurable.measure(
                    Constraints.fixed((bounds.width * width).roundToInt(), (bounds.height * height).roundToInt())
                )
                layout(width, height) { part.place((bounds.left * width).roundToInt(), (bounds.top * height).roundToInt()) }
            }
            .graphicsLayer {
                transformOrigin = TransformOrigin((pivot.x - bounds.left) / bounds.width, (pivot.y - bounds.top) / bounds.height)
                rotationZ = degrees()
            }
    )
}

@Composable
internal fun NowPlayingBackdrop(song: Song) {
    val context = LocalContext.current
    val preferences = LocalAppPreferences.current
    val backdropStyle = preferences.nowPlayingBackdropStyle

    var palette by remember { mutableStateOf<ArtworkAtmospherePalette?>(null) }

    LaunchedEffect(song.id) {
        val bitmap = withContext(Dispatchers.IO) { loadSongArtwork(context, song, thumbnail = true) }
        if (bitmap != null) {
            val extracted = withContext(Dispatchers.Default) { extractArtworkAtmospherePalette(bitmap) }
            palette = extracted
        }
    }

    val scrim = MaterialTheme.colorScheme.artScrim
    val light = scrim != Color.Black
    fun tint(color: Color) = if (light) lerp(color, scrim, 0.45f) else color

    val topColorTarget = tint(palette?.topColor ?: Color(0xFF1E1E24))
    val centerColorTarget = tint(palette?.centerColor ?: Color(0xFF141418))
    val accentColorTarget = tint(palette?.accentColor ?: Color(0xFF282832))
    val darkBaseTarget = if (light) scrim else palette?.darkBase ?: Color(0xFF08080A)

    val animatedTopColor by animateColorAsState(
        targetValue = topColorTarget,
        animationSpec = tween(750, easing = FastOutSlowInEasing),
        label = "ambientTopColor"
    )
    val animatedCenterColor by animateColorAsState(
        targetValue = centerColorTarget,
        animationSpec = tween(750, easing = FastOutSlowInEasing),
        label = "ambientCenterColor"
    )
    val animatedAccentColor by animateColorAsState(
        targetValue = accentColorTarget,
        animationSpec = tween(750, easing = FastOutSlowInEasing),
        label = "ambientAccentColor"
    )
    val animatedDarkBase by animateColorAsState(
        targetValue = darkBaseTarget,
        animationSpec = tween(750, easing = FastOutSlowInEasing),
        label = "ambientDarkBase"
    )

    Box(
        modifier = Modifier
            .fillMaxSize()
            .clipToBounds()
            .background(animatedDarkBase)
    ) {
        val fullEffects = LocalEffectsLevel.current == EffectsLevel.FULL
        val style = when {
            !preferences.showNowPlayingBlur -> NowPlayingBackdropStyle.OLED_BLACK
            !fullEffects && backdropStyle == NowPlayingBackdropStyle.ATMOSPHERE_BLUR -> NowPlayingBackdropStyle.LIQUID_GRADIENT
            else -> backdropStyle
        }
        when (style) {
            NowPlayingBackdropStyle.OLED_BLACK -> {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(scrim)
                )
            }
            NowPlayingBackdropStyle.ATMOSPHERE_BLUR -> {
                Box(modifier = Modifier.fillMaxSize()) {
                    Crossfade(
                        targetState = song,
                        animationSpec = tween(600, easing = FastOutSlowInEasing),
                        label = "atmosphereBlurCrossfade"
                    ) { targetSong ->
                        AlbumArt(
                            song = targetSong,
                            modifier = Modifier
                                .fillMaxSize()
                                .blur(50.dp)
                                .graphicsLayer { scaleX = 1.25f; scaleY = 1.25f }
                        )
                    }
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(
                                Brush.verticalGradient(
                                    if (light) {
                                        listOf(scrim.copy(alpha = 0.7f), scrim.copy(alpha = 0.85f))
                                    } else {
                                        listOf(Color.Black.copy(alpha = 0.45f), Color.Black.copy(alpha = 0.85f))
                                    }
                                )
                            )
                    )
                }
            }
            NowPlayingBackdropStyle.AMBIENT_GLOW,
            NowPlayingBackdropStyle.LIQUID_GRADIENT -> {
                val pulse = remember { mutableFloatStateOf(1f) }
                if (LocalNowPlayingShown.current && fullEffects && !rememberSystemAnimationsOff()) {
                    val lifecycle = LocalLifecycleOwner.current.lifecycle
                    LaunchedEffect(lifecycle) {
                        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
                            // Too slow a change to need every frame, which kept the whole page redrawing.
                            while (true) {
                                val turn = SystemClock.uptimeMillis() % PULSE_MS / PULSE_MS.toFloat()
                                pulse.floatValue = 0.97f + 0.03f * cos(turn * 2f * PI.toFloat())
                                delay(500)
                            }
                        }
                    }
                }

                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                0.00f to animatedTopColor.copy(alpha = 0.50f),
                                0.36f to animatedCenterColor.copy(alpha = 0.32f),
                                0.72f to animatedDarkBase,
                                1.00f to animatedDarkBase
                            )
                        )
                )

                Canvas(
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer { alpha = pulse.floatValue }
                ) {
                    val w = size.width
                    val h = size.height

                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(
                                animatedTopColor.copy(alpha = 0.55f),
                                animatedTopColor.copy(alpha = 0.18f),
                                Color.Transparent
                            ),
                            center = Offset(w * 0.50f, h * 0.28f),
                            radius = w * 1.05f
                        ),
                        center = Offset(w * 0.50f, h * 0.28f),
                        radius = w * 1.05f
                    )

                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(
                                animatedCenterColor.copy(alpha = 0.40f),
                                Color.Transparent
                            ),
                            center = Offset(w * 0.82f, h * 0.50f),
                            radius = w * 0.90f
                        ),
                        center = Offset(w * 0.82f, h * 0.50f),
                        radius = w * 0.90f
                    )

                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(
                                animatedAccentColor.copy(alpha = 0.32f),
                                Color.Transparent
                            ),
                            center = Offset(w * 0.18f, h * 0.42f),
                            radius = w * 0.80f
                        ),
                        center = Offset(w * 0.18f, h * 0.42f),
                        radius = w * 0.80f
                    )
                }

                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                0.00f to scrim.copy(alpha = 0.36f),
                                0.15f to Color.Transparent
                            )
                        )
                )

                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                0.46f to Color.Transparent,
                                0.72f to scrim.copy(alpha = 0.35f),
                                1.00f to scrim.copy(alpha = 0.88f)
                            )
                        )
                )
            }
        }
    }
}
