package `in`.caffeinelabs.cassettecat.ui.screens.stats

import android.content.Context
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.geometry.Offset
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.LinearEasing
import android.animation.ValueAnimator
import kotlinx.coroutines.Job
import android.provider.Settings
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.animation.core.Animatable
import android.graphics.BitmapFactory
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.LinearGradient
import android.graphics.Path
import android.graphics.Picture
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.Drawable
import android.text.TextPaint
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.content.edit
import androidx.core.graphics.ColorUtils
import androidx.core.graphics.createBitmap
import androidx.core.graphics.scale
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import com.composables.icons.lucide.R
import `in`.caffeinelabs.cassettecat.R as AppR
import `in`.caffeinelabs.cassettecat.data.library.Song
import `in`.caffeinelabs.cassettecat.data.playback.streamingDataSourceFactory
import `in`.caffeinelabs.cassettecat.data.streaming.blackoutActive
import `in`.caffeinelabs.cassettecat.data.settings.EffectsLevel
import `in`.caffeinelabs.cassettecat.ui.util.LocalEffectsLevel
import `in`.caffeinelabs.cassettecat.ui.components.PressDepthIconButton
import `in`.caffeinelabs.cassettecat.ui.components.loadArtistPicture
import `in`.caffeinelabs.cassettecat.ui.components.loadSongArtwork
import `in`.caffeinelabs.cassettecat.ui.playback.PlaybackViewModel
import `in`.caffeinelabs.cassettecat.ui.screens.nowplaying.ShareActionPill
import `in`.caffeinelabs.cassettecat.ui.screens.nowplaying.ShareImageActions
import `in`.caffeinelabs.cassettecat.ui.screens.nowplaying.shareImage
import `in`.caffeinelabs.cassettecat.ui.screens.nowplaying.shareVideo
import `in`.caffeinelabs.cassettecat.ui.theme.RecordRed
import `in`.caffeinelabs.cassettecat.ui.theme.extractArtworkAtmospherePalette
import `in`.caffeinelabs.cassettecat.ui.util.CanvasTypefaces
import `in`.caffeinelabs.cassettecat.ui.util.loadCanvasTypefaces
import java.text.NumberFormat
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import androidx.compose.animation.togetherWith
import androidx.compose.animation.scaleIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.fadeIn
import androidx.compose.animation.AnimatedContent
import kotlin.math.roundToInt
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.foundation.layout.width
import androidx.compose.animation.Crossfade
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.rememberInfiniteTransition
import `in`.caffeinelabs.cassettecat.ui.theme.SpaceGroteskFontFamily
import `in`.caffeinelabs.cassettecat.ui.theme.SilkscreenFontFamily
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.res.painterResource
import androidx.compose.material3.TextButton
import androidx.compose.material3.Icon
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.border
import androidx.compose.animation.animateColorAsState
import kotlin.math.abs
import androidx.compose.runtime.mutableStateMapOf
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.async
import androidx.compose.ui.graphics.Brush
import kotlinx.coroutines.withContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.clickable
import android.widget.Toast
import android.provider.DocumentsContract
import `in`.caffeinelabs.cassettecat.ui.util.LocalAppPreferences
import java.io.IOException

/** A song's artwork or an artist's photo, for a card's art or a row's picture. */
internal data class CardArt(val song: Song? = null, val artist: String? = null) {
    val key: String get() = artist?.let { "artist:$it" } ?: song?.id?.let { "song:$it" } ?: ""
}

/**
 * A story card to share. Every card has the cat and its period, [label], at the foot, and differs in its [body]. Its
 * colour is the [tone]'th of a set, so a set of cards runs through them, or else taken from its [art]. [song] plays while
 * the card is shown.
 */
internal data class RecordCard(
    val label: String,
    val art: List<CardArt>,
    val body: CardBody,
    val song: Song? = null,
    val tone: Int = -1
)

/** A number, large, with what it counts; or a [headline] in its place, such as a month's name. */
internal data class CardCounter(
    val value: Long,
    val unit: String,
    val caption: String?,
    val headline: String? = null,
    // Left out where the story draws it over the card.
    val hidden: Boolean = false
)

internal sealed interface CardBody {
    data class Total(
        val counter: CardCounter,
        val eyebrow: String? = null,
        val covers: List<CardArt> = emptyList(),
        val faces: List<CardArt> = emptyList()
    ) : CardBody {
        val banded: Boolean get() = covers.isNotEmpty() || faces.isNotEmpty()
    }

    /** Everything at once, to share on its own: the number, both top lists, and a few facts along a line. */
    data class Summary(val counter: CardCounter, val a: RowSection, val b: RowSection, val facts: List<Fact>) : CardBody

    /** A ranked list with pictures, under a number. */
    data class Rows(val counter: CardCounter, val section: RowSection) : CardBody

    /** A ranked list of names alone, with their counts. */
    data class Names(val section: RowSection) : CardBody

    /**
     * One thing, large: what it is, its name, a line or two about it, three figures side by side, and the [next] few
     * after it, small. Several [CardArt]s are laid out as [covers].
     */
    data class Spotlight(
        val eyebrow: String,
        val name: String,
        val details: List<String>,
        val stats: List<Fact>,
        val next: List<CardRow> = emptyList(),
        val covers: CoverLayout = CoverLayout.FAN
    ) : CardBody

    /** Highlights under [title], one under another: what each is, what it was, how much, and the song or artist behind it. */
    data class Facts(val title: String, val facts: List<Fact>) : CardBody

    /** A chart of [values], the largest marked with [peak], with the song on repeat in the busiest stretch. */
    data class Meters(
        val counter: CardCounter,
        val values: List<Long>,
        val labels: List<String>,
        val peak: String?,
        val repeatLabel: String?,
        val repeat: CardRow?
    ) : CardBody

    /** How far a milestone is along, as a segmented bar. */
    data class Progress(val counter: CardCounter, val fraction: Float, val label: String) : CardBody
}

/** How a spotlight's covers are laid out: fanned like a hand of cards, or tiled with the first large. */
internal enum class CoverLayout { FAN, MOSAIC }

internal data class Fact(val label: String, val value: String, val detail: String?, val art: CardArt? = null, val faces: List<CardArt> = emptyList())

internal data class RowSection(val title: String, val rows: List<CardRow>, val shown: Int, val round: Boolean = false, val ranked: Boolean = true)

internal data class CardRow(val title: String, val detail: String?, val value: String?, val art: CardArt? = null)

internal const val CARD_WIDTH = 1080
internal const val CARD_HEIGHT = 1920


/** A card's colours: a deep panel of its art's colour, a soft accent of it for what stands out, and quieter tones. */
private class CardColours(val panel: Int, val accent: Int, val text: Int, val muted: Int, val line: Int, val dim: Int)

// Hues for a set of cards, in an order that keeps neighbours apart: violet, ocean, rose, indigo, forest, ink, crimson,
// leaf, magenta.
private val TONES = listOf(262f, 192f, 338f, 252f, 146f, 220f, 352f, 110f, 322f)

private fun coloursFrom(bitmap: Bitmap?, tone: Int = -1): CardColours {
    val palette = if (tone < 0) bitmap?.let(::extractArtworkAtmospherePalette) else null
    val hsl = FloatArray(3)
    ColorUtils.colorToHSL(palette?.accentColor?.toArgb() ?: RecordRed.toArgb(), hsl)
    val hue = if (tone >= 0) TONES[tone % TONES.size] else hsl[0]
    val mono = palette?.isMonochrome == true
    val saturation = when {
        tone >= 0 -> 0.6f
        mono -> 0.04f
        else -> hsl[1].coerceIn(0.45f, 0.8f)
    }
    fun tone(s: Float, l: Float) = ColorUtils.HSLToColor(floatArrayOf(hue, s, l))
    return CardColours(
        panel = tone(saturation, if (mono) 0.16f else 0.28f),
        accent = tone(if (mono) 0.04f else 0.9f, 0.84f),
        text = tone(0.2f, 0.97f),
        muted = tone(saturation * 0.4f, 0.8f),
        line = tone(saturation, if (mono) 0.24f else 0.36f),
        dim = tone(saturation * 0.8f, if (mono) 0.34f else 0.46f)
    )
}

private const val MARGIN = 80f

private const val EYEBROW_HEIGHT = 92f

private const val BAND_GAP = 28f
private const val BAND_SPEED = 26f

internal class Bands(val top: Float, val size: Float, val rows: Int) {
    val height: Float get() = rows * size + (rows - 1) * BAND_GAP
}

private fun bandsFor(top: Float, wordsTop: Float): Bands {
    val room = wordsTop - 90f - top
    val rows = if (room >= 4 * 230f + 3 * BAND_GAP) 4 else 3
    return Bands(top, ((room - (rows - 1) * BAND_GAP) / rows).coerceIn(140f, 320f), rows)
}

private fun drawBands(
    canvas: Canvas,
    covers: List<CardArt>,
    faces: List<CardArt>,
    bands: Bands,
    pictures: Map<String, Bitmap?>,
    tape: Drawable?,
    colours: CardColours,
    seconds: Float
) {
    val size = bands.size
    val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 6f; color = colours.panel }
    val rows = (0 until bands.rows).map { row ->
        val art = if (row % 2 == 0) covers else faces
        val from = row / 2 * art.size / 2
        (if (from == 0) art else art.drop(from) + art.take(from)) to if (row % 2 == 0) -1f else 1f
    }
    rows.forEachIndexed { index, (art, way) ->
        if (art.isEmpty()) return@forEachIndexed
        val round = index % 2 == 1
        val step = if (round) size * 0.82f else size + 28f
        val period = step * art.size
        val y = bands.top + index * (size + BAND_GAP)
        // A whole run of the row repeats across the card and past both edges, so it wraps without a seam.
        val shift = (seconds * BAND_SPEED * way + index * step / 2f).mod(period)
        var x = shift - period
        var at = 0
        while (x < CARD_WIDTH) {
            if (x + size > 0f) {
                val piece = art[at % art.size]
                val corner = if (round) size / 2f else 22f
                val rect = RectF(x, y, x + size, y + size)
                drawCropped(canvas, tape, pictures[piece.key], rect, corner, colours)
                if (round) canvas.drawRoundRect(rect, corner, corner, ring)
            }
            x += step
            at++
        }
    }
}

// A story's buttons cover its top and bottom, as do the viewer's, so words keep clear of them; art can run behind.
private const val SAFE_TOP = 250f
private const val SAFE_BOTTOM = 280f

// The cat and the period, with the space kept above them.
private const val FOOTER_HEIGHT = 96f + 60f

// The least of a full-width picture that shows above a card's words.
private const val MIN_PHOTO = 560f

private class CardPaints(type: CanvasTypefaces, val colours: CardColours) {
    // Row boundaries, so the story can bring the words in a row at a time without cutting a line.
    val breaks = mutableListOf<Float>()
    fun mark(y: Float) { breaks += y }

    // In the story a chart grows in separately, so it's kept here rather than drawn with the words.
    var live = false
    var chart: ((Canvas, Float) -> Unit)? = null

