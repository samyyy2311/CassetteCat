package `in`.caffeinelabs.cassettecat.ui.screens.stats

import `in`.caffeinelabs.cassettecat.ui.screens.nowplaying.ShareSheet
import android.content.Context
import `in`.caffeinelabs.cassettecat.data.stats.MilestoneType
import `in`.caffeinelabs.cassettecat.data.stats.Milestone
import `in`.caffeinelabs.cassettecat.ui.util.CanvasTypefaces
import `in`.caffeinelabs.cassettecat.ui.theme.RecordRed
import androidx.compose.ui.graphics.toArgb
import androidx.compose.runtime.produceState
import android.graphics.Typeface
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.SweepGradient
import android.graphics.drawable.Drawable
import android.text.TextPaint
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.graphics.createBitmap
import androidx.core.graphics.scale
import androidx.core.graphics.toColorInt
import com.composables.icons.lucide.R
import `in`.caffeinelabs.cassettecat.R as AppR
import `in`.caffeinelabs.cassettecat.data.library.Song
import `in`.caffeinelabs.cassettecat.ui.components.loadArtistPicture
import `in`.caffeinelabs.cassettecat.ui.components.loadSongArtwork
import `in`.caffeinelabs.cassettecat.ui.screens.nowplaying.ShareImageActions
import `in`.caffeinelabs.cassettecat.ui.screens.nowplaying.shareImage
import `in`.caffeinelabs.cassettecat.ui.util.loadCanvasTypefaces
import java.text.NumberFormat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class ListeningRecordTheme { ATMOSPHERE, OBSIDIAN }

private const val POSTER_WIDTH = 2160
private const val POSTER_HEIGHT = 2700

// The poster's backdrop: soft colour from the artwork, or a dark card with a thin border.
private fun drawPosterBackground(canvas: Canvas, theme: ListeningRecordTheme, color1: Int, color2: Int) {
    val width = POSTER_WIDTH
    val height = POSTER_HEIGHT
    when (theme) {
        ListeningRecordTheme.ATMOSPHERE -> {
            canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = "#07060A".toColorInt()
            })

            canvas.drawCircle(width * 0.20f, height * 0.10f, 1200f, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = RadialGradient(
                    width * 0.20f, height * 0.10f, 1200f,
                    intArrayOf(color1, android.graphics.Color.TRANSPARENT),
                    floatArrayOf(0f, 1f),
                    Shader.TileMode.CLAMP
                )
            })

            canvas.drawCircle(width * 0.85f, height * 0.20f, 1250f, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = RadialGradient(
                    width * 0.85f, height * 0.20f, 1250f,
                    intArrayOf(color2, android.graphics.Color.TRANSPARENT),
                    floatArrayOf(0f, 1f),
                    Shader.TileMode.CLAMP
                )
            })

            canvas.drawCircle(width * 0.90f, height * 0.65f, 1100f, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = RadialGradient(
                    width * 0.90f, height * 0.65f, 1100f,
                    intArrayOf(color1, android.graphics.Color.TRANSPARENT),
                    floatArrayOf(0f, 1f),
                    Shader.TileMode.CLAMP
                )
            })

            val scrimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = LinearGradient(
                    0f, 0f, 0f, height.toFloat(),
                    intArrayOf(
                        android.graphics.Color.argb(20, 0, 0, 0),
                        android.graphics.Color.argb(100, 5, 4, 8),
                        android.graphics.Color.argb(190, 5, 4, 8)
                    ),
                    floatArrayOf(0f, 0.40f, 1f),
                    Shader.TileMode.CLAMP
                )
            }
            canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), scrimPaint)
        }

        ListeningRecordTheme.OBSIDIAN -> {
            canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = "#0B0A0D".toColorInt()
            })

            val outerBorder = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = "#2E2A27".toColorInt()
                style = Paint.Style.STROKE
                strokeWidth = 6f
            }
            canvas.drawRoundRect(RectF(60f, 60f, width - 60f, height - 60f), 56f, 56f, outerBorder)
        }
    }

}

