package `in`.caffeinelabs.cassettecat.ui.screens.stats

import android.content.Context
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
import androidx.compose.foundation.layout.aspectRatio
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
import `in`.caffeinelabs.cassettecat.ui.screens.nowplaying.ShareSheet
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
    val saturation = if (palette?.isMonochrome == true) 0.04f else hsl[1].coerceIn(0.28f, 0.55f)
    fun tone(s: Float, l: Float) = ColorUtils.HSLToColor(floatArrayOf(hue, s, l))
    return CardColours(
        panel = tone(saturation * 0.6f, 0.12f),
        accent = tone(saturation, 0.80f),
        text = tone(saturation * 0.25f, 0.94f),
        muted = tone(saturation * 0.3f, 0.66f),
        line = tone(saturation * 0.5f, 0.22f),
        dim = tone(saturation * 0.45f, 0.32f)
    )
}

private const val MARGIN = 80f

// Instagram's story buttons cover the top and bottom of a story, so its content keeps clear of them.
private const val STORY_TOP = 250f
private const val STORY_BOTTOM = 340f

private class CardPaints(type: CanvasTypefaces, val colours: CardColours) {
    fun mono(size: Float, color: Int = colours.muted) = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { typeface = monoFace; textSize = size; this.color = color }
    fun name(size: Float, color: Int = colours.text) = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { typeface = nameFace; textSize = size; this.color = color }
    fun body(size: Float, color: Int = colours.muted) = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { typeface = bodyFace; textSize = size; this.color = color }
    private val monoFace = type.ibmPlexMono
    private val nameFace = type.spaceGroteskMedium
    private val bodyFace = type.ibmPlexSans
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
    val colours = paints.colours
    val tape = ContextCompat.getDrawable(context, R.drawable.lucide_ic_cassette_tape)?.mutate()
    val hits = mutableListOf<RowHit>()
    canvas.drawColor(colours.panel)

    val story = size == CardSize.STORY
    val top = if (story) STORY_TOP else MARGIN
    val bottom = size.height - if (story) STORY_BOTTOM else MARGIN
    val right = size.width - MARGIN

    if (story) {
        var y = top
        if (card.art.isNotEmpty()) {
            val artBottom = top + 600f
            drawArt(canvas, card.art, pictures, RectF(MARGIN, top, right, artBottom), tape, colours)
            drawTab(canvas, card.label, MARGIN + 30f, artBottom - 34f, paints)
            y = artBottom + 84f
        } else {
            drawTab(canvas, card.label, MARGIN, top, paints)
            y = top + 120f
        }
        drawBody(canvas, card.body, MARGIN, y, right, bottom - 120f, wide = true, paints, pictures, hidden, tape, hits)
        drawFooter(canvas, card.footer, MARGIN, right, bottom, paints)
    } else {
        var left = MARGIN
        if (card.art.isNotEmpty()) {
            val artRight = MARGIN + 400f
            drawArt(canvas, card.art, pictures, RectF(MARGIN, top, artRight, bottom), tape, colours)
            drawTab(canvas, card.label, MARGIN + 24f, bottom - 92f, paints, maxWidth = 352f)
            left = artRight + 50f
            drawBody(canvas, card.body, left, top, right, bottom - 120f, wide = false, paints, pictures, hidden, tape, hits)
        } else {
            drawTab(canvas, card.label, MARGIN, top, paints)
            drawBody(canvas, card.body, MARGIN, top + 120f, right, bottom - 120f, wide = false, paints, pictures, hidden, tape, hits)
        }
        drawFooter(canvas, card.footer, left, right, bottom, paints)
    }
    return bitmap to hits
}

// The period on a label tab, as on a cassette's spine, in the card's accent with the panel's colour for the words.
private fun drawTab(canvas: Canvas, text: String, left: Float, top: Float, paints: CardPaints, maxWidth: Float = Float.MAX_VALUE) {
    val paint = paints.mono(32f, paints.colours.panel)
    val label = truncateText(paint, text, maxWidth - 48f)
    val width = paint.measureText(label) + 48f
    canvas.drawRoundRect(RectF(left, top, left + width, top + 68f), 10f, 10f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = paints.colours.accent })
    canvas.drawText(label, left + 24f, top + 46f, paint)
}

private fun drawFooter(canvas: Canvas, footer: String, left: Float, right: Float, bottom: Float, paints: CardPaints) {
    canvas.drawLine(left, bottom - 64f, right, bottom - 64f, Paint().apply { color = paints.colours.line; strokeWidth = 2f })
    canvas.drawText("CASSETTECAT", left, bottom - 6f, paints.mono(30f, paints.colours.text))
    canvas.drawText(footer, right, bottom - 6f, paints.mono(30f).apply { textAlign = Paint.Align.RIGHT })
}