    private val boldFace = type.spaceGroteskBold
    private val mediumFace = type.spaceGroteskMedium
    private val bodyFace = type.ibmPlexSans
    private val lightFace = type.spaceGroteskLight
    private val pixelFace = type.silkscreen
    fun label(size: Float, color: Int = colours.muted) = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { typeface = mediumFace; textSize = size; this.color = color }
    fun bold(size: Float, color: Int = colours.text) = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { typeface = boldFace; textSize = size; this.color = color }
    fun body(size: Float, color: Int = colours.muted) = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { typeface = bodyFace; textSize = size; this.color = color }
    fun light(size: Float, color: Int = colours.text) = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { typeface = lightFace; textSize = size; this.color = color }
    fun pixel(size: Float, color: Int = colours.accent) = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { typeface = pixelFace; textSize = size; this.color = color }
}

/**
 * Draws [card] with [pictures] by art key, at [height] for the screen
 * or a story's. Its words are measured first, so the whole card sits balanced in whatever height it's drawn at: a photo
 * across the top grows to meet them, and anything else is centred with them.
 */
// The largest size this card draws its art at, so loading it larger only costs memory. A full-card photo is
// cropped from a taller picture, so it's kept whole.
private fun RecordCard.largestArt(): Int {
    val framed = CARD_WIDTH - 2 * MARGIN
    val size = when (val body = body) {
        is CardBody.Spotlight -> when (body.covers.takeIf { art.size > 1 }) {
            CoverLayout.FAN -> CARD_WIDTH * 0.5f
            CoverLayout.MOSAIC -> framed * 2f / 3f
            null -> framed
        }
        is CardBody.Summary -> if (art.size > 1) CLUSTER.maxOf { it.size } * COLLAGE_MAX / COLLAGE_HEIGHT else null
        else -> null
    }
    return size?.let { kotlin.math.ceil(it).toInt() } ?: Int.MAX_VALUE
}

// Cards crop art square from its middle, so it's the shorter side that has to keep [size] pixels.
private fun Bitmap.fittedWithin(size: Int): Bitmap {
    val shortest = minOf(width, height)
    if (shortest <= size) return this
    return scale((width.toLong() * size / shortest).toInt().coerceAtLeast(1), (height.toLong() * size / shortest).toInt().coerceAtLeast(1))
}

private fun leadPicture(card: RecordCard, pictures: Map<String, Bitmap?>): Bitmap? =
    card.art.firstNotNullOfOrNull { pictures[it.key] }
        ?: (card.body as? CardBody.Meters)?.repeat?.art?.let { pictures[it.key] }
        ?: card.song?.let { pictures[CardArt(song = it).key] }

internal sealed interface LiveCard

internal class LiveLayers(
    val art: ((Canvas, Float) -> Unit)?,
    val chart: ((Canvas, Float) -> Unit)?,
    val words: Bitmap,
    val wordsTop: Float,
    val breaks: List<Float>
) : LiveCard

internal class OpeningLayout(
    val words: Bitmap,
    val wordsTop: Float,
    val bands: Bands,
    val numberBaseline: Float,
    val number: TextPaint,
    val text: String
) : LiveCard

private const val SETTLED_AT = 5f

// The page timer's tween runs at the system's animation speed, so the card's own clock does too.
private fun animatorScale(context: Context): Float =
    Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f).takeIf { it > 0f } ?: 1f

private fun easeOut(t: Float) = 1f - (1f - t.coerceIn(0f, 1f)).let { it * it * it }

// Draws a card's moving parts at any moment of its time, for both the story on screen and the video.
internal class LiveScene(private val card: RecordCard, private val pictures: Map<String, Bitmap?>, private val parts: LiveCard, private val tape: Drawable?) {
    private val colours = coloursFrom(leadPicture(card, pictures), card.tone)
    private val smooth = Paint(Paint.FILTER_BITMAP_FLAG)
    private val rows = (parts as? LiveLayers)?.let { layers ->
        (listOf(0f) + layers.breaks.filter { it > 0f && it < layers.words.height }.distinct().sorted() + layers.words.height.toFloat()).zipWithNext()
    }.orEmpty()

    val restsAt: Float = if (parts is OpeningLayout) SETTLED_AT else maxOf(0.35f + rows.size * 0.12f + 0.45f, 1.7f)
    val runsOn: Boolean get() = parts is OpeningLayout

    fun draw(canvas: Canvas, seconds: Float) {
        when (parts) {
            is OpeningLayout -> drawOpening(canvas, parts, seconds)
            is LiveLayers -> drawEntrance(canvas, parts, seconds)
        }
    }

    // The graphics chip keeps a texture per layer, so layers are bounded and skipped at full strength.
    private fun faded(canvas: Canvas, alpha: Float, bounds: RectF, draw: () -> Unit) {
        if (alpha <= 0f) return
        if (alpha >= 1f) return draw()
        canvas.saveLayerAlpha(bounds, (alpha * 255).toInt())
        draw()
        canvas.restore()
    }

    private fun drawOpening(canvas: Canvas, layout: OpeningLayout, seconds: Float) {
        val body = card.body as? CardBody.Total ?: return
        val bands = RectF(0f, layout.bands.top, CARD_WIDTH.toFloat(), layout.bands.top + layout.bands.height)
        faded(canvas, seconds / 0.6f, bands) { drawBands(canvas, body.covers, body.faces, layout.bands, pictures, tape, colours, seconds) }
        val settle = ((seconds - 2.4f) / 1.4f).coerceIn(0f, 1f).let { if (it < 0.5f) 4 * it * it * it else 1 - (-2 * it + 2).let { r -> r * r * r } / 2 }
        faded(canvas, (seconds - 3.2f) / 0.8f, RectF(0f, layout.wordsTop, CARD_WIDTH.toFloat(), layout.wordsTop + layout.words.height)) {
            canvas.save()
            canvas.translate(0f, layout.wordsTop)
            canvas.drawBitmap(layout.words, 0f, 0f, smooth)
            canvas.restore()
        }
        // As large as fits across the card, so a long number isn't cut off at the edges before it settles.
        val large = ((CARD_WIDTH - 2 * MARGIN) / layout.number.measureText(layout.text)).coerceIn(1f, 2.2f)
        val startX = MARGIN - minOf(seconds, 2.4f) * 14f
        val startBaseline = layout.bands.top + layout.bands.height / 2f + layout.number.textSize * large * 0.36f
        val grow = large + (1f - large) * settle
        canvas.save()
        canvas.translate(startX + (MARGIN - startX) * settle, startBaseline + (layout.numberBaseline - startBaseline) * settle)
        canvas.scale(grow, grow)
        canvas.drawText(layout.text, 0f, 0f, layout.number)
        canvas.restore()
    }

    private fun drawEntrance(canvas: Canvas, layers: LiveLayers, seconds: Float) {
        layers.art?.let { art ->
            val k = easeOut(seconds / 0.6f)
            faded(canvas, k, RectF(0f, 0f, CARD_WIDTH.toFloat(), layers.wordsTop)) {
                val grow = 0.94f + 0.06f * k
                canvas.scale(grow, grow, CARD_WIDTH / 2f, layers.wordsTop / 2f)
                art(canvas, (seconds / 1.1f).coerceIn(0f, 1f))
            }
        }
        layers.chart?.let { chart ->
            canvas.save()
            canvas.translate(0f, layers.wordsTop)
            chart(canvas, ((seconds - 0.6f) / 1.1f).coerceIn(0f, 1f))
            canvas.restore()
        }
        rows.forEachIndexed { index, (from, to) ->
            val k = easeOut((seconds - 0.35f - index * 0.12f) / 0.45f)
            if (k <= 0f) return@forEachIndexed
            // The line rises with its own strip, so the line above never shows through it on the way.
            canvas.save()
            canvas.translate(0f, layers.wordsTop + (1f - k) * 28f)
            val row = RectF(0f, from, CARD_WIDTH.toFloat(), to)
            canvas.clipRect(row)
            faded(canvas, k, row) { canvas.drawBitmap(layers.words, 0f, 0f, smooth) }
            canvas.restore()
        }
    }
}

@Composable
private fun LiveCardParts(scene: LiveScene, running: Boolean, held: Boolean, modifier: Modifier) {
    val context = LocalContext.current
    val lite = LocalEffectsLevel.current == EffectsLevel.LITE
    val moving = remember(lite) { !lite && ValueAnimator.areAnimatorsEnabled() }
    val speed = remember { animatorScale(context) }
    val latestHeld by rememberUpdatedState(held)
    val seconds by produceState(if (moving) 0f else scene.restsAt, running, moving) {
        if (!moving) value = scene.restsAt
        if (!running || !moving) return@produceState
        var last = withFrameNanos { it }
        while (scene.runsOn || value < scene.restsAt) withFrameNanos { now ->
            if (!latestHeld) value += (now - last) / 1_000_000_000f / speed
            last = now
        }
    }
    androidx.compose.foundation.Canvas(modifier) {
        val scale = size.width / CARD_WIDTH
        drawIntoCanvas { canvas ->
            val native = canvas.nativeCanvas
            native.save()
            native.scale(scale, scale)
            scene.draw(native, seconds)
            native.restore()
        }
    }
}

// The moving words are drawn once, here off the main thread, and slid as a picture. Text drawn again each frame as it
// moves and grows snaps each letter to the pixels on its own, so its lines wobble, and the frame waits on it.
private fun Picture.rendered(): Bitmap = createBitmap(width, height).also { Canvas(it).drawPicture(this) }