// The poster's title on the left and the CassetteCat mark on the right.
private fun drawPosterHeader(canvas: Canvas, context: Context, title: String, typefaces: CanvasTypefaces) {
    val headerY = 175f
    val rightMargin = POSTER_WIDTH - 100f
    canvas.drawText(title, 110f, headerY, Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = android.graphics.Color.WHITE
        typeface = typefaces.spaceGroteskBold
        textSize = 72f
    })
    ContextCompat.getDrawable(context, R.drawable.lucide_ic_cassette_tape)?.mutate()?.let { tape ->
        tape.setTint(android.graphics.Color.WHITE)
        tape.setBounds((rightMargin - 360f).toInt(), (headerY - 48f).toInt(), (rightMargin - 300f).toInt(), (headerY + 12f).toInt())
        tape.draw(canvas)
    }
    canvas.drawText("CassetteCat", rightMargin - 280f, headerY, Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = android.graphics.Color.WHITE
        typeface = typefaces.spaceGroteskSemiBold
        textSize = 50f
    })
}

// A number as a tape counter centred on [centerX]: one window with a hairline between its digits and the leading
// zeros dimmed, as in the app. Returns the counter's height.
private fun drawTapeCounter(canvas: Canvas, value: Long, centerX: Float, top: Float, windowWidth: Float, typeface: Typeface, lit: Boolean): Float {
    val digits = value.toString().padStart(5, '0')
    val firstSignificant = digits.indexOfFirst { it != '0' }.takeIf { it >= 0 } ?: (digits.length - 1)
    val windowHeight = windowWidth * 1.36f
    val counterLeft = centerX - digits.length * windowWidth / 2f
    var left = counterLeft
    val windowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = android.graphics.Color.argb(38, 255, 255, 255) }
    val seamPaint = Paint().apply {
        color = android.graphics.Color.argb(110, 0, 0, 0)
        strokeWidth = windowWidth * 0.025f
    }
    val dividerPaint = Paint().apply {
        color = android.graphics.Color.argb(60, 255, 255, 255)
        strokeWidth = windowWidth * 0.025f
    }
    val counterRight = counterLeft + digits.length * windowWidth
    canvas.drawRoundRect(RectF(counterLeft, top, counterRight, top + windowHeight), windowWidth * 0.14f, windowWidth * 0.14f, windowPaint)
    canvas.drawLine(counterLeft, top + windowHeight / 2f, counterRight, top + windowHeight / 2f, seamPaint)
    for (index in 1 until digits.length) {
        val x = counterLeft + index * windowWidth
        canvas.drawLine(x, top, x, top + windowHeight, dividerPaint)
    }
    val digitPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        this.typeface = typeface
        textSize = windowHeight * 0.64f
        textAlign = Paint.Align.CENTER
    }
    digits.forEachIndexed { index, digit ->
        digitPaint.color = when {
            index < firstSignificant -> android.graphics.Color.argb(70, 255, 255, 255)
            lit -> RecordRed.toArgb()
            else -> android.graphics.Color.WHITE
        }
        val baseline = top + windowHeight / 2f - (digitPaint.descent() + digitPaint.ascent()) / 2f
        canvas.drawText(digit.toString(), left + windowWidth / 2f, baseline, digitPaint)
        left += windowWidth
    }
    return windowHeight
}

private fun centredText(color: Int, typeface: Typeface, size: Float) = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
    this.color = color
    this.typeface = typeface
    textSize = size
    textAlign = Paint.Align.CENTER
}

