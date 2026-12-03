package `in`.caffeinelabs.cassettecat.ui.screens.stats

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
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
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.graphics.createBitmap
import androidx.core.graphics.toColorInt
import com.composables.icons.lucide.R
import `in`.caffeinelabs.cassettecat.R as AppR
import `in`.caffeinelabs.cassettecat.data.library.Song
import `in`.caffeinelabs.cassettecat.ui.components.PressDepthIconButton
import `in`.caffeinelabs.cassettecat.ui.components.loadArtistPicture
import `in`.caffeinelabs.cassettecat.ui.components.loadSongArtwork
import `in`.caffeinelabs.cassettecat.ui.playback.PlaybackViewModel
import `in`.caffeinelabs.cassettecat.ui.screens.nowplaying.ShareActionPill
import `in`.caffeinelabs.cassettecat.ui.screens.nowplaying.ShareImageActions
import `in`.caffeinelabs.cassettecat.ui.screens.nowplaying.ShareSheet
import `in`.caffeinelabs.cassettecat.ui.screens.nowplaying.shareImage
import `in`.caffeinelabs.cassettecat.ui.theme.RecordRed
import `in`.caffeinelabs.cassettecat.ui.util.CanvasTypefaces
import `in`.caffeinelabs.cassettecat.ui.util.loadCanvasTypefaces
import androidx.compose.ui.graphics.toArgb
import androidx.core.content.edit
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import `in`.caffeinelabs.cassettecat.data.playback.streamingDataSourceFactory
import `in`.caffeinelabs.cassettecat.data.streaming.blackoutActive
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * A card to share, drawn like a page of the Listening Record: every card has the same frame, period label, tape
 * counter and footer, and differs only in its [body]. [song] plays while the card is shown in the share screen.
 */
internal data class RecordCard(
    val header: String,
    val counter: Long,
    val unit: String,
    val caption: String,
    val footer: String,
    val body: CardBody,
    val song: Song? = null
)

internal sealed interface CardBody {
    /** Ranked rows under their titles; [RowSection.shown] rows of each, after any the person hid. */
    data class Rows(val sections: List<RowSection>) : CardBody

    /** A meter per value, the largest lit, labelled at the ends and at the largest. */
    data class Meters(val title: String, val values: List<Long>, val labels: List<String>, val note: String?) : CardBody

    /** How far a milestone is along, as a segmented bar. */
    data class Progress(val fraction: Float, val label: String) : CardBody
}

internal data class RowSection(val title: String, val rows: List<CardRow>, val shown: Int, val shownSquare: Int, val round: Boolean = false)

/** A row and what pictures it: a song's artwork, or an artist's photo. */
internal data class CardRow(val title: String, val detail: String?, val value: String?, val song: Song? = null, val artist: String? = null) {
    val key: String get() = "$title\u0000${detail.orEmpty()}"
}

internal enum class CardSize(val width: Int, val height: Int) { STORY(1080, 1920), SQUARE(1080, 1080) }

/** Where a drawn row sits on the card, in its pixels, so a tap on the preview can hide it. */
internal data class RowHit(val key: String, val top: Float, val bottom: Float)

private val CARD_BACKGROUND = "#0B0B0B".toColorInt()
private val CARD_BORDER = "#262422".toColorInt()
private val CARD_GREY = "#8C8A85".toColorInt()
private val CARD_FAINT = "#1E1D1B".toColorInt()
private val CARD_LIT = "#6A6864".toColorInt()
private const val CARD_MARGIN = 80f

// Instagram's story buttons cover the top and bottom of a story, so its content keeps clear of them.
private const val STORY_TOP = 250f
private const val STORY_BOTTOM = 340f