internal fun drawRecordCard(
    context: Context,
    card: RecordCard,
    pictures: Map<String, Bitmap?>,
    height: Int = CARD_HEIGHT,
    // For the story: moving parts are left off and handed here to be drawn live.
    live: ((LiveCard) -> Unit)? = null
): Bitmap {
    val bitmap = createBitmap(CARD_WIDTH, height)
    val canvas = Canvas(bitmap)
    val lead = leadPicture(card, pictures)
    val paints = CardPaints(loadCanvasTypefaces(context), coloursFrom(lead, card.tone))
    val banded = (card.body as? CardBody.Total)?.takeIf { it.banded }
    paints.live = live != null && banded == null
    val wordsCard = if (live != null && banded != null) card.copy(body = banded.copy(counter = banded.counter.copy(hidden = true))) else card
    val tape = ContextCompat.getDrawable(context, R.drawable.lucide_ic_cassette_tape)?.mutate()
    val logo = BitmapFactory.decodeResource(context.resources, AppR.drawable.cat_black_cassette)
    val wash = lead?.let { washOf(it, height) }
    drawBackdrop(canvas, wash, paints.colours, card.label.hashCode())

    val top = SAFE_TOP
    // The foot sits in the same place on every card; everything else is laid out above it.
    val footerBottom = height - SAFE_BOTTOM
    val bottom = footerBottom - FOOTER_HEIGHT
    val art = card.art
    val spotlight = card.body is CardBody.Spotlight
    val cluster = card.body is CardBody.Summary && art.size > 1
    var framed = spotlight || cluster
    val photo = art.isNotEmpty() && !framed
    // Framed art takes up to this much; the words get the rest.
    val frameMax = if (spotlight) CARD_WIDTH - 2 * MARGIN else COLLAGE_MAX
    val frameMin = 300f
    var words = Picture()
    fun record(room: Float): Float {
        words = Picture()
        paints.breaks.clear()
        paints.chart = null
        return drawWords(words.beginRecording(CARD_WIDTH, room.toInt()), wordsCard, room, paints, pictures, tape)
            .also { words.endRecording() }
    }
    var wordsHeight = record(if (photo) bottom - MIN_PHOTO else bottom - top)
    // Where the words leave too little room for framed art, a grid of covers gives way to them; one picture on its own
    // is the point of its card, so the words make room for it instead.
    if (framed && bottom - top - 60f - wordsHeight < frameMin) {
        if (spotlight) wordsHeight = record(bottom - top - 60f - frameMin) else framed = false
    }

    // In the story the picture animates on its own, so it's drawn separately from the ground.
    var artDraw: ((Canvas, Float) -> Unit)? = null
    val wordsTop = when {
        banded != null -> {
            val wordsTop = bottom - wordsHeight
            val bands = bandsFor(top, wordsTop)
            if (live == null) {
                drawBands(canvas, banded.covers, banded.faces, bands, pictures, tape, paints.colours, 0f)
            } else {
                val text = counterText(banded.counter)
                // It grows and moves on screen, so its letters are placed between pixels rather than snapped to them.
                val number = counterPaint(text, paints, CARD_WIDTH - 2 * MARGIN).apply { isSubpixelText = true; isLinearText = true }
                val baseline = wordsTop + (if (banded.eyebrow != null) EYEBROW_HEIGHT else 0f) + number.textSize * 0.82f
                live(OpeningLayout(words.rendered(), wordsTop, bands, baseline, number, text))
            }
            wordsTop
        }
        photo -> {
            val wordsTop = (bottom - wordsHeight).coerceAtLeast(MIN_PHOTO)
            val photoBottom = wordsTop - 30f
            // The ground rises at the sides, so the photo ends in a curve rather than a straight cut.
            val edge = Path().apply {
                moveTo(0f, photoBottom - 90f)
                quadTo(CARD_WIDTH / 2f, photoBottom + 90f, CARD_WIDTH.toFloat(), photoBottom - 90f)
                lineTo(CARD_WIDTH.toFloat(), photoBottom + 100f)
                lineTo(0f, photoBottom + 100f)
                close()
            }
            artDraw = { target, _ ->
                drawArt(target, card.art, pictures, RectF(0f, 0f, CARD_WIDTH.toFloat(), photoBottom), tape, paints.colours, corner = 0f)
                target.save()
                target.clipPath(edge)
                drawBackdrop(target, wash, paints.colours, card.label.hashCode())
                target.restore()
            }
            wordsTop
        }
        framed -> {
            val layout = (card.body as? CardBody.Spotlight)?.covers?.takeIf { art.size > 1 }
            // Each arrangement's height for its width.
            val shape = when {
                layout == CoverLayout.FAN -> FAN_HEIGHT
                layout == CoverLayout.MOSAIC -> 1f
                cluster -> COLLAGE_HEIGHT
                else -> 1f
            }
            val widest = if (layout == CoverLayout.FAN) CARD_WIDTH.toFloat() else CARD_WIDTH - 2 * MARGIN
            val size = (bottom - top - 60f - wordsHeight).coerceIn(frameMin, minOf(frameMax, widest * shape))
            // The words sit just above the foot, as on every card, and the art a little above the middle of the space over them.
            val start = top + (bottom - top - size - 60f - wordsHeight).coerceAtLeast(0f) / 2f * 0.6f
            val width = size / shape
            val left = (CARD_WIDTH - width) / 2f
            val area = RectF(left, start, left + width, start + size)
            val covers = art.map { pictures[it.key] }
            val clustered = cluster
            artDraw = { target, reveal ->
                if (layout == CoverLayout.FAN) {
                    drawFan(target, covers, area, tape, paints.colours, reveal)
                } else if (layout == CoverLayout.MOSAIC) {
                    drawMosaic(target, covers, area, tape, paints.colours, reveal)
                } else if (clustered) {
                    drawCollage(target, covers, area, tape, paints.colours, CLUSTER, reveal)
                } else {
                    val corner = if (card.art.first().artist != null) size / 2f else 32f
                    drawCropped(target, tape, pictures[card.art.first().key], area, corner, paints.colours)
                }
            }
            bottom - wordsHeight
        }
        else -> top + (bottom - top - wordsHeight).coerceAtLeast(0f) / 2f
    }
    if (live != null && banded == null) {
        live(LiveLayers(artDraw, paints.chart, words.rendered(), wordsTop, paints.breaks.toList()))
    } else {
        artDraw?.invoke(canvas, 1f)
    }
    if (live == null) {
        canvas.save()
        canvas.translate(0f, wordsTop)
        canvas.drawPicture(words)
        canvas.restore()
    }
    drawFooter(canvas, logo, card.label, MARGIN, CARD_WIDTH - MARGIN, footerBottom, paints)
    return bitmap
}

// The body, from the top of [canvas] down, in no more than [room]. Returns its height.
private fun drawWords(
    canvas: Canvas,
    card: RecordCard,
    room: Float,
    paints: CardPaints,
    pictures: Map<String, Bitmap?>,
    tape: Drawable?
): Float = drawBody(canvas, card.body, MARGIN, 0f, CARD_WIDTH - MARGIN, room, paints, pictures, tape)

/** [card] as it goes out: a little smaller, rounded and lifted by a soft shadow, over a blur of its own colours. */
internal fun framedForSharing(card: Bitmap): Bitmap {
    val framed = createBitmap(CARD_WIDTH, CARD_HEIGHT)
    val canvas = Canvas(framed)
    canvas.drawBitmap(washOf(card, CARD_HEIGHT), null, RectF(0f, 0f, CARD_WIDTH.toFloat(), CARD_HEIGHT.toFloat()), Paint(Paint.FILTER_BITMAP_FLAG))
    canvas.drawColor(0x59000000)
    val scale = 0.82f
    val rect = RectF(CARD_WIDTH * (1f - scale) / 2f, CARD_HEIGHT * (1f - scale) / 2f, CARD_WIDTH * (1f + scale) / 2f, CARD_HEIGHT * (1f + scale) / 2f)
    val corner = 44f
    canvas.drawRoundRect(rect, corner, corner, Paint(Paint.ANTI_ALIAS_FLAG).apply { setShadowLayer(48f, 0f, 16f, 0x80000000.toInt()) })
    val shader = BitmapShader(card, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply {
        setLocalMatrix(Matrix().apply {
            setScale(scale, scale)
            postTranslate(rect.left, rect.top)
        })
    }
    canvas.drawRoundRect(rect, corner, corner, Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply { this.shader = shader })
    return framed
}

/** The ground the cards stand on, from [art], at [height]: for a page shown with them. */
internal fun drawRecordBackdrop(art: Bitmap?, height: Int): Bitmap {
    val bitmap = createBitmap(CARD_WIDTH, height)
    drawBackdrop(Canvas(bitmap), art?.let { washOf(it, height) }, coloursFrom(art), seed = height)
    return bitmap
}

// The card's art as a soft wash of its colours: cropped to the card's shape, shrunk, blurred and stretched back.
private fun washOf(art: Bitmap, height: Int): Bitmap {
    val aspect = CARD_WIDTH.toFloat() / height
    val cropWidth = minOf(art.width, (art.height * aspect).toInt()).coerceAtLeast(1)
    val cropHeight = minOf(art.height, (cropWidth / aspect).toInt()).coerceAtLeast(1)
    val cropped = Bitmap.createBitmap(art, (art.width - cropWidth) / 2, (art.height - cropHeight) / 2, cropWidth, cropHeight)
    val width = 24
    val small = cropped.scale(width, (width / aspect).toInt().coerceAtLeast(1)).copy(Bitmap.Config.ARGB_8888, true)
    val pixels = IntArray(small.width * small.height)
    small.getPixels(pixels, 0, small.width, 0, 0, small.width, small.height)
    // A few box blurs either way come close to a gaussian; at this size they cost nothing.
    repeat(3) {
        boxBlur(pixels, small.width, small.height, horizontal = true)
        boxBlur(pixels, small.width, small.height, horizontal = false)
    }
    small.setPixels(pixels, 0, small.width, 0, 0, small.width, small.height)
    return small
}

private fun boxBlur(pixels: IntArray, width: Int, height: Int, horizontal: Boolean, radius: Int = 2) {
    val source = pixels.copyOf()
    val (lines, length) = if (horizontal) height to width else width to height
    for (line in 0 until lines) {
        for (position in 0 until length) {
            var red = 0
            var green = 0
            var blue = 0
            var count = 0
            for (step in -radius..radius) {
                val at = (position + step).coerceIn(0, length - 1)
                val pixel = source[if (horizontal) line * width + at else at * width + line]
                red += (pixel shr 16) and 0xFF
                green += (pixel shr 8) and 0xFF
                blue += pixel and 0xFF
                count++
            }
            pixels[if (horizontal) line * width + position else position * width + line] =
                (0xFF shl 24) or ((red / count) shl 16) or ((green / count) shl 8) or (blue / count)
        }
    }
}

// The wash darkened under the card's own colour, then faint grooves like a record's, turning off one corner, and a fine
// grain, so the ground has depth without competing with what's on it. No art leaves the plain colour under the grooves.
private fun drawBackdrop(canvas: Canvas, wash: Bitmap?, colours: CardColours, seed: Int) {
    canvas.drawColor(colours.panel)
    wash?.let {
        canvas.drawBitmap(it, null, RectF(0f, 0f, canvas.width.toFloat(), canvas.height.toFloat()), Paint(Paint.FILTER_BITMAP_FLAG))
        canvas.drawColor(ColorUtils.setAlphaComponent(colours.panel, 0xB4))
    }
    val grooves = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2f
        color = 0x0DFFFFFF
    }
    val centreX = canvas.width * 0.92f
    val centreY = canvas.height * 0.84f
    var radius = 120f
    while (radius < canvas.height) {
        canvas.drawCircle(centreX, centreY, radius, grooves)
        radius += 18f
    }
    val random = java.util.Random(seed.toLong())
    val grain = FloatArray(16_000) { index -> random.nextFloat() * if (index % 2 == 0) canvas.width else canvas.height }
    canvas.drawPoints(grain, Paint().apply { color = 0x12FFFFFF; strokeWidth = 2f })
}

// The cat with its cassette, and the period across from it, the same at the foot of every card.
private fun drawFooter(canvas: Canvas, logo: Bitmap?, period: String, left: Float, right: Float, bottom: Float, paints: CardPaints) {
    val size = 96f
    logo?.let { canvas.drawBitmap(it, null, RectF(left - 6f, bottom - size, left - 6f + size, bottom), Paint(Paint.FILTER_BITMAP_FLAG)) }
    val text = paints.pixel(30f).apply { textAlign = Paint.Align.RIGHT }
    canvas.drawText(truncateText(text, period, right - left - size - 24f), right, bottom - 36f, text)
}

