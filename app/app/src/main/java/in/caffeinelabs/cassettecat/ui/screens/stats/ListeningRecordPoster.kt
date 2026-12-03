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
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.Animatable
import android.graphics.BitmapFactory
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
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
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.content.edit
import androidx.core.graphics.ColorUtils
import androidx.core.graphics.createBitmap
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import com.composables.icons.lucide.R
import `in`.caffeinelabs.cassettecat.R as AppR
import `in`.caffeinelabs.cassettecat.data.library.Song
import `in`.caffeinelabs.cassettecat.data.playback.streamingDataSourceFactory
import `in`.caffeinelabs.cassettecat.data.streaming.blackoutActive
import `in`.caffeinelabs.cassettecat.ui.components.PressDepthIconButton
import `in`.caffeinelabs.cassettecat.ui.components.loadArtistPicture
import `in`.caffeinelabs.cassettecat.ui.components.loadSongArtwork
import `in`.caffeinelabs.cassettecat.ui.playback.PlaybackViewModel
import `in`.caffeinelabs.cassettecat.ui.screens.nowplaying.ShareActionPill
import `in`.caffeinelabs.cassettecat.ui.screens.nowplaying.ShareImageActions
import `in`.caffeinelabs.cassettecat.ui.screens.nowplaying.shareImage
import `in`.caffeinelabs.cassettecat.ui.theme.RecordRed
import `in`.caffeinelabs.cassettecat.ui.theme.extractArtworkAtmospherePalette
import `in`.caffeinelabs.cassettecat.ui.util.CanvasTypefaces
import `in`.caffeinelabs.cassettecat.ui.util.loadCanvasTypefaces
import java.text.NumberFormat
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** A song's artwork or an artist's photo, for a card's art or a row's picture. */
internal data class CardArt(val song: Song? = null, val artist: String? = null) {
    val key: String get() = artist?.let { "artist:$it" } ?: song?.id?.let { "song:$it" } ?: ""
}

/**
 * A card to share. Every card has the period on a label tab, its colours taken from its [art], and CASSETTECAT at the
 * foot, and differs in its [body]. One piece of art fills the top of a story, or four make a grid; with none, the body
 * starts under the tab. [song] plays while the card is shown in the share screen.
 */
internal data class RecordCard(
    val label: String,
    val footer: String,
    val art: List<CardArt>,
    val body: CardBody,
    val song: Song? = null
)

/** A number on the tape counter, with what it counts. */
internal data class CardCounter(val value: Long, val unit: String, val caption: String?)

internal sealed interface CardBody {
    /** Two lists side by side, as a tape's two sides, under a counter, with one more fact under them. */
    data class Sides(val counter: CardCounter, val a: RowSection, val b: RowSection, val extraLabel: String?, val extraValue: String?) : CardBody

    /** A ranked list with pictures, under a counter. */
    data class Rows(val counter: CardCounter, val section: RowSection) : CardBody

    /** Highlights in a grid: what each is, what it was, and how much. */
    data class Facts(val facts: List<Fact>) : CardBody

    /** A meter per value, the largest lit, with the song on repeat in the busiest stretch. */
    data class Meters(
        val counter: CardCounter,
        val values: List<Long>,
        val labels: List<String>,
        val repeatLabel: String?,
        val repeat: CardRow?
    ) : CardBody

    /** How far a milestone is along, as a segmented bar. */
    data class Progress(val counter: CardCounter, val fraction: Float, val label: String) : CardBody
}

internal data class Fact(val label: String, val value: String, val detail: String?)

internal data class RowSection(val title: String, val rows: List<CardRow>, val shown: Int, val round: Boolean = false)

internal data class CardRow(val title: String, val detail: String?, val value: String?, val art: CardArt? = null) {
    val key: String get() = "$title\u0000${detail.orEmpty()}"
}

internal enum class CardSize(val width: Int, val height: Int) { STORY(1080, 1920), SQUARE(1080, 1080) }