// Artwork with a soft shadow, round or square; the cassette mark stands in when there's none.
private fun drawPosterArt(canvas: Canvas, tapeDrawable: Drawable?, bitmap: Bitmap?, left: Float, top: Float, size: Float, isCircle: Boolean) {
    val rect = RectF(left, top, left + size, top + size)

    canvas.drawRoundRect(
        RectF(left - 12f, top + 12f, left + size + 12f, top + size + 28f),
        if (isCircle) size / 2f else 32f,
        if (isCircle) size / 2f else 32f,
        Paint(Paint.ANTI_ALIAS_FLAG).apply { color = android.graphics.Color.argb(110, 0, 0, 0) }
    )

    if (bitmap != null) {
        val shader = BitmapShader(bitmap, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
        val matrix = Matrix()
        val scale = size / minOf(bitmap.width, bitmap.height)
        val dx = left - (bitmap.width * scale - size) / 2f
        val dy = top - (bitmap.height * scale - size) / 2f
        matrix.setScale(scale, scale)
        matrix.postTranslate(dx, dy)
        shader.setLocalMatrix(matrix)

        val artPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
            this.shader = shader
            isFilterBitmap = true
            isDither = true
        }

        if (isCircle) {
            canvas.drawCircle(left + size / 2f, top + size / 2f, size / 2f, artPaint)
            canvas.drawCircle(left + size / 2f, top + size / 2f, size / 2f, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = android.graphics.Color.argb(60, 255, 255, 255)
                style = Paint.Style.STROKE
                strokeWidth = 3f
            })
        } else {
            canvas.drawRoundRect(rect, 32f, 32f, artPaint)
            canvas.drawRoundRect(rect, 32f, 32f, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = android.graphics.Color.argb(60, 255, 255, 255)
                style = Paint.Style.STROKE
                strokeWidth = 3f
            })
        }
    } else {
        val pPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = "#1E1828".toColorInt() }
        if (isCircle) {
            canvas.drawCircle(left + size / 2f, top + size / 2f, size / 2f, pPaint)
        } else {
            canvas.drawRoundRect(rect, 32f, 32f, pPaint)
        }
        if (tapeDrawable != null) {
            tapeDrawable.setTint(android.graphics.Color.argb(160, 255, 255, 255))
            val iconSize = 160f
            tapeDrawable.setBounds(
                (left + (size - iconSize) / 2).toInt(),
                (top + (size - iconSize) / 2).toInt(),
                (left + (size + iconSize) / 2).toInt(),
                (top + (size + iconSize) / 2).toInt()
            )
            tapeDrawable.draw(canvas)
        }
    }
}