private fun drawBody(
    canvas: Canvas,
    body: CardBody,
    left: Float,
    top: Float,
    right: Float,
    bottom: Float,
    paints: CardPaints,
    pictures: Map<String, Bitmap?>,
    tape: Drawable?
): Float {
    val colours = paints.colours
    return when (body) {
        is CardBody.Total -> {
            body.eyebrow?.let {
                canvas.drawText(truncateText(paints.bold(46f), it, right - left), left, top + 46f, paints.bold(46f))
                paints.mark(top + EYEBROW_HEIGHT - 16f)
            }
            drawCounter(canvas, body.counter, left, top + if (body.eyebrow != null) EYEBROW_HEIGHT else 0f, paints) - 72f
        }
        is CardBody.Summary -> {
            // The minutes, large, with what they are beside them where they fit.
            val number = paints.light(150f)
            val minutes = NumberFormat.getIntegerInstance().format(body.counter.value)
            var y = top + 150f * 0.8f
            canvas.drawText(minutes, left, y, number)
            val unit = paints.bold(40f, colours.accent)
            val unitLeft = left + number.measureText(minutes) + 24f
            if (unitLeft + unit.measureText(body.counter.unit) <= right) {
                canvas.drawText(body.counter.unit, unitLeft, y, unit)
            } else {
                y += 52f
                canvas.drawText(body.counter.unit, left, y, unit)
            }
            y += 56f

            // Both top lists side by side, as many rows as each has.
            val column = (right - left - 48f) / 2f
            val listBottom = y + 56f + body.a.shown * 66f
            y = maxOf(
                drawNameList(canvas, body.a, left, y, left + column, listBottom, paints),
                drawNameList(canvas, body.b, left + column + 48f, y, right, listBottom, paints)
            ) + 32f

            // The facts along one line, between fine rules.
            if (body.facts.isNotEmpty()) {
                val rule = Paint().apply { color = ColorUtils.setAlphaComponent(colours.text, 0x22); strokeWidth = 2f }
                canvas.drawLine(left, y, right, y, rule)
                val cell = (right - left) / body.facts.size
                body.facts.forEachIndexed { index, fact ->
                    val x = left + index * cell
                    canvas.drawText(truncateText(paints.label(26f), fact.label, cell - 24f), x, y + 56f, paints.label(26f))
                    val value = paints.bold(44f, colours.accent)
                    while (value.measureText(fact.value) > cell - 24f && value.textSize > 28f) value.textSize -= 2f
                    canvas.drawText(truncateText(value, fact.value, cell - 24f), x, y + 110f, value)
                }
                y += 130f
            }
            y
        }
        is CardBody.Rows -> {
            val y = drawCounter(canvas, body.counter, left, top, paints)
            drawPictureList(canvas, body.section, left, y, right, bottom, paints, pictures, tape)
        }
        is CardBody.Names -> drawNameList(canvas, body.section, left, top + 20f, right, bottom, paints, values = true)
        is CardBody.Spotlight -> {
            canvas.drawText(body.eyebrow, left, top + 40f, paints.label(38f))
            paints.mark(top + 56f)
            // The name as large as fits the width, down to a size that still reads as a headline.
            val name = paints.bold(120f)
            while (name.measureText(body.name) > right - left && name.textSize > 72f) name.textSize -= 4f
            canvas.drawText(truncateText(name, body.name, right - left), left, top + 40f + name.textSize * 1.05f, name)
            var y = top + 40f + name.textSize * 1.05f + 64f
            paints.mark(y - 46f)
            body.details.forEachIndexed { index, line ->
                val rank = line.takeIf { it.startsWith("#") }?.substringBefore(' ')
                if (rank != null) {
                    // The rank in bold, then the rest as plain words.
                    val bold = paints.bold(38f, colours.accent)
                    canvas.drawText(rank, left, y, bold)
                    canvas.drawText(truncateText(paints.body(34f), line.removePrefix(rank), right - left - bold.measureText(rank)), left + bold.measureText(rank), y, paints.body(34f))
                } else {
                    val paint = if (index == 0) paints.bold(44f, colours.accent) else paints.body(34f)
                    canvas.drawText(truncateText(paint, line, right - left), left, y, paint)
                }
                y += if (index == 0) 54f else 48f
            }
            // The figures side by side, each over what it counts, between fine rules.
            paints.mark(y - 30f)
            if (body.stats.isNotEmpty()) {
                y += 10f
                val rule = Paint().apply { color = ColorUtils.setAlphaComponent(colours.text, 0x22); strokeWidth = 2f }
                canvas.drawLine(left, y, right, y, rule)
                val cell = (right - left) / body.stats.size
                body.stats.forEachIndexed { index, stat ->
                    val x = left + index * cell + if (index > 0) 24f else 0f
                    val value = paints.bold(46f, colours.accent)
                    while (value.measureText(stat.value) > cell - 40f && value.textSize > 30f) value.textSize -= 2f
                    canvas.drawText(stat.value, x, y + 66f, value)
                    canvas.drawText(truncateText(paints.body(26f), stat.label, cell - 40f), x, y + 102f, paints.body(26f))
                }
                y += 126f
                canvas.drawLine(left, y - 4f, right, y - 4f, rule)
                y += 40f
                paints.mark(y - 20f)
            }
            if (body.next.isNotEmpty()) {
                y += 20f
                val title = paints.bold(36f)
                val detail = paints.body(32f)
                body.next.forEachIndexed { index, row ->
                    paints.mark(y - 40f)
                    canvas.drawText("${index + 2}", left, y, paints.bold(36f, colours.accent))
                    val titleText = truncateText(title, row.title, (right - left - 56f) * 0.6f)
                    canvas.drawText(titleText, left + 56f, y, title)
                    row.detail?.let {
                        val from = left + 56f + title.measureText(titleText) + 20f
                        canvas.drawText(truncateText(detail, it, right - from), from, y, detail)
                    }
                    y += 54f
                }
            }
            y - 40f
        }
        is CardBody.Facts -> {
            canvas.drawText(body.title, left, top + 40f, paints.label(38f))
            var y = top + 80f
            // Rows grow with the room, to half again their size, their pictures and figures with them.
            val grow = ((bottom - y) / (body.facts.size.coerceAtLeast(1) * 172f)).coerceIn(1f, 1.5f)
            val rule = Paint().apply { color = ColorUtils.setAlphaComponent(colours.text, 0x22); strokeWidth = 2f }
            body.facts.forEachIndexed { index, fact ->
                paints.mark(y - 1f)
                if (index > 0) canvas.drawLine(left, y, right, y, rule)
                y += 28f * grow
                val thumb = 128f * grow
                val face = 92f * grow
                val textLeft = when {
                    fact.art != null -> {
                        drawCropped(canvas, tape, pictures[fact.art.key], RectF(left, y + 8f, left + thumb, y + 8f + thumb), if (fact.art.artist != null) thumb / 2f else 16f, colours)
                        left + thumb + 32f
                    }
                    fact.faces.isNotEmpty() -> {
                        drawStack(canvas, fact.faces, left, y + 8f + (thumb - face) / 2f, face, pictures, tape, colours)
                        left + stackWidth(fact.faces, face) + 32f
                    }
                    else -> left
                }
                canvas.drawText(fact.label, textLeft, y + 30f * grow, paints.label(30f * grow))
                val detail = paints.body(32f).apply { textAlign = Paint.Align.RIGHT }
                val detailWidth = fact.detail?.let { detail.measureText(it) + 32f } ?: 0f
                val value = paints.bold(76f * grow, colours.accent)
                while (value.measureText(fact.value) > right - textLeft - detailWidth && value.textSize > 44f) value.textSize -= 2f
                canvas.drawText(truncateText(value, fact.value, right - textLeft - detailWidth), textLeft, y + 114f * grow, value)
                fact.detail?.let { canvas.drawText(it, right, y + 114f * grow, detail) }
                y += 144f * grow
            }
            y
        }
        is CardBody.Meters -> {
            var y = drawCounter(canvas, body.counter, left, top, paints)
            val repeatRoom = if (body.repeat != null) 260f else 0f
            val meterHeight = (bottom - y - 80f - repeatRoom).coerceIn(240f, 760f)
            val chartTop = y
            val chart = { target: Canvas, reveal: Float ->
                if (body.values.size > 12) {
                    drawCurve(target, body.values, body.labels, body.peak, left, chartTop, right, meterHeight, paints, reveal)
                } else {
                    drawMeters(target, body.values, body.labels, body.peak, left, chartTop, right, meterHeight, paints, reveal)
                }
            }
            if (paints.live) paints.chart = chart else chart(canvas, 1f)
            y += meterHeight + 80f
            paints.mark(y - 20f)
            val repeat = body.repeat
            if (repeat != null && body.repeatLabel != null) {
                y += 30f
                val thumb = 150f
                drawCropped(canvas, tape, repeat.art?.let { pictures[it.key] }, RectF(left, y, left + thumb, y + thumb), 16f, colours)
                val textLeft = left + thumb + 36f
                canvas.drawText(body.repeatLabel, textLeft, y + 46f, paints.label(32f))
                val name = paints.bold(56f, colours.accent)
                canvas.drawText(truncateText(name, repeat.title, right - textLeft), textLeft, y + 112f, name)
                repeat.detail?.let { canvas.drawText(truncateText(paints.body(34f), it, right - textLeft), textLeft, y + 158f, paints.body(34f)) }
                y += 150f
            }
            y
        }
        is CardBody.Progress -> {
            val y = drawCounter(canvas, body.counter, left, top, paints)
            val segments = 20
            val gap = 10f
            val segmentWidth = (right - left - gap * (segments - 1)) / segments
            val lit = (body.fraction.coerceIn(0f, 1f) * segments).toInt()
            val paint = Paint(Paint.ANTI_ALIAS_FLAG)
            repeat(segments) { index ->
                paint.color = if (index < lit) colours.accent else colours.dim
                val x = left + index * (segmentWidth + gap)
                canvas.drawRoundRect(RectF(x, y, x + segmentWidth, y + 48f), 8f, 8f, paint)
            }
            canvas.drawText(body.label, left, y + 130f, paints.body(38f))
            y + 140f
        }
    }
}

// The number, very large, with what it counts under it. Returns where what follows starts.
private fun counterText(counter: CardCounter) = counter.headline ?: NumberFormat.getIntegerInstance().format(counter.value)

// A word as the headline can be wider than a number, so it shrinks to fit.
private fun counterPaint(text: String, paints: CardPaints, room: Float): TextPaint = paints.light(210f).apply {
    while (measureText(text) > room && textSize > 96f) textSize -= 6f
}

private fun drawCounter(canvas: Canvas, counter: CardCounter, left: Float, top: Float, paints: CardPaints): Float {
    val text = counterText(counter)
    val number = counterPaint(text, paints, canvas.width - left - MARGIN)
    var y = top + number.textSize * 0.82f
    if (!counter.hidden) canvas.drawText(text, left, y, number)
    // Clear of any letter reaching below the line, as in "pm" or "September".
    val below = Rect().also { number.getTextBounds(text, 0, text.length, it) }.bottom
    paints.mark(y + below + 14f)
    y += 64f + below
    canvas.drawText(counter.unit, left, y, paints.bold(44f, paints.colours.accent))
    counter.caption?.lines()?.forEach {
        y += 52f
        canvas.drawText(truncateText(paints.body(34f), it, canvas.width - left - MARGIN), left, y, paints.body(34f))
    }
    return y + 72f
}

private const val STACK_STEP = 0.62f
private const val STACK_GAP = 0.4f

private fun stackWidth(art: List<CardArt>, size: Float): Float =
    size + size * STACK_STEP * (art.size - 1) + size * STACK_GAP * art.zipWithNext().count { (a, b) -> (a.artist != null) != (b.artist != null) }

private fun drawStack(canvas: Canvas, art: List<CardArt>, left: Float, top: Float, size: Float, pictures: Map<String, Bitmap?>, tape: Drawable?, colours: CardColours) {
    val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 6f; color = colours.panel }
    var x = left
    art.forEachIndexed { index, piece ->
        if (index > 0) x += size * STACK_STEP + if ((art[index - 1].artist != null) != (piece.artist != null)) size * STACK_GAP else 0f
        val corner = if (piece.artist != null) size / 2f else 18f
        val rect = RectF(x, top, x + size, top + size)
        drawCropped(canvas, tape, pictures[piece.key], rect, corner, colours)
        canvas.drawRoundRect(rect, corner, corner, ring)
    }
}