/** Draws [card] at [size], leaving out the rows whose keys are in [hidden]. */
internal fun drawRecordCard(
    context: Context,
    card: RecordCard,
    size: CardSize,
    pictures: Map<String, Bitmap?>,
    hidden: Set<String>
): Pair<Bitmap, List<RowHit>> {
    val bitmap = createBitmap(size.width, size.height)
    val canvas = Canvas(bitmap)
    val type = loadCanvasTypefaces(context)
    val red = RecordRed.toArgb()
    val story = size == CardSize.STORY
    val top = if (story) STORY_TOP else CARD_MARGIN
    val bottom = size.height - if (story) STORY_BOTTOM else CARD_MARGIN
    val right = size.width - CARD_MARGIN

    canvas.drawColor(CARD_BACKGROUND)
    canvas.drawRoundRect(
        RectF(24f, 24f, size.width - 24f, size.height - 24f), 36f, 36f,
        Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 2f; color = CARD_BORDER }
    )

    val mono = { color: Int, textSize: Float -> TextPaint(Paint.ANTI_ALIAS_FLAG).apply { typeface = type.ibmPlexMono; this.color = color; this.textSize = textSize } }
    canvas.drawText(card.header, CARD_MARGIN, top + 34f, mono(red, 34f))

    val counterTop = top + 70f
    val counterWidth = drawTapeCounter(canvas, card.counter, CARD_MARGIN, counterTop, 86f, type.ibmPlexMono)
    canvas.drawText(card.unit, CARD_MARGIN + counterWidth + 18f, counterTop + 110f, mono(red, 34f))
    canvas.drawText(card.caption, CARD_MARGIN, counterTop + 117f + 56f, TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = type.ibmPlexSans; color = CARD_GREY; textSize = 32f
    })

    val bodyTop = counterTop + 117f + 120f
    val footerY = bottom - 10f
    val bodyBottom = footerY - 80f
    val hits = mutableListOf<RowHit>()
    val tape = ContextCompat.getDrawable(context, R.drawable.lucide_ic_cassette_tape)?.mutate()
    when (val body = card.body) {
        is CardBody.Rows -> drawRows(canvas, body, story, bodyTop, bodyBottom, right, type, red, pictures, hidden, tape, hits)
        is CardBody.Meters -> drawMeters(canvas, body, bodyTop, bodyBottom, right, type, red)
        is CardBody.Progress -> drawProgress(canvas, body, bodyTop, right, type, red)
    }

    canvas.drawLine(CARD_MARGIN, footerY - 52f, right, footerY - 52f, Paint().apply { color = CARD_FAINT; strokeWidth = 2f })
    canvas.drawText("CASSETTECAT", CARD_MARGIN, footerY, mono(android.graphics.Color.WHITE, 30f))
    val footerPaint = mono(CARD_GREY, 30f).apply { textAlign = Paint.Align.RIGHT }
    canvas.drawText(card.footer, right, footerY, footerPaint)
    return bitmap to hits
}

private fun drawRows(
    canvas: Canvas,
    body: CardBody.Rows,
    story: Boolean,
    top: Float,
    bottom: Float,
    right: Float,
    type: CanvasTypefaces,
    red: Int,
    pictures: Map<String, Bitmap?>,
    hidden: Set<String>,
    tape: Drawable?,
    hits: MutableList<RowHit>
) {
    val titlePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { typeface = type.ibmPlexMono; color = CARD_GREY; textSize = 28f }
    val rankPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { typeface = type.ibmPlexMono; textSize = 30f }
    val namePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { typeface = type.spaceGroteskMedium; color = android.graphics.Color.WHITE; textSize = 38f }
    val detailPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { typeface = type.ibmPlexSans; color = CARD_GREY; textSize = 28f }
    val valuePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { typeface = type.ibmPlexMono; color = CARD_GREY; textSize = 28f; textAlign = Paint.Align.RIGHT }
    val sections = body.sections.map { section -> section to section.rows.filter { it.key !in hidden }.take(if (story) section.shown else section.shownSquare) }
    val rowCount = sections.sumOf { it.second.size }.coerceAtLeast(1)
    val titleHeight = 64f
    // Rows share what room the card has, up to a comfortable height, so a short list doesn't spread thin.
    val rowHeight = ((bottom - top - titleHeight * sections.size) / rowCount).coerceIn(64f, 104f)
    val thumb = rowHeight * 0.64f
    var y = top
    sections.forEach { (section, rows) ->
        canvas.drawText(section.title, CARD_MARGIN, y + 30f, titlePaint)
        y += titleHeight
        rows.forEachIndexed { index, row ->
            val middle = y + rowHeight / 2f
            rankPaint.color = if (index < 3) red else CARD_GREY
            canvas.drawText("%02d".format(Locale.US, index + 1), CARD_MARGIN, middle + 11f, rankPaint)
            val thumbLeft = CARD_MARGIN + 70f
            drawPosterArt(canvas, tape, pictures[pictureKey(row)], thumbLeft, middle - thumb / 2f, thumb, section.round)
            val textLeft = thumbLeft + thumb + 28f
            val valueWidth = row.value?.let { valuePaint.measureText(it) + 24f } ?: 0f
            val textWidth = right - textLeft - valueWidth
            if (row.detail != null) {
                canvas.drawText(truncateText(namePaint, row.title, textWidth), textLeft, middle - 4f, namePaint)
                canvas.drawText(truncateText(detailPaint, row.detail, textWidth), textLeft, middle + 34f, detailPaint)
            } else {
                canvas.drawText(truncateText(namePaint, row.title, textWidth), textLeft, middle + 13f, namePaint)
            }
            row.value?.let { canvas.drawText(it, right, middle + 10f, valuePaint) }
            hits += RowHit(row.key, y, y + rowHeight)
            y += rowHeight
        }
        y += 16f
    }
}