internal fun buildListeningRecordPoster(
    context: Context,
    headerTitle: String,
    heroTitle: String,
    listeningMinutes: Long,
    totalPlays: Int,
    uniqueSongs: Int,
    topArtists: List<ArtistStat>,
    topSongs: List<SongStat>,
    topAlbums: List<AlbumStat> = emptyList(),
    topArtistArtwork: Bitmap? = null,
    topSongArtwork: Bitmap? = null,
    topAlbumArtwork: Bitmap? = null,
    theme: ListeningRecordTheme = ListeningRecordTheme.ATMOSPHERE
): Bitmap {
    val width = POSTER_WIDTH
    val bitmap = createBitmap(POSTER_WIDTH, POSTER_HEIGHT)
    val canvas = Canvas(bitmap)
    val typefaces = loadCanvasTypefaces(context)
    val (spaceGroteskBold, spaceGroteskSemiBold, _, ibmPlexSans) = typefaces
    val tapeDrawable = ContextCompat.getDrawable(context, R.drawable.lucide_ic_cassette_tape)?.mutate()
    val (color1, color2, _) = extractAuroraColors(topSongArtwork)
    drawPosterBackground(canvas, theme, color1, color2)
    drawPosterHeader(canvas, context, headerTitle, typefaces)

    val leftMargin = 110f
    val rightMargin = width - 100f
    val sectionHeaderPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = android.graphics.Color.WHITE
        typeface = spaceGroteskBold
        textSize = 68f
    }
    val rankNumPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = android.graphics.Color.argb(160, 255, 255, 255)
        typeface = spaceGroteskBold
        textSize = 50f
    }
    val itemTitlePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = android.graphics.Color.WHITE
        typeface = spaceGroteskSemiBold
        textSize = 56f
    }
    val itemSubPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = android.graphics.Color.argb(180, 255, 255, 255)
        typeface = ibmPlexSans
        textSize = 44f
    }

    // The period, then its minutes on the tape counter, with plays and songs under it.
    canvas.drawText(heroTitle, width / 2f, 330f, centredText(android.graphics.Color.WHITE, spaceGroteskBold, 96f))
    val counterHeight = drawTapeCounter(canvas, listeningMinutes, width / 2f, 390f, 150f, typefaces.ibmPlexMono, lit = false)
    val numbers = NumberFormat.getIntegerInstance()
    val caption = listOf(
        context.getString(AppR.string.poster_minutes, numbers.format(listeningMinutes)),
        context.resources.getQuantityString(AppR.plurals.stats_plays, totalPlays, totalPlays),
        context.resources.getQuantityString(AppR.plurals.library_songs, uniqueSongs, uniqueSongs)
    ).joinToString("  \u00B7  ")
    canvas.drawText(caption, width / 2f, 390f + counterHeight + 80f, centredText(android.graphics.Color.argb(200, 255, 255, 255), ibmPlexSans, 48f))

    val splitLeftWidth = 1220f
    val rightArtSize = 540f
    val rightArtLeft = rightMargin - rightArtSize

    val art1Top = 760f
    val art2Top = 1360f
    val art3Top = 1960f

    drawPosterArt(canvas, tapeDrawable, topArtistArtwork ?: topSongArtwork, rightArtLeft, art1Top, rightArtSize, isCircle = true)

    drawPosterArt(canvas, tapeDrawable, topSongArtwork, rightArtLeft, art2Top, rightArtSize, isCircle = false)

    drawPosterArt(canvas, tapeDrawable, topAlbumArtwork ?: topSongArtwork, rightArtLeft, art3Top, rightArtSize, isCircle = false)


    val sec1Top = 790f
    canvas.drawText(context.getString(AppR.string.poster_top_artists), leftMargin, sec1Top, sectionHeaderPaint)

    val artistsList = topArtists.take(3)
    val artRowH = 125f
    val artRowStart = sec1Top + 105f

    artistsList.forEachIndexed { i, stat ->
        val y = artRowStart + i * artRowH
        canvas.drawText("${i + 1}", leftMargin, y, rankNumPaint)
        canvas.drawText(
            truncateText(itemTitlePaint, stat.artist, splitLeftWidth - 90f),
            leftMargin + 80f,
            y,
            itemTitlePaint
        )
    }

    val sec2Top = 1390f
    canvas.drawText(context.getString(AppR.string.poster_top_songs), leftMargin, sec2Top, sectionHeaderPaint)

    val songsList = topSongs.take(3)
    val songRowH = 145f
    val songRowStart = sec2Top + 105f

    songsList.forEachIndexed { i, stat ->
        val y = songRowStart + i * songRowH
        canvas.drawText("${i + 1}", leftMargin, y, rankNumPaint)
        canvas.drawText(
            truncateText(itemTitlePaint, stat.song.title, splitLeftWidth - 90f),
            leftMargin + 80f,
            y,
            itemTitlePaint
        )
        canvas.drawText(
            truncateText(itemSubPaint, stat.song.artist, splitLeftWidth - 90f),
            leftMargin + 80f,
            y + 48f,
            itemSubPaint
        )
    }

    val sec3Top = 1990f
    canvas.drawText(context.getString(AppR.string.poster_top_albums), leftMargin, sec3Top, sectionHeaderPaint)

    val albumsList = topAlbums.take(3)
    val albumRowH = 145f
    val albumRowStart = sec3Top + 105f

    if (albumsList.isNotEmpty()) {
        albumsList.forEachIndexed { i, stat ->
            val y = albumRowStart + i * albumRowH
            canvas.drawText("${i + 1}", leftMargin, y, rankNumPaint)
            canvas.drawText(
                truncateText(itemTitlePaint, stat.album, splitLeftWidth - 90f),
                leftMargin + 80f,
                y,
                itemTitlePaint
            )
            canvas.drawText(
                truncateText(itemSubPaint, stat.artSong.artist, splitLeftWidth - 90f),
                leftMargin + 80f,
                y + 48f,
                itemSubPaint
            )
        }
    } else {
        topSongs.drop(3).take(3).forEachIndexed { i, stat ->
            val y = albumRowStart + i * albumRowH
            canvas.drawText("${i + 1}", leftMargin, y, rankNumPaint)
            canvas.drawText(
                truncateText(itemTitlePaint, stat.song.album.ifEmpty { stat.song.title }, splitLeftWidth - 90f),
                leftMargin + 80f,
                y,
                itemTitlePaint
            )
            canvas.drawText(
                truncateText(itemSubPaint, stat.song.artist, splitLeftWidth - 90f),
                leftMargin + 80f,
                y + 48f,
                itemSubPaint
            )
        }
    }

    return bitmap
}