private fun drawBody(
    canvas: Canvas,
    body: CardBody,
    left: Float,
    top: Float,
    right: Float,
    bottom: Float,
    wide: Boolean,
    paints: CardPaints,
    pictures: Map<String, Bitmap?>,
    hidden: Set<String>,
    tape: Drawable?,
    hits: MutableList<RowHit>
) {
    val colours = paints.colours
    when (body) {
        is CardBody.Sides -> {
            var y = drawCounter(canvas, body.counter, left, top, wide, paints)
            if (wide) {
                val column = (right - left - 40f) / 2f
                val listBottom = drawTextList(canvas, body.a, left, y, left + column, paints, hidden, hits)
                drawTextList(canvas, body.b, left + column + 40f, y, right, paints, hidden, hits)
                y = listBottom + 40f
                if (body.extraLabel != null && body.extraValue != null && y + 110f < bottom) {
                    canvas.drawText(body.extraLabel, left, y + 26f, paints.mono(26f))
                    canvas.drawText(truncateText(paints.name(48f), body.extraValue, right - left), left, y + 86f, paints.name(48f, colours.accent))
                }
            } else {
                drawTextList(canvas, body.a, left, y, right, paints, hidden, hits)
            }
        }
        is CardBody.Rows -> {
            val y = drawCounter(canvas, body.counter, left, top, wide, paints)
            if (wide) drawPictureList(canvas, body.section, left, y, right, bottom, paints, pictures, hidden, tape, hits)
            else drawTextList(canvas, body.section, left, y, right, paints, hidden, hits, valueColumn = true)
        }
        is CardBody.Facts -> {
            val columns = if (wide) 2 else 1
            val cell = (right - left - 40f * (columns - 1)) / columns
            val rowHeight = if (wide) 190f else ((bottom - top) / body.facts.size).coerceAtMost(170f)
            body.facts.forEachIndexed { index, fact ->
                val x = left + (index % columns) * (cell + 40f)
                val y = top + (index / columns) * rowHeight
                canvas.drawText(fact.label, x, y + 26f, paints.mono(26f))
                val valuePaint = paints.name(if (wide) 46f else 40f, colours.accent)
                canvas.drawText(truncateText(valuePaint, fact.value, cell), x, y + 84f, valuePaint)
                fact.detail?.let { canvas.drawText(truncateText(paints.body(28f), it, cell), x, y + 126f, paints.body(28f)) }
            }
        }
        is CardBody.Meters -> {
            var y = drawCounter(canvas, body.counter, left, top, true, paints)
            val meterHeight = if (wide) 360f else 240f
            drawMeters(canvas, body.values, body.labels, left, y, right, meterHeight, paints)
            y += meterHeight + 90f
            val repeat = body.repeat
            if (repeat != null && body.repeatLabel != null && y + 130f < bottom) {
                val thumb = 120f
                drawPicture(canvas, tape, repeat.art?.let { pictures[it.key] }, left, y, thumb, round = false, colours)
                canvas.drawText(body.repeatLabel, left + thumb + 30f, y + 44f, paints.mono(26f))
                val namePaint = paints.name(40f, colours.accent)
                canvas.drawText(truncateText(namePaint, repeat.title, right - left - thumb - 30f), left + thumb + 30f, y + 96f, namePaint)
            }
        }
        is CardBody.Progress -> {
            val y = drawCounter(canvas, body.counter, left, top, true, paints)
            val segments = 20
            val gap = 8f
            val width = (right - left - gap * (segments - 1)) / segments
            val lit = (body.fraction.coerceIn(0f, 1f) * segments).toInt()
            val paint = Paint(Paint.ANTI_ALIAS_FLAG)
            repeat(segments) { index ->
                paint.color = if (index < lit) colours.accent else colours.dim
                val x = left + index * (width + gap)
                canvas.drawRoundRect(RectF(x, y, x + width, y + 36f), 6f, 6f, paint)
            }
            canvas.drawText(body.label, left, y + 110f, paints.body(32f))
        }
    }
}

// The tape counter with its unit and caption; a square's narrow column shows the number plainly instead. Returns where
// what follows starts.
private fun drawCounter(canvas: Canvas, counter: CardCounter, left: Float, top: Float, wide: Boolean, paints: CardPaints): Float {
    val colours = paints.colours
    val unitPaint = paints.mono(30f, colours.accent)
    if (!wide) {
        val number = paints.mono(64f, colours.accent)
        val text = NumberFormat.getIntegerInstance().format(counter.value)
        canvas.drawText(text, left, top + 60f, number)
        canvas.drawText(counter.unit, left + number.measureText(text) + 14f, top + 60f, unitPaint)
        return top + 110f
    }
    val width = drawTapeCounter(canvas, counter.value, left, top, 86f, paints)
    canvas.drawText(counter.unit, left + width + 18f, top + 112f, unitPaint)
    var y = top + 117f
    counter.caption?.let {
        canvas.drawText(it, left, y + 54f, paints.body(32f))
        y += 54f
    }
    return y + 70f
}