/** Where a drawn row sits on the card, in its pixels, so a tap on the preview can hide it. */
internal data class RowHit(val key: String, val left: Float, val top: Float, val right: Float, val bottom: Float)

/** A card's colours: a deep panel of its art's colour, a soft accent of it for what stands out, and quieter tones. */
private class CardColours(val panel: Int, val accent: Int, val text: Int, val muted: Int, val line: Int, val dim: Int)

private fun coloursFrom(bitmap: Bitmap?): CardColours {
    val palette = bitmap?.let(::extractArtworkAtmospherePalette)
    val hsl = FloatArray(3)
    ColorUtils.colorToHSL(palette?.accentColor?.toArgb() ?: RecordRed.toArgb(), hsl)
    val hue = hsl[0]
    val saturation = if (palette?.isMonochrome == true) 0.04f else hsl[1].coerceIn(0.32f, 0.6f)
    fun tone(s: Float, l: Float) = ColorUtils.HSLToColor(floatArrayOf(hue, s, l))
    return CardColours(
        panel = tone(saturation * 0.65f, 0.13f),
        accent = tone(saturation, 0.80f),
        text = tone(saturation * 0.25f, 0.95f),
        muted = tone(saturation * 0.3f, 0.68f),
        line = tone(saturation * 0.5f, 0.22f),
        dim = tone(saturation * 0.45f, 0.33f)
    )
}

private const val MARGIN = 80f

// Instagram's story buttons cover the top and bottom of a story, so words keep clear of them; art can run behind.
private const val STORY_TOP = 250f
private const val STORY_BOTTOM = 340f

private class CardPaints(type: CanvasTypefaces, val colours: CardColours) {
    private val monoFace = type.ibmPlexMono
    private val boldFace = type.spaceGroteskBold
    private val bodyFace = type.ibmPlexSans
    fun mono(size: Float, color: Int = colours.muted) = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { typeface = monoFace; textSize = size; this.color = color }
    fun bold(size: Float, color: Int = colours.text) = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { typeface = boldFace; textSize = size; this.color = color }
    fun body(size: Float, color: Int = colours.muted) = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { typeface = bodyFace; textSize = size; this.color = color }
}

/** Draws [card] at [size] with [pictures] by art key, leaving out the rows whose keys are in [hidden]. */
internal fun drawRecordCard(
    context: Context,
    card: RecordCard,
    size: CardSize,
    pictures: Map<String, Bitmap?>,
    hidden: Set<String>
): Pair<Bitmap, List<RowHit>> {
    val bitmap = createBitmap(size.width, size.height)
    val canvas = Canvas(bitmap)
    val lead = card.art.firstOrNull()?.let { pictures[it.key] } ?: (card.body as? CardBody.Meters)?.repeat?.art?.let { pictures[it.key] }
    val paints = CardPaints(loadCanvasTypefaces(context), coloursFrom(lead))
    val tape = ContextCompat.getDrawable(context, R.drawable.lucide_ic_cassette_tape)?.mutate()
    val logo = BitmapFactory.decodeResource(context.resources, AppR.drawable.cat_black_cassette)
    val hits = mutableListOf<RowHit>()
    canvas.drawColor(paints.colours.panel)
    val width = size.width.toFloat()
    val right = width - MARGIN

    if (size == CardSize.STORY) {
        val bottom = size.height - STORY_BOTTOM
        val contentTop = if (card.art.isNotEmpty()) {
            val artBottom = artHeight(card.body)
            drawArt(canvas, card.art, pictures, RectF(0f, 0f, width, artBottom), tape, paints.colours, corner = 0f)
            drawTab(canvas, card.label, MARGIN, artBottom - 44f, paints)
            artBottom + 96f
        } else {
            drawTab(canvas, card.label, MARGIN, STORY_TOP, paints)
            STORY_TOP + 150f
        }
        drawBody(canvas, card.body, MARGIN, contentTop, right, bottom - 140f, story = true, paints, pictures, hidden, tape, hits)
        drawFooter(canvas, logo, card.footer, MARGIN, right, bottom, paints)
    } else {
        val bottom = size.height - MARGIN
        if (card.art.isNotEmpty()) {
            val artRight = width * 0.46f
            drawArt(canvas, card.art, pictures, RectF(0f, 0f, artRight, size.height.toFloat()), tape, paints.colours, corner = 0f)
            drawTab(canvas, card.label, 48f, bottom - 80f, paints, maxWidth = artRight - 96f)
            val left = artRight + 56f
            drawBody(canvas, card.body, left, MARGIN, right, bottom - 120f, story = false, paints, pictures, hidden, tape, hits)
            drawFooter(canvas, logo, card.footer, left, right, bottom, paints)
        } else {
            drawTab(canvas, card.label, MARGIN, MARGIN, paints)
            drawBody(canvas, card.body, MARGIN, MARGIN + 130f, right, bottom - 120f, story = false, paints, pictures, hidden, tape, hits)
            drawFooter(canvas, logo, card.footer, MARGIN, right, bottom, paints)
        }
    }
    return bitmap to hits
}