// Ranked names, large, in a column under their title. Returns where the list ends.
private fun drawNameList(
    canvas: Canvas,
    section: RowSection,
    left: Float,
    top: Float,
    right: Float,
    bottom: Float,
    paints: CardPaints,
    values: Boolean = false
): Float {
    val colours = paints.colours
    canvas.drawText(section.title, left, top + 30f, paints.label(30f))
    var y = top + 56f
    // Only as many rows as fit above the foot, so a long list never runs into it.
    val fit = ((bottom - y) / 64f).toInt().coerceAtLeast(1)
    val rows = section.rows.take(minOf(section.shown, fit))
    // A list on its own grows with the room, its names with it; two side by side stay as they are.
    val rowHeight = ((bottom - y) / rows.size.coerceAtLeast(1)).coerceIn(64f, if (values) 132f else 88f)
    val scale = (rowHeight / 88f).coerceAtLeast(1f)
    // Ranks are right-aligned in their own column, so a two-digit rank never runs into its name.
    val rank = paints.bold(40f * scale, colours.accent).apply { textAlign = Paint.Align.RIGHT }
    val name = paints.bold(46f * scale)
    val value = paints.label(30f).apply { textAlign = Paint.Align.RIGHT }
    rows.forEachIndexed { index, row ->
        paints.mark(y)
        val baseline = y + rowHeight * 0.68f
        canvas.drawText("${index + 1}", left + 46f * scale, baseline, rank)
        val valueWidth = if (values) row.value?.let { value.measureText(it) + 20f } ?: 0f else 0f
        canvas.drawText(truncateText(name, row.title, right - left - 70f * scale - valueWidth), left + 70f * scale, baseline, name)
        if (values) row.value?.let { canvas.drawText(it, right, baseline, value) }
        y += rowHeight
    }
    return y
}

// Ranked rows with each one's picture and its count.
private fun drawPictureList(
    canvas: Canvas,
    section: RowSection,
    left: Float,
    top: Float,
    right: Float,
    bottom: Float,
    paints: CardPaints,
    pictures: Map<String, Bitmap?>,
    tape: Drawable?
): Float {
    val colours = paints.colours
    canvas.drawText(section.title, left, top + 30f, paints.label(30f))
    val listTop = top + 60f
    // A long ranking, such as a year's twelve months, keeps every row, its rows and type tighter to fit.
    val tightest = if (section.shown > 10) 60f else 80f
    val fit = ((bottom - listTop) / tightest).toInt().coerceAtLeast(1)
    val rows = section.rows.take(minOf(section.shown, fit))
    val rowHeight = ((bottom - listTop) / rows.size.coerceAtLeast(1)).coerceIn(tightest, 124f)
    val thumb = rowHeight * 0.74f
    val scale = (rowHeight / 92f).coerceAtMost(1f)
    val rank = paints.bold(40f * scale, colours.accent).apply { textAlign = Paint.Align.RIGHT }
    val name = paints.bold(46f * scale)
    val detail = paints.body(32f * scale)
    val value = paints.label(32f).apply { textAlign = Paint.Align.RIGHT }
    rows.forEachIndexed { index, row ->
        val y = listTop + index * rowHeight
        paints.mark(y)
        val middle = y + rowHeight / 2f
        rank.color = if (index < 3) colours.accent else colours.muted
        if (section.ranked) canvas.drawText("${index + 1}", left + 46f, middle + 13f, rank)
        val pictureLeft = left + 64f
        drawCropped(
            canvas, tape, row.art?.let { pictures[it.key] },
            RectF(pictureLeft, middle - thumb / 2f, pictureLeft + thumb, middle + thumb / 2f),
            if (section.round) thumb / 2f else 12f, colours
        )
        val textLeft = pictureLeft + thumb + 30f
        val valueWidth = row.value?.let { value.measureText(it) + 24f } ?: 0f
        val textWidth = right - textLeft - valueWidth
        if (row.detail != null) {
            canvas.drawText(truncateText(name, row.title, textWidth), textLeft, middle - 2f * scale, name)
            canvas.drawText(truncateText(detail, row.detail, textWidth), textLeft, middle + 40f * scale, detail)
        } else {
            canvas.drawText(truncateText(name, row.title, textWidth), textLeft, middle + 16f, name)
        }
        row.value?.let { canvas.drawText(it, right, middle + 12f, value) }
    }
    return listTop + rows.size * rowHeight
}

// A bar a value with every label under it, the largest in the accent with [peak] over it.
private fun drawMeters(canvas: Canvas, values: List<Long>, labels: List<String>, peak: String?, left: Float, top: Float, right: Float, height: Float, paints: CardPaints, reveal: Float = 1f) {
    val colours = paints.colours
    val most = values.maxOrNull()?.coerceAtLeast(1L) ?: 1L
    val hot = values.indexOf(most).takeIf { values.any { it > 0 } } ?: -1
    val gap = 12f
    val width = (right - left - gap * (values.size - 1)) / values.size
    val barsTop = top + 70f
    val barsHeight = height - 70f
    val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    values.forEachIndexed { column, value ->
        val x = left + column * (width + gap)
        val risen = easeOut((reveal - column * 0.5f / values.size) / 0.5f)
        val barHeight = (if (value > 0) (value.toFloat() / most * barsHeight).coerceAtLeast(width) else width / 2f) * risen
        paint.color = when {
            value == 0L -> colours.line
            column == hot -> colours.accent
            else -> colours.dim
        }
        canvas.drawRoundRect(RectF(x, barsTop + barsHeight - barHeight, x + width, barsTop + barsHeight), width / 3f, width / 3f, paint)
        labels.getOrNull(column)?.let {
            val label = paints.pixel(24f, if (column == hot) colours.accent else colours.muted).apply { textAlign = Paint.Align.CENTER }
            while (label.measureText(it) > width + gap && label.textSize > 14f) label.textSize -= 1f
            canvas.drawText(it, x + width / 2f, barsTop + barsHeight + 46f, label)
        }
        if (column == hot && peak != null && risen >= 1f) {
            val text = paints.bold(34f, colours.accent).apply { textAlign = Paint.Align.CENTER }
            val centre = (x + width / 2f).coerceIn(left + text.measureText(peak) / 2f, right - text.measureText(peak) / 2f)
            canvas.drawText(peak, centre, barsTop + barsHeight - barHeight - 22f, text)
        }
    }
}

// The values as a filled curve, for the hours of a day: a dot and [peak] on the highest, and a few hours marked under it.
private fun drawCurve(canvas: Canvas, values: List<Long>, labels: List<String>, peak: String?, left: Float, top: Float, right: Float, height: Float, paints: CardPaints, reveal: Float = 1f) {
    val colours = paints.colours
    val most = values.maxOrNull()?.coerceAtLeast(1L) ?: 1L
    val hot = values.indexOf(most).takeIf { values.any { it > 0 } } ?: -1
    val chartTop = top + 70f
    val base = top + height
    val step = (right - left) / (values.size - 1)
    val points = values.mapIndexed { index, value -> left + index * step to base - value.toFloat() / most * (base - chartTop) }
    val line = Path().apply {
        moveTo(points[0].first, points[0].second)
        // Through the middle of each pair, so the curve passes near every hour without overshooting.
        for (index in 1 until points.size) {
            val (px, py) = points[index - 1]
            val (x, y) = points[index]
            cubicTo((px + x) / 2f, py, (px + x) / 2f, y, x, y)
        }
    }
    val area = Path(line).apply {
        lineTo(right, base)
        lineTo(left, base)
        close()
    }
    val reached = left + (right - left) * easeOut(reveal)
    canvas.save()
    canvas.clipRect(0f, top, reached + 8f, base + 8f)
    canvas.drawPath(area, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = colours.dim })
    canvas.drawPath(line, Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 6f
        strokeJoin = Paint.Join.ROUND
        color = colours.accent
    })
    canvas.restore()
    canvas.drawLine(left, base, right, base, Paint().apply { color = colours.line; strokeWidth = 2f })
    if (hot >= 0 && points[hot].first <= reached) {
        val (x, y) = points[hot]
        canvas.drawCircle(x, y, 16f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = colours.panel })
        canvas.drawCircle(x, y, 11f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = colours.accent })
        peak?.let {
            val text = paints.bold(34f, colours.accent).apply { textAlign = Paint.Align.CENTER }
            canvas.drawText(it, x.coerceIn(left + text.measureText(it) / 2f, right - text.measureText(it) / 2f), y - 34f, text)
        }
    }
    listOf(0, 6, 12, 18).filter { it in labels.indices }.forEach { index ->
        val label = paints.pixel(24f, colours.muted).apply { textAlign = if (index == 0) Paint.Align.LEFT else Paint.Align.CENTER }
        canvas.drawText(labels[index], points[index].first, base + 46f, label)
    }
}

// Where each cover of a collage sits and how large, in widths of the collage, and how far it's turned.
private class CollageSpot(val x: Float, val y: Float, val size: Float, val turn: Float)

// The number one largest at the top left, the rest stepping down and across in smaller sizes; drawn last, so it's in
// front.
private val CLUSTER = listOf(
    CollageSpot(0.02f, 0.02f, 0.52f, -3f),
    CollageSpot(0.48f, 0.08f, 0.40f, 4f),
    CollageSpot(0.08f, 0.52f, 0.34f, 3f),
    CollageSpot(0.38f, 0.50f, 0.30f, -5f),
    CollageSpot(0.64f, 0.48f, 0.34f, 2f)
)

// Covers fanned out like a hand of cards from a point below them, the first upright in the middle and in front.
private fun drawFan(canvas: Canvas, covers: List<Bitmap?>, area: RectF, tape: Drawable?, colours: CardColours, reveal: Float = 1f) {
    val size = area.width() * 0.5f
    val pivotX = area.centerX()
    val pivotY = area.top + size * 2.4f
    val shadow = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = colours.panel
        setShadowLayer(28f, 0f, 10f, 0x66000000)
    }
    // The outer cards first, so those nearer the middle lie over them.
    val turns = listOf(0f, -10f, 10f, -19f, 19f)
    covers.zip(turns).sortedByDescending { abs(it.second) }.forEach { (cover, turn) ->
        val rect = RectF(pivotX - size / 2f, area.top + area.height() * 0.08f, pivotX + size / 2f, area.top + area.height() * 0.08f + size)
        canvas.save()
        canvas.rotate(turn * easeOut(reveal), pivotX, pivotY)
        canvas.drawRoundRect(rect, 16f, 16f, shadow)
        drawCropped(canvas, tape, cover, rect, 16f, colours)
        canvas.restore()
    }
}

// The fan's height for its width.
private const val FAN_HEIGHT = 0.72f

// A square of covers three by three: the first across two by two at the top left, the next two down its right, the
// rest along the foot, all evenly spaced.
private fun drawMosaic(canvas: Canvas, covers: List<Bitmap?>, area: RectF, tape: Drawable?, colours: CardColours, reveal: Float = 1f) {
    val gap = 14f
    val unit = (area.width() - 2 * gap) / 3f
    val cells = listOf(0 to 0, 2 to 0, 2 to 1, 0 to 2, 1 to 2, 2 to 2)
    covers.take(cells.size).forEachIndexed { index, cover ->
        val (column, row) = cells[index]
        val span = if (index == 0) 2 else 1
        val x = area.left + column * (unit + gap)
        val y = area.top + row * (unit + gap)
        val rect = RectF(x, y, x + unit * span + gap * (span - 1), y + unit * span + gap * (span - 1))
        popIn(canvas, rect, (reveal - index * 0.12f) / 0.4f) { drawCropped(canvas, tape, cover, rect, 18f, colours) }
    }
}