// Ranked names in a column, as one side of a tape. Returns where the list ends.
private fun drawTextList(
    canvas: Canvas,
    section: RowSection,
    left: Float,
    top: Float,
    right: Float,
    paints: CardPaints,
    hidden: Set<String>,
    hits: MutableList<RowHit>,
    valueColumn: Boolean = false
): Float {
    val colours = paints.colours
    canvas.drawText(section.title, left, top + 26f, paints.mono(26f))
    var y = top + 56f
    val rowHeight = 64f
    val rank = paints.mono(30f, colours.accent)
    val name = paints.name(36f)
    val value = paints.mono(26f).apply { textAlign = Paint.Align.RIGHT }
    section.rows.filter { it.key !in hidden }.take(section.shown).forEachIndexed { index, row ->
        val baseline = y + 44f
        canvas.drawText("${index + 1}", left, baseline, rank)
        val valueWidth = if (valueColumn) row.value?.let { value.measureText(it) + 20f } ?: 0f else 0f
        canvas.drawText(truncateText(name, row.title, right - left - 44f - valueWidth), left + 44f, baseline, name)
        if (valueColumn) row.value?.let { canvas.drawText(it, right, baseline, value) }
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
    canvas.drawText(section.title, left, top + 26f, paints.mono(26f))
    val rows = section.rows.filter { it.key !in hidden }.take(section.shown)
    val listTop = top + 56f
    val rowHeight = ((bottom - listTop) / rows.size.coerceAtLeast(1)).coerceIn(72f, 110f)
    val thumb = rowHeight * 0.68f
    val rank = paints.mono(30f)
    val name = paints.name(38f)
    val detail = paints.body(28f)
    val value = paints.mono(28f).apply { textAlign = Paint.Align.RIGHT }
    rows.forEachIndexed { index, row ->
        val y = listTop + index * rowHeight
        val middle = y + rowHeight / 2f
        rank.color = if (index < 3) colours.accent else colours.muted
        canvas.drawText("%02d".format(Locale.US, index + 1), left, middle + 11f, rank)
        drawPicture(canvas, tape, row.art?.let { pictures[it.key] }, left + 70f, middle - thumb / 2f, thumb, section.round, colours)
        val textLeft = left + 70f + thumb + 28f
        val valueWidth = row.value?.let { value.measureText(it) + 24f } ?: 0f
        val textWidth = right - textLeft - valueWidth
        if (row.detail != null) {
            canvas.drawText(truncateText(name, row.title, textWidth), textLeft, middle - 4f, name)
            canvas.drawText(truncateText(detail, row.detail, textWidth), textLeft, middle + 34f, detail)
        } else {
            canvas.drawText(truncateText(name, row.title, textWidth), textLeft, middle + 13f, name)
        }
        row.value?.let { canvas.drawText(it, right, middle + 10f, value) }
        hits += RowHit(row.key, left, y, right, y + rowHeight)
    }
}

private fun drawMeters(canvas: Canvas, values: List<Long>, labels: List<String>, left: Float, top: Float, right: Float, height: Float, paints: CardPaints) {
    val colours = paints.colours
    val most = values.maxOrNull()?.coerceAtLeast(1L) ?: 1L
    val hot = values.indexOf(most).takeIf { values.any { it > 0 } } ?: -1
    val gap = 10f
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
    val labelPaint = paints.mono(26f)
    listOf(0, hot, values.lastIndex).distinct().filter { it in labels.indices }.forEach { column ->
        val paint2 = TextPaint(labelPaint).apply {
            color = if (column == hot) colours.accent else colours.muted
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
        canvas.drawText(labels[column], x, top + height + 44f, paint2)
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
    canvas.drawRoundRect(window, 14f, 14f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = ColorUtils.blendARGB(colours.panel, android.graphics.Color.BLACK, 0.35f) })
    canvas.drawRoundRect(window, 14f, 14f, Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 2f; color = colours.dim })
    val divider = Paint().apply { color = colours.line; strokeWidth = 2f }
    for (index in 1 until digits.length) {
        canvas.drawLine(left + index * digitWidth, top, left + index * digitWidth, top + height, divider)
    }
    val digitPaint = paints.mono(height * 0.64f).apply { textAlign = Paint.Align.CENTER }
    digits.forEachIndexed { index, digit ->
        digitPaint.color = if (index < firstSignificant) colours.dim else colours.accent
        val baseline = top + height / 2f - (digitPaint.descent() + digitPaint.ascent()) / 2f
        canvas.drawText(digit.toString(), left + index * digitWidth + digitWidth / 2f, baseline, digitPaint)
    }
    return width
}

// One piece of art filling [area], or four as a two-by-two grid.
private fun drawArt(canvas: Canvas, art: List<CardArt>, pictures: Map<String, Bitmap?>, area: RectF, tape: Drawable?, colours: CardColours) {
    if (art.size < 4) {
        drawCropped(canvas, tape, pictures[art.first().key], area, 32f, colours)
        return
    }
    val gap = 12f
    val width = (area.width() - gap) / 2f
    val height = (area.height() - gap) / 2f
    art.take(4).forEachIndexed { index, piece ->
        val x = area.left + (index % 2) * (width + gap)
        val y = area.top + (index / 2) * (height + gap)
        drawCropped(canvas, tape, pictures[piece.key], RectF(x, y, x + width, y + height), 24f, colours)
    }
}

private fun drawPicture(canvas: Canvas, tape: Drawable?, bitmap: Bitmap?, left: Float, top: Float, size: Float, round: Boolean, colours: CardColours) =
    drawCropped(canvas, tape, bitmap, RectF(left, top, left + size, top + size), if (round) size / 2f else 10f, colours)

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

/**
 * The share screen every card uses: the cards to swipe between, story or square, plays or minutes where the cards
 * rank, rows hidden by tapping them, each card's song playing, and where to send or save it.
 * [cardsFor] gives the cards ranked by minutes or by plays.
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

    ShareSheet(title = title, onDismiss = onDismiss) {
        Spacer(Modifier.height(8.dp))
        var drawn by remember { mutableStateOf<Map<Int, Pair<Bitmap, List<RowHit>>>>(emptyMap()) }
        HorizontalPager(state = pager, modifier = Modifier.fillMaxWidth()) { page ->
            val card = cards[page]
            val drawing by produceState<Pair<Bitmap, List<RowHit>>?>(null, card, size, pictures, hidden) {
                value = withContext(Dispatchers.Default) { drawRecordCard(context, card, size, pictures, hidden) }
            }
            SideEffect { drawing?.let { if (drawn[page] !== it) drawn = drawn + (page to it) } }
            Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxWidth()) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .fillMaxWidth(if (size == CardSize.STORY) 0.62f else 0.9f)
                        .aspectRatio(size.width.toFloat() / size.height)
                        .clip(RoundedCornerShape(16.dp))
                        .background(MaterialTheme.colorScheme.surfaceContainerLow)
                ) {
                    val shown = drawing
                    if (shown == null) {
                        CircularProgressIndicator(color = MaterialTheme.colorScheme.tertiary, modifier = Modifier.size(32.dp))
                    } else {
                        Image(
                            bitmap = shown.first.asImageBitmap(),
                            contentDescription = null,
                            modifier = Modifier.fillMaxSize().pointerInput(shown) {
                                // A tap on a row hides it, and the next one moves up.
                                detectTapGestures { offset ->
                                    val x = offset.x / this.size.width * shown.first.width
                                    val y = offset.y / this.size.height * shown.first.height
                                    shown.second.firstOrNull { x in it.left..it.right && y in it.top..it.bottom }?.let { hidden = hidden + it.key }
                                }
                            }
                        )
                    }
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        Row(
            modifier = Modifier.fillMaxWidth().height(40.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            if (hidden.isEmpty()) {
                Text(stringResource(AppR.string.share_card_hide_hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else {
                Text(
                    pluralStringResource(AppR.plurals.share_card_hidden, hidden.size, hidden.size),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.size(12.dp))
                Text(
                    stringResource(AppR.string.queue_undo),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.tertiary,
                    modifier = Modifier.padding(8.dp).pointerInput(Unit) { detectTapGestures { hidden = emptySet() } }
                )
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            ChoiceChips(
                listOf(stringResource(AppR.string.share_card_story), stringResource(AppR.string.share_card_square)),
                selected = size.ordinal,
                onSelect = { size = CardSize.entries[it] }
            )
            if (rankable) {
                Spacer(Modifier.size(8.dp))
                ChoiceChips(
                    listOf(stringResource(AppR.string.stats_rank_plays), stringResource(AppR.string.stats_rank_minutes)),
                    selected = if (byMinutes) 1 else 0,
                    onSelect = { byMinutes = it == 1 }
                )
            }
            Spacer(Modifier.weight(1f))
            PressDepthIconButton(
                iconRes = if (muted.value) R.drawable.lucide_ic_volume_x else R.drawable.lucide_ic_volume_2,
                contentDescription = stringResource(if (muted.value) AppR.string.share_card_unmute else AppR.string.share_card_mute),
                onClick = { muted.value = !muted.value }
            )
        }
        Spacer(Modifier.height(16.dp))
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
                iconTint = MaterialTheme.colorScheme.onSurface,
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