// How far a story's art reaches down, leaving its body the room it needs below.
private fun artHeight(body: CardBody): Float = when (body) {
    is CardBody.Sides -> 820f
    is CardBody.Rows -> 700f
    is CardBody.Facts -> 900f
    else -> 860f
}

// The period on a label tab, as on a cassette's spine: the card's accent, with the panel's colour for the words.
private fun drawTab(canvas: Canvas, text: String, left: Float, top: Float, paints: CardPaints, maxWidth: Float = Float.MAX_VALUE) {
    val paint = paints.mono(36f, paints.colours.panel)
    val label = truncateText(paint, text, maxWidth - 56f)
    val width = paint.measureText(label) + 56f
    canvas.drawRoundRect(RectF(left, top, left + width, top + 84f), 12f, 12f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = paints.colours.accent })
    canvas.drawText(label, left + 28f, top + 56f, paint)
}

// The cat with its cassette, and one more fact across from it.
private fun drawFooter(canvas: Canvas, logo: Bitmap?, footer: String, left: Float, right: Float, bottom: Float, paints: CardPaints) {
    val size = 104f
    logo?.let { canvas.drawBitmap(it, null, RectF(left - 8f, bottom - size, left - 8f + size, bottom), Paint(Paint.FILTER_BITMAP_FLAG)) }
    canvas.drawText(footer, right, bottom - 34f, paints.mono(32f).apply { textAlign = Paint.Align.RIGHT })
}