/** A milestone on its own: its total on the tape counter, what it counts and when it was reached. */
// Each a deep tone with a darker one from the same family, so the two never clash, in the spirit of the record's red.
internal fun buildMilestonePoster(
    context: Context,
    headerTitle: String,
    label: String,
    unit: String,
    reachedOn: String,
    threshold: Long,
    artistPhoto: Bitmap?,
    theme: ListeningRecordTheme
): Bitmap {
    val bitmap = createBitmap(POSTER_WIDTH, POSTER_HEIGHT)
    val canvas = Canvas(bitmap)
    val typefaces = loadCanvasTypefaces(context)
    val tier = milestoneTier(threshold)
    val tierColor = tier.color.toArgb()
    fun tierAlpha(alpha: Int) = android.graphics.Color.argb(
        alpha, android.graphics.Color.red(tierColor), android.graphics.Color.green(tierColor), android.graphics.Color.blue(tierColor)
    )
    val centerX = POSTER_WIDTH / 2f
    val centerY = 1130f
    val radius = 700f

    if (theme == ListeningRecordTheme.OBSIDIAN) {
        drawPosterBackground(canvas, theme, tierColor, tierColor)
    } else {
        canvas.drawColor("#0B0A0D".toColorInt())
        canvas.drawCircle(centerX, centerY, 1350f, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = RadialGradient(centerX, centerY, 1350f, intArrayOf(tierAlpha(120), android.graphics.Color.TRANSPARENT), null, Shader.TileMode.CLAMP)
        })
    }
    drawPosterHeader(canvas, context, headerTitle, typefaces)

    canvas.drawCircle(centerX, centerY, radius, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = "#141216".toColorInt() })
    val groove = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2f
        color = android.graphics.Color.argb(20, 255, 255, 255)
    }
    var grooveRadius = 320f
    while (grooveRadius < radius - 24f) {
        canvas.drawCircle(centerX, centerY, grooveRadius, groove)
        grooveRadius += 14f
    }
    // Light catching the grooves on two sides.
    canvas.drawCircle(centerX, centerY, radius, Paint(Paint.ANTI_ALIAS_FLAG).apply {
        shader = SweepGradient(
            centerX, centerY,
            intArrayOf(
                android.graphics.Color.TRANSPARENT, android.graphics.Color.argb(34, 255, 255, 255), android.graphics.Color.TRANSPARENT,
                android.graphics.Color.TRANSPARENT, android.graphics.Color.argb(34, 255, 255, 255), android.graphics.Color.TRANSPARENT
            ),
            floatArrayOf(0.05f, 0.12f, 0.2f, 0.55f, 0.62f, 0.7f)
        )
    })
    canvas.drawCircle(centerX, centerY, radius, Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 6f
        color = tierAlpha(150)
    })
    val labelRadius = 280f
    if (artistPhoto != null) {
        drawPosterArt(canvas, null, artistPhoto, centerX - labelRadius, centerY - labelRadius, labelRadius * 2, isCircle = true)
        canvas.drawCircle(centerX, centerY, labelRadius + 8f, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 16f
            color = tierColor
        })
    } else {
        canvas.drawCircle(centerX, centerY, labelRadius, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = tierColor })
        canvas.drawCircle(centerX, centerY, labelRadius - 40f, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 3f
            color = android.graphics.Color.argb(60, 0, 0, 0)
        })
        canvas.drawText(
            context.getString(tier.nameRes).uppercase(),
            centerX, centerY - 90f,
            centredText(android.graphics.Color.argb(170, 0, 0, 0), typefaces.ibmPlexMono, 48f)
        )
    }
    canvas.drawCircle(centerX, centerY, 22f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = "#0B0A0D".toColorInt() })

    val numbers = NumberFormat.getIntegerInstance()
    val labelPaint = centredText(android.graphics.Color.WHITE, typefaces.spaceGroteskBold, 88f)
    canvas.drawText(truncateText(labelPaint, label, POSTER_WIDTH - 240f), centerX, 2000f, labelPaint)
    canvas.drawText(numbers.format(threshold), centerX, 2210f, centredText(android.graphics.Color.WHITE, typefaces.spaceGroteskBold, 200f))
    canvas.drawText(unit, centerX, 2310f, centredText(android.graphics.Color.argb(210, 255, 255, 255), typefaces.ibmPlexSans, 60f))
    canvas.drawText(
        "${context.getString(tier.nameRes).uppercase()}  \u00B7  $reachedOn",
        centerX, 2420f, centredText(tierColor, typefaces.ibmPlexMono, 48f)
    )
    return bitmap
}