private const val METER_SEGMENTS = 12

private fun drawMeters(canvas: Canvas, body: CardBody.Meters, top: Float, bottom: Float, right: Float, type: CanvasTypefaces, red: Int) {
    val labelPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { typeface = type.ibmPlexMono; color = CARD_GREY; textSize = 28f }
    canvas.drawText(body.title, CARD_MARGIN, top + 30f, labelPaint)
    val meterTop = top + 64f
    val meterHeight = minOf(bottom - meterTop - 140f, 520f)
    val most = body.values.maxOrNull()?.coerceAtLeast(1L) ?: 1L
    val hot = body.values.indexOf(most).takeIf { body.values.any { it > 0 } } ?: -1
    val gap = 8f
    val width = (right - CARD_MARGIN - gap * (body.values.size - 1)) / body.values.size
    val segmentGap = 6f
    val segment = (meterHeight - segmentGap * (METER_SEGMENTS - 1)) / METER_SEGMENTS
    val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    body.values.forEachIndexed { column, value ->
        val lit = if (value > 0) (value.toFloat() / most * METER_SEGMENTS).toInt().coerceAtLeast(1) else 0
        val left = CARD_MARGIN + column * (width + gap)
        repeat(METER_SEGMENTS) { row ->
            paint.color = when {
                METER_SEGMENTS - row > lit -> CARD_FAINT
                column == hot -> red
                else -> CARD_LIT
            }
            val segmentTop = meterTop + row * (segment + segmentGap)
            canvas.drawRoundRect(RectF(left, segmentTop, left + width, segmentTop + segment), 4f, 4f, paint)
        }
    }
    // The first, the busiest and the last are labelled, so the strip reads at a glance without crowding.
    val labelTop = meterTop + meterHeight + 44f
    setOf(0, hot, body.values.lastIndex).filter { it in body.labels.indices }.forEach { column ->
        val paint2 = TextPaint(labelPaint).apply {
            color = if (column == hot) red else CARD_GREY
            textAlign = when (column) {
                0 -> Paint.Align.LEFT
                body.values.lastIndex -> Paint.Align.RIGHT
                else -> Paint.Align.CENTER
            }
        }
        val x = when (column) {
            0 -> CARD_MARGIN
            body.values.lastIndex -> right
            else -> CARD_MARGIN + column * (width + gap) + width / 2f
        }
        canvas.drawText(body.labels[column], x, labelTop, paint2)
    }
    body.note?.let {
        canvas.drawText(it, CARD_MARGIN, labelTop + 80f, TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = type.ibmPlexSans; color = android.graphics.Color.WHITE; textSize = 34f
        })
    }
}

private fun drawProgress(canvas: Canvas, body: CardBody.Progress, top: Float, right: Float, type: CanvasTypefaces, red: Int) {
    val segments = 20
    val gap = 8f
    val width = (right - CARD_MARGIN - gap * (segments - 1)) / segments
    val lit = (body.fraction.coerceIn(0f, 1f) * segments).toInt()
    val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    repeat(segments) { index ->
        paint.color = if (index < lit) red else CARD_FAINT
        val left = CARD_MARGIN + index * (width + gap)
        canvas.drawRoundRect(RectF(left, top + 40f, left + width, top + 76f), 6f, 6f, paint)
    }
    canvas.drawText(body.label, CARD_MARGIN, top + 150f, TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = type.ibmPlexSans; color = CARD_GREY; textSize = 32f
    })
}