private fun drawBody(
    canvas: Canvas,
    body: CardBody,
    left: Float,
    top: Float,
    right: Float,
    bottom: Float,
    story: Boolean,
    paints: CardPaints,
    pictures: Map<String, Bitmap?>,
    hidden: Set<String>,
    tape: Drawable?,
    hits: MutableList<RowHit>
) {
    val colours = paints.colours
    when (body) {
        is CardBody.Sides -> {
            val y = drawCounter(canvas, body.counter, left, top, story, paints)
            if (story) {
                val column = (right - left - 48f) / 2f
                drawNameList(canvas, body.a, left, y, left + column, bottom, paints, hidden, hits)
                drawNameList(canvas, body.b, left + column + 48f, y, right, bottom, paints, hidden, hits)
            } else {
                drawNameList(canvas, body.a, left, y, right, bottom, paints, hidden, hits)
            }
        }
        is CardBody.Rows -> {
            val y = drawCounter(canvas, body.counter, left, top, story, paints)
            if (story) drawPictureList(canvas, body.section, left, y, right, bottom, paints, pictures, hidden, tape, hits)
            else drawNameList(canvas, body.section, left, y, right, bottom, paints, hidden, hits, values = true)
        }
        is CardBody.Facts -> {
            val columns = if (story) 2 else 1
            val cell = (right - left - 48f * (columns - 1)) / columns
            val rowHeight = if (story) ((bottom - top) / 2f).coerceAtMost(260f) else ((bottom - top) / body.facts.size).coerceAtMost(200f)
            val valueSize = if (story) 64f else 50f
            body.facts.forEachIndexed { index, fact ->
                val x = left + (index % columns) * (cell + 48f)
                val y = top + (index / columns) * rowHeight
                canvas.drawText(fact.label, x, y + 32f, paints.mono(30f))
                val value = paints.bold(valueSize, colours.accent)
                canvas.drawText(truncateText(value, fact.value, cell), x, y + 32f + valueSize * 1.15f, value)
                fact.detail?.let { canvas.drawText(truncateText(paints.body(34f), it, cell), x, y + 32f + valueSize * 1.15f + 52f, paints.body(34f)) }
            }
        }
        is CardBody.Meters -> {
            var y = drawCounter(canvas, body.counter, left, top, true, paints)
            val meterHeight = if (story) 460f else 260f
            drawMeters(canvas, body.values, body.labels, left, y, right, meterHeight, paints)
            y += meterHeight + 110f
            val repeat = body.repeat
            if (repeat != null && body.repeatLabel != null && y + 150f < bottom) {
                val thumb = 150f
                drawCropped(canvas, tape, repeat.art?.let { pictures[it.key] }, RectF(left, y, left + thumb, y + thumb), 16f, colours)
                val textLeft = left + thumb + 36f
                canvas.drawText(body.repeatLabel, textLeft, y + 46f, paints.mono(30f))
                val name = paints.bold(56f, colours.accent)
                canvas.drawText(truncateText(name, repeat.title, right - textLeft), textLeft, y + 112f, name)
                repeat.detail?.let { canvas.drawText(truncateText(paints.body(34f), it, right - textLeft), textLeft, y + 158f, paints.body(34f)) }
            }
        }
        is CardBody.Progress -> {
            val y = drawCounter(canvas, body.counter, left, top, true, paints)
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
        }
    }
}

// The tape counter, large, with its unit and caption; a square's narrow column shows the number plainly. Returns where
// what follows starts.
private fun drawCounter(canvas: Canvas, counter: CardCounter, left: Float, top: Float, story: Boolean, paints: CardPaints): Float {
    val colours = paints.colours
    val unit = paints.mono(38f, colours.accent)
    if (!story) {
        val number = paints.bold(96f, colours.accent)
        val text = NumberFormat.getIntegerInstance().format(counter.value)
        canvas.drawText(text, left, top + 86f, number)
        canvas.drawText(counter.unit, left + number.measureText(text) + 16f, top + 86f, unit)
        counter.caption?.let { canvas.drawText(it, left, top + 140f, paints.body(32f)) }
        return top + if (counter.caption != null) 200f else 150f
    }
    val digit = 112f
    val height = digit * 1.36f
    val width = drawTapeCounter(canvas, counter.value, left, top, digit, paints)
    canvas.drawText(counter.unit, left + width + 22f, top + height - 12f, unit)
    var y = top + height
    counter.caption?.let {
        canvas.drawText(truncateText(paints.body(36f), it, canvas.width - left - MARGIN), left, y + 62f, paints.body(36f))
        y += 62f
    }
    return y + 80f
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
    hidden: Set<String>,
    hits: MutableList<RowHit>,
    values: Boolean = false
): Float {
    val colours = paints.colours
    canvas.drawText(section.title, left, top + 30f, paints.mono(30f))
    var y = top + 56f
    val rows = section.rows.filter { it.key !in hidden }.take(section.shown)
    val rowHeight = ((bottom - y) / rows.size.coerceAtLeast(1)).coerceIn(64f, 92f)
    val rank = paints.bold(42f, colours.accent)
    val name = paints.bold(46f)
    val value = paints.mono(30f).apply { textAlign = Paint.Align.RIGHT }
    rows.forEachIndexed { index, row ->
        val baseline = y + rowHeight * 0.68f
        canvas.drawText("${index + 1}", left, baseline, rank)
        val valueWidth = if (values) row.value?.let { value.measureText(it) + 20f } ?: 0f else 0f
        canvas.drawText(truncateText(name, row.title, right - left - 52f - valueWidth), left + 52f, baseline, name)
        if (values) row.value?.let { canvas.drawText(it, right, baseline, value) }
        hits += RowHit(row.key, left, y, right, y + rowHeight)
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
    hidden: Set<String>,
    tape: Drawable?,
    hits: MutableList<RowHit>
) {
    val colours = paints.colours
    canvas.drawText(section.title, left, top + 30f, paints.mono(30f))
    val rows = section.rows.filter { it.key !in hidden }.take(section.shown)
    val listTop = top + 60f
    val rowHeight = ((bottom - listTop) / rows.size.coerceAtLeast(1)).coerceIn(80f, 124f)
    val thumb = rowHeight * 0.74f
    val rank = paints.bold(42f)
    val name = paints.bold(46f)
    val detail = paints.body(32f)
    val value = paints.mono(32f).apply { textAlign = Paint.Align.RIGHT }
    rows.forEachIndexed { index, row ->
        val y = listTop + index * rowHeight
        val middle = y + rowHeight / 2f
        rank.color = if (index < 3) colours.accent else colours.muted
        canvas.drawText("${index + 1}", left, middle + 15f, rank)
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
            canvas.drawText(truncateText(name, row.title, textWidth), textLeft, middle - 2f, name)
            canvas.drawText(truncateText(detail, row.detail, textWidth), textLeft, middle + 40f, detail)
        } else {
            canvas.drawText(truncateText(name, row.title, textWidth), textLeft, middle + 16f, name)
        }
        row.value?.let { canvas.drawText(it, right, middle + 12f, value) }
        hits += RowHit(row.key, left, y, right, y + rowHeight)
    }
}