/** One line of a list poster: its rank or month, what it is, and the artwork shown with it. */
internal class PosterEntry(val label: String, val title: String, val detail: String?, val picture: Bitmap? = null)

/** One list on its own, such as a month's top artists or the top song of each month. */
internal fun buildListPoster(
    context: Context,
    headerTitle: String,
    title: String,
    period: String,
    entries: List<PosterEntry>,
    roundPictures: Boolean,
    theme: ListeningRecordTheme
): Bitmap {
    val bitmap = createBitmap(POSTER_WIDTH, POSTER_HEIGHT)
    val canvas = Canvas(bitmap)
    val typefaces = loadCanvasTypefaces(context)
    val tapeDrawable = ContextCompat.getDrawable(context, R.drawable.lucide_ic_cassette_tape)?.mutate()
    val (color1, color2, _) = extractAuroraColors(entries.firstNotNullOfOrNull { it.picture })
    drawPosterBackground(canvas, theme, color1, color2)
    drawPosterHeader(canvas, context, headerTitle, typefaces)

    val left = 110f
    canvas.drawText(title, left, 380f, TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = android.graphics.Color.WHITE
        typeface = typefaces.spaceGroteskBold
        textSize = 112f
    })
    canvas.drawText(period, left, 470f, TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = android.graphics.Color.argb(190, 255, 255, 255)
        typeface = typefaces.ibmPlexMono
        textSize = 56f
    })
    // A row each, sharing the card's height and centred in it: rank or month, the title with its detail under it,
    // and the artwork.
    val listTop = 560f
    val listHeight = POSTER_HEIGHT - listTop - 140f
    val rowHeight = minOf(400f, listHeight / entries.size.coerceAtLeast(1))
    val firstTop = listTop + (listHeight - rowHeight * entries.size) / 2f
    val art = rowHeight - 36f
    val labelPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = RecordRed.toArgb()
        typeface = typefaces.ibmPlexMono
        textSize = rowHeight * 0.3f
    }
    val titlePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = android.graphics.Color.WHITE
        typeface = typefaces.spaceGroteskSemiBold
        textSize = rowHeight * 0.3f
    }
    val detailPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = android.graphics.Color.argb(170, 255, 255, 255)
        typeface = typefaces.ibmPlexSans
        textSize = rowHeight * 0.22f
    }
    val textLeft = left + (entries.maxOfOrNull { labelPaint.measureText(it.label) } ?: 0f) + 50f
    val textWidth = POSTER_WIDTH - textLeft - 110f - art - 40f
    entries.forEachIndexed { index, entry ->
        val top = firstTop + index * rowHeight
        val middle = top + art / 2f
        canvas.drawText(entry.label, left, middle + labelPaint.textSize / 3f, labelPaint)
        canvas.drawText(truncateText(titlePaint, entry.title, textWidth), textLeft, middle - rowHeight * 0.04f, titlePaint)
        entry.detail?.let { canvas.drawText(truncateText(detailPaint, it, textWidth), textLeft, middle + rowHeight * 0.24f, detailPaint) }
        drawPosterArt(canvas, tapeDrawable, entry.picture, POSTER_WIDTH - 110f - art, top, art, roundPictures)
    }
    return bitmap
}

/** A list to share, with the song or artist whose picture goes with each line. */
internal data class ListShareItem(val label: String, val title: String, val detail: String?, val song: Song? = null, val artist: String? = null)

@Composable
internal fun ListShareSheet(
    headerTitle: String,
    title: String,
    period: String,
    items: List<ListShareItem>,
    roundPictures: Boolean,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val entries by produceState(items.map { PosterEntry(it.label, it.title, it.detail) }, items) {
        value = items.map { item ->
            val picture = item.artist?.let { loadArtistPicture(context, it) } ?: item.song?.let { loadSongArtwork(context, it) }
            PosterEntry(item.label, item.title, item.detail, picture)
        }
    }
    PosterShareSheet(title = title, shareText = "$title $period", posterKey = listOf(entries, headerTitle, period), onDismiss = onDismiss) { theme ->
        buildListPoster(context, headerTitle, title, period, entries, roundPictures, theme)
    }
}