// A number as a tape counter from [left]: one window with a hairline between its digits and the leading zeros dimmed,
// as in the app. Returns the counter's width.
private fun drawTapeCounter(canvas: Canvas, value: Long, left: Float, top: Float, digitWidth: Float, typeface: Typeface): Float {
    val digits = value.toString().padStart(4, '0')
    val firstSignificant = digits.indexOfFirst { it != '0' }.takeIf { it >= 0 } ?: (digits.length - 1)
    val height = digitWidth * 1.36f
    val width = digits.length * digitWidth
    canvas.drawRoundRect(RectF(left, top, left + width, top + height), 14f, 14f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = "#161514".toColorInt() })
    canvas.drawRoundRect(RectF(left, top, left + width, top + height), 14f, 14f, Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeWidth = 2f; color = "#3A3835".toColorInt()
    })
    val divider = Paint().apply { color = "#2C2A28".toColorInt(); strokeWidth = 2f }
    for (index in 1 until digits.length) {
        val x = left + index * digitWidth
        canvas.drawLine(x, top, x, top + height, divider)
    }
    val digitPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        this.typeface = typeface
        textSize = height * 0.64f
        textAlign = Paint.Align.CENTER
    }
    digits.forEachIndexed { index, digit ->
        digitPaint.color = if (index < firstSignificant) "#4A4845".toColorInt() else android.graphics.Color.WHITE
        val baseline = top + height / 2f - (digitPaint.descent() + digitPaint.ascent()) / 2f
        canvas.drawText(digit.toString(), left + index * digitWidth + digitWidth / 2f, baseline, digitPaint)
    }
    return width
}

// Artwork, round or square; the cassette mark on a dark tile stands in when there's none.
private fun drawPosterArt(canvas: Canvas, tapeDrawable: Drawable?, bitmap: Bitmap?, left: Float, top: Float, size: Float, isCircle: Boolean) {
    val rect = RectF(left, top, left + size, top + size)
    val corner = if (isCircle) size / 2f else 10f
    if (bitmap != null) {
        val shader = BitmapShader(bitmap, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
        val scale = size / minOf(bitmap.width, bitmap.height)
        shader.setLocalMatrix(Matrix().apply {
            setScale(scale, scale)
            postTranslate(left - (bitmap.width * scale - size) / 2f, top - (bitmap.height * scale - size) / 2f)
        })
        canvas.drawRoundRect(rect, corner, corner, Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply { this.shader = shader })
    } else {
        canvas.drawRoundRect(rect, corner, corner, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = "#1A1918".toColorInt() })
        tapeDrawable?.let {
            it.setTint(CARD_LIT)
            val icon = size * 0.5f
            it.setBounds((left + (size - icon) / 2).toInt(), (top + (size - icon) / 2).toInt(), (left + (size + icon) / 2).toInt(), (top + (size + icon) / 2).toInt())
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

private fun pictureKey(row: CardRow): String = row.artist?.let { "artist:$it" } ?: row.song?.id?.let { "song:$it" } ?: ""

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

    val rows = remember(cards) { cards.flatMap { (it.body as? CardBody.Rows)?.sections.orEmpty().flatMap { section -> section.rows } } }
    val pictures by produceState(emptyMap<String, Bitmap?>(), rows) {
        value = rows.distinctBy(::pictureKey).associate { row ->
            pictureKey(row) to (row.artist?.let { loadArtistPicture(context, it) } ?: row.song?.let { loadSongArtwork(context, it, thumbnail = true) })
        }
    }
    val muted = CardSoundtrack(shownCard?.song, playback)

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
                                    val y = offset.y / this.size.height * shown.first.height
                                    shown.second.firstOrNull { y in it.top..it.bottom }?.let { hidden = hidden + it.key }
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
                            shareImage(context, current, "$title ${shownCard?.header.orEmpty()}", target)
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
                        saveLauncher.launch("CassetteCat_${shownCard?.header.orEmpty().filter { it.isLetterOrDigit() }}.png")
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
private fun CardSoundtrack(song: Song?, playback: PlaybackViewModel): MutableState<Boolean> {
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