private fun drawMeters(canvas: Canvas, values: List<Long>, labels: List<String>, left: Float, top: Float, right: Float, height: Float, paints: CardPaints) {
    val colours = paints.colours
    val most = values.maxOrNull()?.coerceAtLeast(1L) ?: 1L
    val hot = values.indexOf(most).takeIf { values.any { it > 0 } } ?: -1
    val gap = if (values.size > 12) 6f else 12f
    val width = (right - left - gap * (values.size - 1)) / values.size
    val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    values.forEachIndexed { column, value ->
        val x = left + column * (width + gap)
        val barHeight = if (value > 0) (value.toFloat() / most * height).coerceAtLeast(width) else width / 2f
        paint.color = when {
            value == 0L -> colours.line
            column == hot -> colours.accent
            else -> colours.dim
        }
        canvas.drawRoundRect(RectF(x, top + height - barHeight, x + width, top + height), width / 3f, width / 3f, paint)
    }
    // The first, the busiest and the last are labelled, so the strip reads at a glance without crowding.
    listOf(0, hot, values.lastIndex).distinct().filter { it in labels.indices }.forEach { column ->
        val label = paints.mono(30f, if (column == hot) colours.accent else colours.muted).apply {
            textAlign = when (column) {
                0 -> Paint.Align.LEFT
                values.lastIndex -> Paint.Align.RIGHT
                else -> Paint.Align.CENTER
            }
        }
        val x = when (column) {
            0 -> left
            values.lastIndex -> right
            else -> left + column * (width + gap) + width / 2f
        }
        canvas.drawText(labels[column], x, top + height + 50f, label)
    }
}