/** The share sheet every poster uses: the poster itself as the preview, its look, and where to send it. */
@Composable
private fun PosterShareSheet(
    title: String,
    shareText: String,
    posterKey: Any?,
    onDismiss: () -> Unit,
    build: (ListeningRecordTheme) -> Bitmap
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var selectedTheme by remember { mutableStateOf(ListeningRecordTheme.ATMOSPHERE) }
    var sharing by remember { mutableStateOf(false) }
    val poster by produceState<Bitmap?>(null, selectedTheme, posterKey) {
        value = null
        value = withContext(Dispatchers.Default) { build(selectedTheme) }
    }

    ShareSheet(title = title, onDismiss = onDismiss) {
        Spacer(Modifier.height(16.dp))
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .fillMaxWidth(0.90f)
                .aspectRatio(4f / 5f)
                .clip(RoundedCornerShape(20.dp))
                .background(MaterialTheme.colorScheme.surfaceContainerLow)
        ) {
            val shown = poster
            if (shown != null) {
                Image(bitmap = shown.asImageBitmap(), contentDescription = null, modifier = Modifier.fillMaxSize())
            } else {
                CircularProgressIndicator(color = MaterialTheme.colorScheme.tertiary, modifier = Modifier.size(36.dp))
            }
        }
        Spacer(Modifier.height(20.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically
        ) {
            ListeningRecordTheme.entries.forEach { theme ->
                val isSelected = selectedTheme == theme
                Box(
                    modifier = Modifier
                        .padding(horizontal = 4.dp)
                        .clip(CircleShape)
                        .background(if (isSelected) MaterialTheme.colorScheme.surfaceContainerHighest else MaterialTheme.colorScheme.surfaceContainerLow)
                        .border(
                            if (isSelected) 1.dp else 0.5.dp,
                            if (isSelected) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f),
                            CircleShape
                        )
                        .clickable { selectedTheme = theme }
                        .padding(horizontal = 18.dp, vertical = 8.dp)
                ) {
                    Text(
                        text = when (theme) {
                            ListeningRecordTheme.ATMOSPHERE -> stringResource(AppR.string.stats_theme_atmosphere)
                            ListeningRecordTheme.OBSIDIAN -> stringResource(AppR.string.stats_theme_obsidian)
                        },
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                        color = if (isSelected) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
        Spacer(Modifier.height(24.dp))
        // Ready once the card is drawn, and one share at a time, so a second tap can't open a second chooser.
        val ready = poster != null && !sharing
        Row(
            modifier = Modifier.fillMaxWidth().alpha(if (ready) 1f else 0.4f),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically
        ) {
            ShareImageActions { target ->
                val bitmap = poster
                if (bitmap != null && !sharing) {
                    sharing = true
                    scope.launch {
                        try {
                            shareImage(context, bitmap, shareText, target)
                        } finally {
                            sharing = false
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun ListeningRecordShareSheet(
    sheetTitle: String,
    headerTitle: String,
    heroTitle: String,
    listeningMinutes: Long,
    totalPlays: Int,
    uniqueSongs: Int,
    topArtists: List<ArtistStat>,
    topSongs: List<SongStat>,
    topAlbums: List<AlbumStat> = emptyList(),
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val topSong = topSongs.firstOrNull()?.song
    val topAlbumSong = topAlbums.firstOrNull()?.artSong ?: topSongs.getOrNull(1)?.song
    val topArtistSong = topSongs.firstOrNull { it.song.artist == topArtists.firstOrNull()?.artist }?.song ?: topSong
    val artwork by produceState<Triple<Bitmap?, Bitmap?, Bitmap?>?>(null, topSong?.id, topAlbumSong?.id, topArtistSong?.id) {
        value = Triple(
            topSong?.let { loadSongArtwork(context, it) },
            topAlbumSong?.let { loadSongArtwork(context, it) },
            topArtistSong?.let { loadSongArtwork(context, it) }
        )
    }
    val loaded = artwork
    // Everything drawn on it, so the card is drawn again when the record changes while it's open.
    val posterKey = listOf(loaded, headerTitle, heroTitle, listeningMinutes, totalPlays, uniqueSongs, topArtists, topSongs, topAlbums)
    PosterShareSheet(title = sheetTitle, shareText = "$headerTitle $heroTitle", posterKey = posterKey, onDismiss = onDismiss) { theme ->
        buildListeningRecordPoster(
            context = context,
            headerTitle = headerTitle,
            heroTitle = heroTitle,
            listeningMinutes = listeningMinutes,
            totalPlays = totalPlays,
            uniqueSongs = uniqueSongs,
            topArtists = topArtists,
            topSongs = topSongs,
            topAlbums = topAlbums,
            topArtistArtwork = loaded?.third,
            topSongArtwork = loaded?.first,
            topAlbumArtwork = loaded?.second,
            theme = theme
        )
    }
}

@Composable
internal fun MilestoneShareSheet(milestone: Milestone, headerTitle: String, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val locale = LocalLocale.current.platformLocale
    val minutes = milestone.type == MilestoneType.MINUTES_PLAYED
    val label = milestone.artist ?: stringResource(if (minutes) AppR.string.milestone_listening_time else AppR.string.milestone_tracks_completed)
    val unit = stringResource(if (minutes) AppR.string.milestone_unit_minutes else AppR.string.milestone_unit_plays)
    val date = java.time.format.DateTimeFormatter.ofLocalizedDate(java.time.format.FormatStyle.MEDIUM).withLocale(locale)
        .format(java.time.Instant.ofEpochMilli(milestone.reachedAtMs).atZone(java.time.ZoneId.systemDefault()))
    val reachedOn = stringResource(AppR.string.milestone_reached_on, date)
    val photo by produceState<Bitmap?>(null, milestone.artist) {
        value = milestone.artist?.let { loadArtistPicture(context, it, thumbnail = false) }
    }
    PosterShareSheet(
        title = stringResource(if (milestone.artist != null) AppR.string.stats_share_artist_milestone else AppR.string.stats_share_milestone),
        shareText = label,
        posterKey = milestone to photo,
        onDismiss = onDismiss
    ) { theme ->
        buildMilestonePoster(context, headerTitle, label, unit, reachedOn, milestone.thresholdValue, photo, theme)
    }
}

private fun extractAuroraColors(bitmap: Bitmap?): Triple<Int, Int, Int> {
    if (bitmap == null) {
        return Triple("#FF9F43".toColorInt(), "#00C9A7".toColorInt(), "#FF5252".toColorInt())
    }
    if (bitmap.isRecycled) return Triple("#FF9F43".toColorInt(), "#00C9A7".toColorInt(), "#FF5252".toColorInt())
    val w = bitmap.width
    val h = bitmap.height
    val p1 = bitmap.getPixel((w * 0.25f).toInt().coerceIn(0, w - 1), (h * 0.25f).toInt().coerceIn(0, h - 1))
    val p2 = bitmap.getPixel((w * 0.75f).toInt().coerceIn(0, w - 1), (h * 0.35f).toInt().coerceIn(0, h - 1))
    val p3 = bitmap.getPixel((w * 0.50f).toInt().coerceIn(0, w - 1), (h * 0.80f).toInt().coerceIn(0, h - 1))
    return Triple(boostSaturation(p1, "#FF9F43"), boostSaturation(p2, "#00C9A7"), boostSaturation(p3, "#FF5252"))
}

private fun boostSaturation(argb: Int, fallbackHex: String): Int {
    val r = (argb ushr 16 and 0xFF) / 255f
    val g = (argb ushr 8 and 0xFF) / 255f
    val b = (argb and 0xFF) / 255f

    val hsv = FloatArray(3)
    android.graphics.Color.RGBToHSV((r * 255).toInt(), (g * 255).toInt(), (b * 255).toInt(), hsv)

    if (hsv[1] < 0.20f) {
        return fallbackHex.toColorInt()
    }
    hsv[1] = hsv[1].coerceAtLeast(0.70f)
    hsv[2] = hsv[2].coerceIn(0.75f, 0.98f)

    return android.graphics.Color.HSVToColor(hsv)
}

private fun truncateText(paint: Paint, text: String, maxWidth: Float): String {
    if (paint.measureText(text) <= maxWidth) return text
    var truncated = text
    while (truncated.isNotEmpty() && paint.measureText("$truncated...") > maxWidth) {
        truncated = truncated.dropLast(1)
    }
    return if (truncated.isEmpty()) text else "$truncated..."
}