private const val COLLAGE_HEIGHT = 0.9f
private const val COLLAGE_MAX = 828f

// Covers laid over one another at a slight turn, each lifted by a soft shadow. The first spot's cover is drawn last, so
// it's in front.
private fun drawCollage(canvas: Canvas, covers: List<Bitmap?>, area: RectF, tape: Drawable?, colours: CardColours, spots: List<CollageSpot>, reveal: Float = 1f) {
    val shadow = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = colours.panel
        setShadowLayer(28f, 0f, 10f, 0x66000000)
    }
    val placed = covers.zip(spots)
    (placed.drop(1) + placed.take(1)).forEach { (cover, spot) ->
        val size = spot.size * area.width()
        val rect = RectF(area.left + spot.x * area.width(), area.top + spot.y * area.width(), 0f, 0f).apply {
            right = left + size
            bottom = top + size
        }
        popIn(canvas, rect, (reveal - placed.indexOfFirst { it.second === spot } * 0.12f) / 0.4f) {
            canvas.save()
            canvas.rotate(spot.turn, rect.centerX(), rect.centerY())
            canvas.drawRoundRect(rect, 16f, 16f, shadow)
            drawCropped(canvas, tape, cover, rect, 16f, colours)
            canvas.restore()
        }
    }
}

private fun popIn(canvas: Canvas, rect: RectF, progress: Float, draw: () -> Unit) {
    val k = easeOut(progress)
    if (k <= 0f) return
    if (k >= 1f) return draw()
    canvas.saveLayerAlpha(RectF(rect).apply { inset(-rect.width() * 0.2f, -rect.height() * 0.2f) }, (k * 255).toInt())
    val grow = 0.85f + 0.15f * k
    canvas.scale(grow, grow, rect.centerX(), rect.centerY())
    draw()
    canvas.restore()
}

// One piece of art filling [area], or four as a two-by-two grid.
private fun drawArt(canvas: Canvas, art: List<CardArt>, pictures: Map<String, Bitmap?>, area: RectF, tape: Drawable?, colours: CardColours, corner: Float) {
    if (art.size < 4) {
        drawCropped(canvas, tape, pictures[art.first().key], area, corner, colours)
        return
    }
    val gap = if (corner > 0f) 16f else 6f
    val width = (area.width() - gap) / 2f
    val height = (area.height() - gap) / 2f
    art.take(4).forEachIndexed { index, piece ->
        val x = area.left + (index % 2) * (width + gap)
        val y = area.top + (index / 2) * (height + gap)
        drawCropped(canvas, tape, pictures[piece.key], RectF(x, y, x + width, y + height), corner, colours)
    }
}

// A picture filling [rect], cropped to its middle; the cassette mark on a tile of the card's colour stands in for none.
private fun drawCropped(canvas: Canvas, tape: Drawable?, bitmap: Bitmap?, rect: RectF, corner: Float, colours: CardColours) {
    if (bitmap != null) {
        val shader = BitmapShader(bitmap, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
        val scale = maxOf(rect.width() / bitmap.width, rect.height() / bitmap.height)
        shader.setLocalMatrix(Matrix().apply {
            setScale(scale, scale)
            postTranslate(rect.left - (bitmap.width * scale - rect.width()) / 2f, rect.top - (bitmap.height * scale - rect.height()) / 2f)
        })
        canvas.drawRoundRect(rect, corner, corner, Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply { this.shader = shader })
    } else {
        canvas.drawRoundRect(rect, corner, corner, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = colours.line })
        tape?.let {
            it.setTint(colours.dim)
            val icon = minOf(rect.width(), rect.height()) * 0.4f
            it.setBounds(
                (rect.centerX() - icon / 2).toInt(), (rect.centerY() - icon / 2).toInt(),
                (rect.centerX() + icon / 2).toInt(), (rect.centerY() + icon / 2).toInt()
            )
            it.draw(canvas)
        }
    }
}

private fun Bitmap.isBlank(): Boolean = ColorUtils.calculateLuminance(scale(1, 1).getPixel(0, 0)) < 0.005

private fun truncateText(paint: Paint, text: String, maxWidth: Float): String {
    if (paint.measureText(text) <= maxWidth) return text
    var truncated = text
    while (truncated.isNotEmpty() && paint.measureText("$truncated…") > maxWidth) {
        truncated = truncated.dropLast(1)
    }
    return if (truncated.isEmpty()) text else "$truncated…"
}

/** What a card shows, in a line, for screen readers. */
private fun RecordCard.spoken(): String {
    fun number(counter: CardCounter) = "${counter.headline ?: NumberFormat.getIntegerInstance().format(counter.value)} ${counter.unit}"
    val shows = when (val body = body) {
        is CardBody.Total -> listOf(number(body.counter))
        is CardBody.Spotlight -> listOf("${body.eyebrow}: ${body.name}")
        is CardBody.Facts -> listOf(body.title) + body.facts.map { "${it.label} ${it.value}" }
        is CardBody.Meters -> listOf(number(body.counter))
        is CardBody.Names -> listOf(body.section.title) + body.section.rows.take(3).map { it.title }
        is CardBody.Rows -> listOf(body.section.title) + body.section.rows.take(3).map { it.title }
        is CardBody.Summary -> listOf(number(body.counter)) + (body.a.rows.take(1) + body.b.rows.take(1)).map { it.title }
        is CardBody.Progress -> listOf(number(body.counter))
    }
    return (listOf(label) + shows).joinToString(", ")
}

/** Every piece of art a card draws: its own, large, and its rows' and repeat song's, small. */
private fun RecordCard.artKeys(): Pair<List<CardArt>, List<CardArt>> {
    val small = when (val body = body) {
        is CardBody.Total -> (body.covers + body.faces).map { CardRow("", null, null, it) }
        is CardBody.Rows -> body.section.rows
        is CardBody.Facts -> body.facts.flatMap { fact -> listOfNotNull(fact.art) + fact.faces }.map { CardRow("", null, null, it) }
        is CardBody.Meters -> listOfNotNull(body.repeat)
        else -> emptyList()
    }.mapNotNull { it.art } + listOfNotNull(song?.let { CardArt(song = it) })
    return art to small
}

private const val CARD_MS = 7_000

private enum class SheetStage { INTRO, STORY, END }

/**
 * Cards to share, full screen. As a [show], it opens on a title page, plays the cards through as a story (a segment
 * each across the top, a tap on the right or a swipe for the next and on the left for the one before, moving on by
 * itself and holding while pressed) and ends on every card side by side, with where to send or save the one picked.
 * Otherwise it opens on that last page straight away. Each card's song plays.
 * [cardsFor] gives the cards ranked by minutes or by plays, where [rankable].
 */