// A number as a tape counter from [left]: one window with a hairline between its digits, in the card's colours, with
// the leading zeros dimmed. Returns the counter's width.
private fun drawTapeCounter(canvas: Canvas, value: Long, left: Float, top: Float, digitWidth: Float, paints: CardPaints): Float {
    val colours = paints.colours
    val digits = value.toString().padStart(4, '0')
    val firstSignificant = digits.indexOfFirst { it != '0' }.takeIf { it >= 0 } ?: (digits.length - 1)
    val height = digitWidth * 1.36f
    val width = digits.length * digitWidth
    val window = RectF(left, top, left + width, top + height)
    canvas.drawRoundRect(window, 16f, 16f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = ColorUtils.blendARGB(colours.panel, android.graphics.Color.BLACK, 0.35f) })
    canvas.drawRoundRect(window, 16f, 16f, Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 3f; color = colours.dim })
    val divider = Paint().apply { color = colours.line; strokeWidth = 3f }
    for (index in 1 until digits.length) {
        canvas.drawLine(left + index * digitWidth, top, left + index * digitWidth, top + height, divider)
    }
    val digitPaint = paints.mono(height * 0.66f).apply { textAlign = Paint.Align.CENTER }
    digits.forEachIndexed { index, digit ->
        digitPaint.color = if (index < firstSignificant) colours.dim else colours.accent
        val baseline = top + height / 2f - (digitPaint.descent() + digitPaint.ascent()) / 2f
        canvas.drawText(digit.toString(), left + index * digitWidth + digitWidth / 2f, baseline, digitPaint)
    }
    return width
}

// One piece of art filling [area], or four as a two-by-two grid.
private fun drawArt(canvas: Canvas, art: List<CardArt>, pictures: Map<String, Bitmap?>, area: RectF, tape: Drawable?, colours: CardColours, corner: Float) {
    if (art.size < 4) {
        drawCropped(canvas, tape, pictures[art.first().key], area, corner, colours)
        return
    }
    val gap = 6f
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

private fun truncateText(paint: Paint, text: String, maxWidth: Float): String {
    if (paint.measureText(text) <= maxWidth) return text
    var truncated = text
    while (truncated.isNotEmpty() && paint.measureText("$truncated…") > maxWidth) {
        truncated = truncated.dropLast(1)
    }
    return if (truncated.isEmpty()) text else "$truncated…"
}

/** Every piece of art a card draws: its own, large, and its rows' and repeat song's, small. */
private fun RecordCard.artKeys(): Pair<List<CardArt>, List<CardArt>> {
    val small = when (val body = body) {
        is CardBody.Sides -> body.a.rows + body.b.rows
        is CardBody.Rows -> body.section.rows
        is CardBody.Meters -> listOfNotNull(body.repeat)
        else -> emptyList()
    }.mapNotNull { it.art }
    return art to small
}

private const val CARD_MS = 7_000

/**
 * The cards full screen, as a story: a segment for each across the top filling as it shows, a tap on the right or a
 * swipe for the next and on the left for the one before, moving on by itself and holding while pressed. A long press on
 * a row leaves it out. Each card's song plays; story or square, plays or minutes where they rank, and where to send or
 * save it are along the foot. [cardsFor] gives the cards ranked by minutes or by plays.
 */
@Composable
internal fun RecordCardSheet(
    title: String,
    cardsFor: (byMinutes: Boolean) -> List<RecordCard>,
    rankable: Boolean,
    initialByMinutes: Boolean,
    playback: PlaybackViewModel,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var size by rememberSaveable { mutableStateOf(CardSize.STORY) }
    var byMinutes by rememberSaveable { mutableStateOf(initialByMinutes) }
    var hidden by remember { mutableStateOf(emptySet<String>()) }
    var sharing by remember { mutableStateOf(false) }
    var held by remember { mutableStateOf(false) }
    val cards = remember(byMinutes) { cardsFor(byMinutes) }
    val pager = rememberPagerState { cards.size }
    val shownCard = cards.getOrNull(pager.currentPage)

    // Large art at full size, the rest as thumbnails.
    val pictures by produceState(emptyMap<String, Bitmap?>(), cards) {
        val (large, small) = cards.map { it.artKeys() }.let { all -> all.flatMap { it.first } to all.flatMap { it.second } }
        suspend fun load(art: CardArt, thumbnail: Boolean): Bitmap? =
            art.artist?.let { loadArtistPicture(context, it, thumbnail = thumbnail) } ?: art.song?.let { loadSongArtwork(context, it, thumbnail = thumbnail) }
        val loaded = mutableMapOf<String, Bitmap?>()
        large.distinctBy { it.key }.forEach { loaded[it.key] = load(it, thumbnail = false) }
        small.distinctBy { it.key }.filter { it.key !in loaded }.forEach { loaded[it.key] = load(it, thumbnail = true) }
        value = loaded
    }
    val muted = cardSoundtrack(shownCard?.song, playback)

    var saving by remember { mutableStateOf<Bitmap?>(null) }
    val saveLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("image/png")) { uri ->
        val bitmap = saving
        saving = null
        if (uri != null && bitmap != null) {
            scope.launch(Dispatchers.IO) {
                context.contentResolver.openOutputStream(uri)?.use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
            }
        }
    }

    // Each card fills its segment over a few seconds and then moves on, holding while pressed or sharing.
    val progress = remember { Animatable(0f) }
    var progressPage by remember { mutableIntStateOf(-1) }
    LaunchedEffect(pager.currentPage, held, sharing) {
        if (progressPage != pager.currentPage) {
            progress.snapTo(0f)
            progressPage = pager.currentPage
        }
        if (held || sharing) return@LaunchedEffect
        progress.animateTo(1f, tween(((1f - progress.value) * CARD_MS).toInt(), easing = LinearEasing))
        if (pager.currentPage < cards.lastIndex) pager.animateScrollToPage(pager.currentPage + 1)
    }

    var drawn by remember { mutableStateOf<Map<Int, Pair<Bitmap, List<RowHit>>>>(emptyMap()) }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        Box(modifier = Modifier.fillMaxSize().background(Color.Black)) {
            HorizontalPager(state = pager, modifier = Modifier.fillMaxSize()) { page ->
                val card = cards[page]
                val drawing by produceState<Pair<Bitmap, List<RowHit>>?>(null, card, size, pictures, hidden) {
                    value = withContext(Dispatchers.Default) { drawRecordCard(context, card, size, pictures, hidden) }
                }
                SideEffect { drawing?.let { if (drawn[page] !== it) drawn = drawn + (page to it) } }
                BoxWithConstraints(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
                    val shown = drawing
                    if (shown == null) {
                        CircularProgressIndicator(color = MaterialTheme.colorScheme.tertiary, modifier = Modifier.size(32.dp))
                    } else {
                        Image(
                            bitmap = shown.first.asImageBitmap(),
                            contentDescription = null,
                            contentScale = ContentScale.Fit,
                            modifier = Modifier.fillMaxSize().pointerInput(shown, cards.size) {
                                // Where the card sits once fitted to the screen, to find the row under a long press.
                                fun cardPoint(offset: Offset): Offset {
                                    val scale = minOf(this.size.width / shown.first.width.toFloat(), this.size.height / shown.first.height.toFloat())
                                    val left = (this.size.width - shown.first.width * scale) / 2f
                                    val top = (this.size.height - shown.first.height * scale) / 2f
                                    return Offset((offset.x - left) / scale, (offset.y - top) / scale)
                                }
                                detectTapGestures(
                                    onPress = {
                                        held = true
                                        tryAwaitRelease()
                                        held = false
                                    },
                                    onTap = { offset ->
                                        val next = if (offset.x < this.size.width / 3f) pager.currentPage - 1 else pager.currentPage + 1
                                        if (next in cards.indices) scope.launch { pager.animateScrollToPage(next) }
                                    },
                                    onLongPress = { offset ->
                                        val point = cardPoint(offset)
                                        shown.second.firstOrNull { point.x in it.left..it.right && point.y in it.top..it.bottom }?.let { hidden = hidden + it.key }
                                    }
                                )
                            }
                        )
                    }
                }
            }

            Column(modifier = Modifier.align(Alignment.TopCenter).fillMaxWidth().statusBarsPadding().padding(horizontal = 12.dp, vertical = 8.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.fillMaxWidth()) {
                    cards.indices.forEach { index ->
                        val filled = when {
                            index < pager.currentPage -> 1f
                            index == pager.currentPage -> progress.value
                            else -> 0f
                        }
                        Box(modifier = Modifier.weight(1f).height(3.dp).clip(RoundedCornerShape(2.dp)).background(Color.White.copy(alpha = 0.3f))) {
                            Box(modifier = Modifier.fillMaxHeight().fillMaxWidth(filled).background(Color.White))
                        }
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    Text(title, style = MaterialTheme.typography.titleSmall, color = Color.White, modifier = Modifier.weight(1f).padding(start = 8.dp))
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
            }

            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .background(Color.Black.copy(alpha = 0.55f))
                    .navigationBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 12.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.height(32.dp)) {
                    if (hidden.isEmpty()) {
                        Text(stringResource(AppR.string.share_card_hide_hint), style = MaterialTheme.typography.bodySmall, color = Color.White.copy(alpha = 0.7f))
                    } else {
                        Text(pluralStringResource(AppR.plurals.share_card_hidden, hidden.size, hidden.size), style = MaterialTheme.typography.bodySmall, color = Color.White.copy(alpha = 0.7f))
                        Spacer(Modifier.size(12.dp))
                        Text(
                            stringResource(AppR.string.queue_undo),
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.tertiary,
                            modifier = Modifier.padding(8.dp).pointerInput(Unit) { detectTapGestures { hidden = emptySet() } }
                        )
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center, modifier = Modifier.fillMaxWidth()) {
                    ChoiceChips(
                        listOf(stringResource(AppR.string.share_card_story), stringResource(AppR.string.share_card_square)),
                        selected = size.ordinal,
                        onSelect = { size = CardSize.entries[it] }
                    )
                    if (rankable) {
                        Spacer(Modifier.size(12.dp))
                        ChoiceChips(
                            listOf(stringResource(AppR.string.stats_rank_plays), stringResource(AppR.string.stats_rank_minutes)),
                            selected = if (byMinutes) 1 else 0,
                            onSelect = { byMinutes = it == 1 }
                        )
                    }
                }
                Spacer(Modifier.height(12.dp))
                val current = drawn[pager.currentPage]?.first
                // Ready once the card is drawn, and one share at a time, so a second tap can't open a second chooser.
                val ready = current != null && !sharing
                Row(
                    modifier = Modifier.fillMaxWidth().alpha(if (ready) 1f else 0.4f),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    ShareImageActions { target ->
                        if (current != null && !sharing) {
                            sharing = true
                            scope.launch {
                                try {
                                    shareImage(context, current, "$title ${shownCard?.label.orEmpty()}", target)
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
                            if (current != null) {
                                saving = current
                                saveLauncher.launch("CassetteCat_${shownCard?.label.orEmpty().filter { it.isLetterOrDigit() }}.png")
                            }
                        }
                    )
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
private fun cardSoundtrack(song: Song?, playback: PlaybackViewModel): MutableState<Boolean> {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("share_cards", Context.MODE_PRIVATE) }
    val muted = remember { mutableStateOf(prefs.getBoolean("muted", false)) }
    val player = remember {
        ExoPlayer.Builder(context)
            .setMediaSourceFactory(DefaultMediaSourceFactory(context).setDataSourceFactory(streamingDataSourceFactory(context)))
            .build()
            .apply { repeatMode = Player.REPEAT_MODE_ONE }
    }
    var pausedPlayback by remember { mutableStateOf(false) }
    DisposableEffect(Unit) {
        onDispose {
            player.release()
            if (pausedPlayback) playback.togglePlayPause()
        }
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
        if (!pausedPlayback && playback.playbackState.value.isPlaying) {
            playback.pause()
            pausedPlayback = true
        }
        player.setMediaItem(MediaItem.fromUri(song.contentUri))
        player.prepare()
        player.seekTo(song.durationMs / 3)
        player.play()
        repeat(FADE_STEPS) { step ->
            player.volume = (step + 1f) / FADE_STEPS
            delay(50)
        }
    }
    return muted
}