@Composable
internal fun RecordCardSheet(
    title: String,
    cardsFor: (byMinutes: Boolean) -> List<RecordCard>,
    rankable: Boolean,
    initialByMinutes: Boolean,
    playback: PlaybackViewModel,
    onDismiss: () -> Unit,
    show: Boolean = false,
    showTitle: String = title,
    wall: List<CardArt> = emptyList(),
    // What else the cards are made from, so they're made again when it changes.
    cardsKey: Any? = null
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val tape = remember { ContextCompat.getDrawable(context, R.drawable.lucide_ic_cassette_tape)?.mutate() }
    var byMinutes by rememberSaveable { mutableStateOf(initialByMinutes) }
    var sharing by remember { mutableStateOf(false) }
    var videoProgress by remember { mutableStateOf<Float?>(null) }
    var videoJob by remember { mutableStateOf<Job?>(null) }
    var held by remember { mutableStateOf(false) }
    val previousLabel = stringResource(AppR.string.now_playing_previous)
    val nextLabel = stringResource(AppR.string.now_playing_next)
    val doneLabel = stringResource(AppR.string.action_done)
    val cards = remember(byMinutes, cardsKey) { cardsFor(byMinutes) }
    var stage by rememberSaveable { mutableStateOf(if (show && cards.size > 1) SheetStage.INTRO else SheetStage.END) }
    val pager = rememberPagerState { cards.size }
    val picker = rememberPagerState { cards.size }

    // Every picture is loaded, all at once, before any card is drawn, so no card shows a gap where its art goes. Large
    // art at full size, the rest as thumbnails.
    // Kept with the cards they were loaded for: until the new cards' pictures are in, none are, so a card is never drawn,
    // or saved, with the last ranking's art.
    val loadedPictures by produceState<Pair<List<RecordCard>, Map<String, Bitmap?>>?>(null, cards) {
        val (large, small) = cards.map { it.artKeys() }.let { all ->
            all.flatMap { it.first }.distinctBy { it.key } to (all.flatMap { it.second } + wall.takeIf { show }.orEmpty()).distinctBy { it.key }
        }
        // Same pixels on the card, less memory.
        val largeSizes = HashMap<String, Int>()
        cards.forEach { card -> card.art.forEach { largeSizes.merge(it.key, card.largestArt(), ::maxOf) } }
        // An artist photo that comes back all black is a missing one, and is left out like one.
        suspend fun load(art: CardArt, thumbnail: Boolean): Bitmap? =
            (art.artist?.let { artist -> loadArtistPicture(context, artist, thumbnail = thumbnail)?.takeUnless { it.isBlank() } }
                ?: art.song?.let { loadSongArtwork(context, it, thumbnail = thumbnail) })
                ?.let { if (thumbnail) it else it.fittedWithin(largeSizes[art.key] ?: Int.MAX_VALUE) }
        value = cards to coroutineScope {
            val largeKeys = large.map { it.key }.toSet()
            (large.map { art -> async { art.key to load(art, thumbnail = false) } } +
                small.filter { it.key !in largeKeys }.map { art -> async { art.key to load(art, thumbnail = true) } }).awaitAll().toMap()
        }
    }
    val pictures = loadedPictures?.takeIf { it.first == cards }?.second
    val playing = when (stage) {
        SheetStage.INTRO -> cards.firstOrNull()
        SheetStage.STORY -> cards.getOrNull(pager.currentPage)
        SheetStage.END -> cards.getOrNull(picker.currentPage)
    }
    val muted = cardSoundtrack(playing?.song.takeIf { pictures != null }, playback, paused = held)

    var saving by remember { mutableStateOf<Bitmap?>(null) }
    val saveLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("image/png")) { uri ->
        val bitmap = saving
        saving = null
        if (uri != null && bitmap != null) {
            scope.launch {
                val saved = withContext(Dispatchers.IO) {
                    try {
                        context.contentResolver.openOutputStream(uri)?.use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) } == true
                    } catch (e: IOException) {
                        false
                    } catch (e: SecurityException) {
                        false
                    }.also { written ->
                        if (!written) runCatching { DocumentsContract.deleteDocument(context.contentResolver, uri) }
                    }
                }
                if (!saved) Toast.makeText(context, AppR.string.share_card_save_failed, Toast.LENGTH_LONG).show()
            }
        }
    }

    // The story's cards as tall as the screen at its width, so they fill it; the last page's at a story's shape, half
    // size, as they're shown smaller. Each is drawn ahead, so moving between them never waits; a card drawn again keeps
    // its last drawing until the new one is ready.
    val window = LocalWindowInfo.current.containerSize
    val viewHeight = if (window.width > 0) maxOf(CARD_HEIGHT, CARD_WIDTH * window.height / window.width) else CARD_HEIGHT
    val drawn = remember(cards) { mutableStateMapOf<Int, Bitmap>() }
    val liveCards = remember(cards) { mutableStateMapOf<Int, LiveCard>() }
    val thumbs = remember(cards) { mutableStateMapOf<Int, Bitmap>() }
    LaunchedEffect(stage) { if (stage != SheetStage.END) videoJob?.cancel() }
    LaunchedEffect(cards, pictures, viewHeight, pager.currentPage, stage) {
        val loaded = pictures ?: return@LaunchedEffect
        if (!show) return@LaunchedEffect
        // The share page shows only the small cards; the full-screen ones are drawn again for Watch again.
        if (stage == SheetStage.END) {
            drawn.clear()
            liveCards.clear()
            return@LaunchedEffect
        }
        // Full-screen cards take several megabytes each, so only the one in view and its neighbours are kept.
        val near = (pager.currentPage - 1)..(pager.currentPage + 1)
        drawn.keys.filter { it !in near }.forEach {
            drawn.remove(it)
            liveCards.remove(it)
        }
        near.filter { it in cards.indices && it !in drawn }.sortedBy { abs(it - pager.currentPage) }.forEach { page ->
            var parts: LiveCard? = null
            drawn[page] = withContext(Dispatchers.Default) { drawRecordCard(context, cards[page], loaded, viewHeight, live = { parts = it }) }
            parts?.let { liveCards[page] = it }
        }
    }
    LaunchedEffect(cards, pictures) {
        val loaded = pictures ?: return@LaunchedEffect
        val from = picker.currentPage
        cards.indices.sortedBy { abs(it - from) }.forEach { page ->
            thumbs[page] = withContext(Dispatchers.Default) {
                drawRecordCard(context, cards[page], loaded).scale(CARD_WIDTH / 2, CARD_HEIGHT / 2)
            }
        }
    }

    // Each card fills its segment over a few seconds and then moves on, holding while pressed; the last moves on to the
    // page to share from. Keyed on the settled page: the current page changes halfway through a scroll, which would
    // cancel the scroll and leave two cards showing.
    val progress = remember { Animatable(0f) }
    var progressPage by remember { mutableIntStateOf(-1) }
    val zoom = if (LocalEffectsLevel.current == EffectsLevel.LITE) 0f else 0.04f
    val settledDrawn = drawn[pager.settledPage] != null
    fun finishShow() {
        stage = SheetStage.END
        scope.launch { picker.scrollToPage(cards.lastIndex) }
    }
    LaunchedEffect(stage, pager.settledPage, held, settledDrawn) {
        val page = pager.settledPage
        if (progressPage != page) {
            progress.snapTo(0f)
            progressPage = page
        }
        if (stage != SheetStage.STORY || held || !settledDrawn) return@LaunchedEffect
        progress.animateTo(1f, tween(((1f - progress.value) * CARD_MS).toInt(), easing = LinearEasing))
        if (page < cards.lastIndex) pager.animateScrollToPage(page + 1) else finishShow()
    }

    // Holding a card a moment clears the controls off it, as a quick tap shouldn't flash them.
    var clear by remember { mutableStateOf(false) }
    LaunchedEffect(held) {
        if (held) delay(250)
        clear = held
    }
    val controls by animateFloatAsState(if (clear) 0f else 1f, label = "controls")
    val groundOf = { drawing: Bitmap? -> drawing?.let { Color(it.getPixel(4, it.height - 4)) } }
    val ground by animateColorAsState(
        when (stage) {
            SheetStage.INTRO -> groundOf(thumbs[0])
            SheetStage.STORY -> groundOf(drawn[pager.currentPage])
            SheetStage.END -> groundOf(thumbs[picker.currentPage])
        } ?: Color.Black,
        label = "ground"
    )

    // The title page shows the covers of the songs in the set, on a ground from the first of them.
    val introCovers = remember(pictures) {
        val loaded = pictures.orEmpty()
        (wall + cards.flatMap { card -> card.artKeys().let { (large, small) -> large + small } })
            .mapNotNull { art -> art.song?.takeIf { art.artist == null } }
            .distinctBy { it.album to it.artist }
            .mapNotNull { loaded[CardArt(song = it).key] }
            .take(24)
    }
    val introBackdrop by produceState<Bitmap?>(null, pictures, viewHeight) {
        if (pictures == null || !show) return@produceState
        value = withContext(Dispatchers.Default) { drawRecordBackdrop(introCovers.firstOrNull(), viewHeight) }
    }

    val topControls: @Composable () -> Unit = {
        PressDepthIconButton(
            iconRes = if (muted.value) R.drawable.lucide_ic_volume_x else R.drawable.lucide_ic_volume_2,
            contentDescription = stringResource(if (muted.value) AppR.string.share_card_unmute else AppR.string.share_card_mute),
            tint = Color.White,
            onClick = { muted.value = !muted.value }
        )
        PressDepthIconButton(
            iconRes = R.drawable.lucide_ic_x,
            contentDescription = stringResource(AppR.string.close),
            tint = Color.White,
            onClick = onDismiss
        )
    }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        Box(modifier = Modifier.fillMaxSize().background(ground)) {
            AnimatedContent(
                targetState = stage,
                transitionSpec = { (fadeIn(tween(450)) + scaleIn(tween(450), initialScale = 0.94f)) togetherWith fadeOut(tween(300)) },
                label = "stage"
            ) { shownStage ->
            when (shownStage) {
                SheetStage.INTRO -> RewindIntro(
                    heading = showTitle,
                    covers = introCovers,
                    backdrop = introBackdrop,
                    controls = topControls,
                    onStart = { stage = SheetStage.STORY }
                )
                SheetStage.STORY -> {
                    HorizontalPager(state = pager, modifier = Modifier.fillMaxSize()) { page ->
                        val shown = drawn[page]
                        // The card leaving sinks back and fades as the next slides over it.
                        val away = (pager.currentPage - page) + pager.currentPageOffsetFraction
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier.fillMaxSize().graphicsLayer {
                                val depth = abs(away).coerceAtMost(1f)
                                if (away > 0f) {
                                    translationX = away * size.width * 0.8f
                                    scaleX = 1f - 0.1f * depth
                                    scaleY = 1f - 0.1f * depth
                                    alpha = 1f - 0.6f * depth
                                }
                            }
                        ) {
                            if (shown == null) {
                                CircularProgressIndicator(color = Color.White, modifier = Modifier.size(32.dp))
                            } else {
                                Image(
                                    bitmap = shown.asImageBitmap(),
                                    contentDescription = cards[page].spoken(),
                                    contentScale = ContentScale.FillWidth,
                                    alignment = Alignment.TopCenter,
                                    modifier = Modifier
                                        .fillMaxSize()
                                        // A slow push in while the card is shown.
                                        .graphicsLayer {
                                            val drift = if (page == pager.settledPage && progressPage == page) progress.value else 0f
                                            scaleX = 1f + zoom * drift
                                            scaleY = 1f + zoom * drift
                                        }
                                        // The taps either side, for TalkBack, which can't aim at a side of the card.
                                        .semantics {
                                            customActions = listOfNotNull(
                                                if (page > 0) CustomAccessibilityAction(previousLabel) {
                                                    scope.launch { pager.animateScrollToPage(page - 1) }
                                                    true
                                                } else null,
                                                if (page < cards.lastIndex) CustomAccessibilityAction(nextLabel) {
                                                    scope.launch { pager.animateScrollToPage(page + 1) }
                                                    true
                                                } else CustomAccessibilityAction(doneLabel) {
                                                    finishShow()
                                                    true
                                                }
                                            )
                                        }
                                        .pointerInput(cards.size) {
                                        detectTapGestures(
                                            onPress = {
                                                held = true
                                                tryAwaitRelease()
                                                held = false
                                            },
                                            onTap = { offset ->
                                                val next = if (offset.x < size.width / 3f) pager.currentPage - 1 else pager.currentPage + 1
                                                when {
                                                    next in cards.indices -> scope.launch { pager.animateScrollToPage(next) }
                                                    next > cards.lastIndex -> finishShow()
                                                }
                                            }
                                        )
                                    }
                                )
                                // From the moment the story heads for it, so it doesn't slide in empty.
                                val running = page == pager.targetPage
                                val drifting = Modifier.fillMaxSize().graphicsLayer {
                                    val drift = if (running && progressPage == page) progress.value else 0f
                                    scaleX = 1f + zoom * drift
                                    scaleY = 1f + zoom * drift
                                }
                                liveCards[page]?.let { parts ->
                                    val scene = remember(parts) { LiveScene(cards[page], pictures.orEmpty(), parts, tape) }
                                    LiveCardParts(scene, running, held, drifting)
                                }
                            }
                        }
                    }
                    // A shade under the controls keeps them readable over light art.
                    Column(
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .alpha(controls)
                            .fillMaxWidth()
                            .background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.45f), Color.Transparent)))
                            .statusBarsPadding()
                            .padding(horizontal = 12.dp, vertical = 8.dp)
                    ) {
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.fillMaxWidth()) {
                            cards.indices.forEach { index ->
                                val filled = when {
                                    index < pager.settledPage -> 1f
                                    index == pager.settledPage -> if (progressPage == index) progress.value else 0f
                                    else -> 0f
                                }
                                Box(modifier = Modifier.weight(1f).height(3.dp).clip(RoundedCornerShape(2.dp)).background(Color.White.copy(alpha = 0.3f))) {
                                    Box(modifier = Modifier.fillMaxHeight().fillMaxWidth(filled).background(Color.White))
                                }
                            }
                        }
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                            Text(title, style = MaterialTheme.typography.titleSmall, color = Color.White, modifier = Modifier.weight(1f).padding(start = 8.dp))
                            topControls()
                        }
                    }
                }
                SheetStage.END -> Box(modifier = Modifier.fillMaxSize()) {
                // The picked card's own art, blurred and darkened, behind everything, changing as another is picked.
                Crossfade(targetState = thumbs[picker.currentPage], label = "behind") { behind ->
                    if (behind != null) {
                        // The same wash the cards are drawn on, blurred in code, as Compose's blur needs Android 12.
                        val wash = remember(behind) { washOf(behind, CARD_HEIGHT).asImageBitmap() }
                        Image(
                            bitmap = wash,
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize().drawWithContent {
                                drawContent()
                                drawRect(Color.Black.copy(alpha = 0.35f))
                            }
                        )
                    }
                }
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(vertical = 8.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp)) {
                        Text(
                            if (show) stringResource(AppR.string.rewind_intro_label) else "",
                            fontFamily = SilkscreenFontFamily,
                            fontSize = 14.sp,
                            color = Color.White.copy(alpha = 0.8f),
                            modifier = Modifier.weight(1f).padding(start = 8.dp)
                        )
                        topControls()
                    }
                    Text(
                        if (cards.size > 1) stringResource(AppR.string.share_card_pick) else title,
                        fontFamily = SpaceGroteskFontFamily,
                        fontWeight = FontWeight.Light,
                        fontSize = 34.sp,
                        color = Color.White,
                        modifier = Modifier.padding(top = 4.dp)
                    )
                    HorizontalPager(
                        state = picker,
                        contentPadding = PaddingValues(horizontal = if (cards.size > 1) 64.dp else 40.dp),
                        pageSpacing = 12.dp,
                        modifier = Modifier.weight(1f).fillMaxWidth().padding(vertical = 16.dp)
                    ) { page ->
                        val thumb = thumbs[page]
                        // The cards either side sit back a little, so the one picked stands out.
                        val away = abs((picker.currentPage - page) + picker.currentPageOffsetFraction).coerceAtMost(1f)
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier.fillMaxSize().graphicsLayer {
                                val scale = 1f - 0.12f * away
                                scaleX = scale
                                scaleY = scale
                                alpha = 1f - 0.4f * away
                            }
                        ) {
                            if (thumb == null) {
                                CircularProgressIndicator(color = Color.White, modifier = Modifier.size(32.dp))
                            } else {
                                Image(
                                    bitmap = thumb.asImageBitmap(),
                                    contentDescription = cards[page].spoken(),
                                    modifier = Modifier.aspectRatio(CARD_WIDTH / CARD_HEIGHT.toFloat()).clip(RoundedCornerShape(16.dp))
                                )
                            }
                        }
                    }
                    if (cards.size > 1) {
                        // A dot in each card's own colour; the picked one longer.
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                            cards.indices.forEach { index ->
                                val colour = thumbs[index]?.let { Color(it.getPixel(it.width / 2, it.height - 4)) } ?: Color.White
                                val picked = index == picker.currentPage
                                Box(
                                    modifier = Modifier
                                        .height(8.dp)
                                        .width(if (picked) 24.dp else 8.dp)
                                        .clip(CircleShape)
                                        .background(colour.copy(alpha = if (picked) 1f else 0.7f))
                                        .border(1.dp, Color.White.copy(alpha = if (picked) 0.9f else 0.3f), CircleShape)
                                )
                            }
                        }
                    }
                    if (rankable) {
                        Spacer(Modifier.height(8.dp))
                        RankSwitch(byMinutes, Modifier) { byMinutes = it }
                    }
                    Spacer(Modifier.height(16.dp))
                    val card = cards.getOrNull(picker.currentPage)
                    // Ready once the card is drawn, and one share at a time, so a second tap can't open a second chooser.
                    val ready = thumbs[picker.currentPage] != null && !sharing
                    // What goes out is drawn again at a story's full size, framed over a blur of itself.
                    suspend fun story(): Bitmap? {
                        val loaded = pictures ?: return null
                        card ?: return null
                        return withContext(Dispatchers.Default) { framedForSharing(drawRecordCard(context, card, loaded)) }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp).alpha(if (ready) 1f else 0.4f),
                        horizontalArrangement = Arrangement.SpaceEvenly,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        ShareImageActions { target ->
                            if (ready) {
                                sharing = true
                                scope.launch {
                                    try {
                                        story()?.let { shareImage(context, it, "$title ${card?.label.orEmpty()}", target) }
                                    } finally {
                                        sharing = false
                                    }
                                }
                            }
                        }
                        ShareActionPill(
                            iconRes = R.drawable.lucide_ic_download,
                            label = stringResource(AppR.string.action_save),
                            iconTint = Color.White,
                            onClick = {
                                if (ready) {
                                    sharing = true
                                    scope.launch {
                                        try {
                                            saving = story() ?: return@launch
                                            saveLauncher.launch("CassetteCat_${card?.label.orEmpty().filter { it.isLetterOrDigit() }}.png")
                                        } finally {
                                            sharing = false
                                        }
                                    }
                                }
                            }
                        )
                        if (cards.size > 1) {
                            ShareActionPill(
                                iconRes = R.drawable.lucide_ic_film,
                                label = videoProgress?.let { stringResource(AppR.string.share_card_video_progress, (it * 100).toInt()) }
                                    ?: stringResource(AppR.string.share_card_video),
                                iconTint = Color.White,
                                onClick = {
                                    val loaded = pictures
                                    if (ready && loaded != null) {
                                        sharing = true
                                        videoProgress = 0f
                                        videoJob = scope.launch {
                                            try {
                                                val video = writeRecordVideo(context, cards, loaded) { videoProgress = it }
                                                if (video != null) {
                                                    shareVideo(context, video, title)
                                                } else {
                                                    Toast.makeText(context, AppR.string.share_card_video_failed, Toast.LENGTH_LONG).show()
                                                }
                                            } finally {
                                                videoProgress = null
                                                sharing = false
                                            }
                                        }
                                    }
                                }
                            )
                        }
                    }
                    if (show && cards.size > 1) {
                        TextButton(
                            onClick = {
                                stage = SheetStage.STORY
                                scope.launch { pager.scrollToPage(0) }
                            },
                            modifier = Modifier.padding(top = 8.dp)
                        ) {
                            Icon(painter = painterResource(R.drawable.lucide_ic_rotate_ccw), contentDescription = null, tint = Color.White, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(stringResource(AppR.string.rewind_watch_again), color = Color.White)
                        }
                    }
                }
                }
            }
        }
    }
            }
}

/**
 * The show's title page: a wall of the year's covers drifting past, tilted, fading into the ground, with the title and a
 * button to play under it. A tap anywhere starts. Loading until the ground is drawn.
 */
@Composable
private fun RewindIntro(heading: String, covers: List<Bitmap>, backdrop: Bitmap?, controls: @Composable () -> Unit, onStart: () -> Unit) {
    Box(modifier = Modifier.fillMaxSize().pointerInput(backdrop != null) { if (backdrop != null) detectTapGestures { onStart() } }) {
        if (backdrop == null) {
            CircularProgressIndicator(color = Color.White, modifier = Modifier.align(Alignment.Center).size(32.dp))
        } else {
            Image(bitmap = backdrop.asImageBitmap(), contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            Column(modifier = Modifier.fillMaxSize()) {
                CoverWall(covers, Modifier.fillMaxWidth().weight(1f))
                Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 32.dp)) {
                    Text(
                        stringResource(AppR.string.rewind_intro_label),
                        fontFamily = SilkscreenFontFamily,
                        fontSize = 16.sp,
                        color = Color.White.copy(alpha = 0.8f)
                    )
                    Spacer(Modifier.height(12.dp))
                    Text(
                        heading,
                        fontFamily = SpaceGroteskFontFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 52.sp,
                        lineHeight = 56.sp,
                        color = Color.White
                    )
                }
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .align(Alignment.CenterHorizontally)
                        .navigationBarsPadding()
                        .padding(top = 40.dp, bottom = 48.dp)
                        .size(72.dp)
                        .clip(CircleShape)
                        .background(Color.White)
                        .clickable(role = Role.Button, onClick = onStart)
                ) {
                    Icon(
                        painter = painterResource(R.drawable.lucide_ic_play),
                        contentDescription = stringResource(AppR.string.rewind_start),
                        tint = Color.Black,
                        modifier = Modifier.size(30.dp)
                    )
                }
            }
        }
        Row(
            horizontalArrangement = Arrangement.End,
            modifier = Modifier.align(Alignment.TopEnd).statusBarsPadding().padding(horizontal = 12.dp, vertical = 8.dp)
        ) { controls() }
    }
}

// Rows of covers sliding past, each the other way to the one above, tilted a little and fading out at the foot.
@Composable
private fun CoverWall(covers: List<Bitmap>, modifier: Modifier) {
    if (covers.isEmpty()) {
        Spacer(modifier)
        return
    }
    val drift = rememberInfiniteTransition(label = "wall")
    val shift by drift.animateFloat(0f, 1f, infiniteRepeatable(tween(40_000, easing = LinearEasing)), label = "shift")
    val coverSize = 128.dp
    val gap = 10.dp
    val density = LocalDensity.current
    Box(
        modifier = modifier
            .clipToBounds()
            .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
            .drawWithContent {
                drawContent()
                drawRect(
                    brush = Brush.verticalGradient(listOf(Color.Black, Color.Transparent), startY = size.height * 0.55f, endY = size.height),
                    blendMode = BlendMode.DstIn
                )
            }
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(gap),
            modifier = Modifier
                .align(Alignment.Center)
                .graphicsLayer {
                    rotationZ = -8f
                    scaleX = 1.2f
                    scaleY = 1.2f
                }
        ) {
            repeat(4) { row ->
                // Each row its own turn of the covers, repeated so its slide loops without a seam.
                val rowCovers = List(6) { covers[(row * 6 + it) % covers.size] }
                val span = with(density) { (coverSize + gap).toPx() } * rowCovers.size
                val offset = if (row % 2 == 0) -shift * span else (shift - 1f) * span
                Row(
                    horizontalArrangement = Arrangement.spacedBy(gap),
                    modifier = Modifier.wrapContentWidth(unbounded = true, align = Alignment.Start).offset { IntOffset(offset.roundToInt(), 0) }
                ) {
                    (rowCovers + rowCovers).forEach { cover ->
                        Image(
                            bitmap = cover.asImageBitmap(),
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.size(coverSize).clip(RoundedCornerShape(14.dp))
                        )
                    }
                }
            }
        }
    }
}

private const val FADE_STEPS = 12

/**
 * Plays [song] while the share screen is open, from a third of the way in and fading from one card's song to the
 * next, on a player of its own so the queue is left as it is. Whatever was playing pauses for it and picks up again when
 * the screen closes; a song a server would have to send in blackout stays silent. Returns whether it's muted, which is
 * remembered for next time.
 */
@Composable
private fun cardSoundtrack(song: Song?, playback: PlaybackViewModel, paused: Boolean): MutableState<Boolean> {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("share_cards", Context.MODE_PRIVATE) }
    val muted = remember { mutableStateOf(prefs.getBoolean("muted", false)) }
    // Never louder than the Volume Limit allows, as for anything else the app plays.
    val limit = LocalAppPreferences.current.volumeLimit
    val player = remember {
        ExoPlayer.Builder(context)
            .setMediaSourceFactory(DefaultMediaSourceFactory(context).setDataSourceFactory(streamingDataSourceFactory(context)))
            .build()
            .apply { repeatMode = Player.REPEAT_MODE_ONE }
    }
    // The song the cards paused, so closing them starts that one again and not one played and paused meanwhile.
    var pausedSongId by remember { mutableStateOf<String?>(null) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val held by rememberUpdatedState(paused)
    DisposableEffect(Unit) {
        onDispose {
            player.release()
            val state = playback.playbackState.value
            if (pausedSongId != null && state.currentSong?.id == pausedSongId && !state.isPlaying) playback.togglePlayPause()
        }
    }
    // Quiet while a card is held or the app is in the background, and back where it was after.
    LifecycleResumeEffect(player, paused) {
        if (player.mediaItemCount > 0 && !muted.value && !paused) player.play()
        onPauseOrDispose { player.pause() }
    }
    LaunchedEffect(song?.id, muted.value) {
        prefs.edit { putBoolean("muted", muted.value) }
        val from = player.volume
        repeat(FADE_STEPS) { step ->
            player.volume = from * (1f - (step + 1f) / FADE_STEPS)
            delay(25)
        }
        player.stop()
        val streams = song?.contentUri?.scheme?.startsWith("http") == true
        if (song == null || muted.value || (streams && blackoutActive)) return@LaunchedEffect
        if (pausedSongId == null && playback.playbackState.value.isPlaying) {
            pausedSongId = playback.playbackState.value.currentSong?.id
            playback.pause()
        }
        player.setMediaItem(MediaItem.fromUri(song.contentUri))
        player.prepare()
        player.seekTo(song.durationMs / 3)
        // A card held, or the app sent to the background, while the last song faded keeps it quiet until let go.
        if (!held && lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) player.play()
        repeat(FADE_STEPS) { step ->
            player.volume = limit * (step + 1f) / FADE_STEPS
            delay(50)
        }
    }
    return muted
}
