package `in`.caffeinelabs.cassettecat.ui.screens.stats

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.media.Image
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import androidx.core.content.ContextCompat
import androidx.core.graphics.createBitmap
import com.composables.icons.lucide.R
import java.io.File
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

private const val FPS = 30

// A card stays this long after it's come to rest, and at least this long in all; the next fades in over the last.
private const val HOLD_SECONDS = 2f
private const val LEAST_SECONDS = 3.5f
private const val FADE_SECONDS = 0.3f

/**
 * [cards] as a silent video of the story, a card at a time with its parts moving as they do on screen, written to an MP4
 * in the app's cache. [onProgress] hears how far it's got, from 0 to 1. Null when this phone's encoder can't make it.
 */
internal suspend fun writeRecordVideo(
    context: Context,
    cards: List<RecordCard>,
    pictures: Map<String, Bitmap?>,
    onProgress: (Float) -> Unit
): File? = withContext(Dispatchers.Default) {
    // Only the latest video is kept; one already shared has been copied by the app it went to.
    val folder = File(context.cacheDir, "shared_video").apply { mkdirs() }
    folder.listFiles()?.forEach { it.delete() }
    val file = File(folder, "rewind_${System.currentTimeMillis()}.mp4")
    val tape = ContextCompat.getDrawable(context, R.drawable.lucide_ic_cassette_tape)?.mutate()

    val format = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, CARD_WIDTH, CARD_HEIGHT).apply {
        setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible)
        setInteger(MediaFormat.KEY_BIT_RATE, 8_000_000)
        setInteger(MediaFormat.KEY_FRAME_RATE, FPS)
        setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
    }
    val codec = try {
        MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
    } catch (e: IOException) {
        return@withContext null
    }
    val muxer = try {
        MediaMuxer(file.path, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
    } catch (e: IOException) {
        codec.release()
        return@withContext null
    }
    var track = -1
    val info = MediaCodec.BufferInfo()

    // Moves what the encoder has made into the file; at the end, waits for the last of it.
    fun drain(ending: Boolean) {
        while (true) {
            val index = codec.dequeueOutputBuffer(info, if (ending) 10_000 else 0)
            when {
                index == MediaCodec.INFO_TRY_AGAIN_LATER -> if (!ending) return
                index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                    track = muxer.addTrack(codec.outputFormat)
                    muxer.start()
                }
                index >= 0 -> {
                    val data = codec.getOutputBuffer(index)
                    val config = info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0
                    if (!config && info.size > 0 && track >= 0 && data != null) muxer.writeSampleData(track, data, info)
                    codec.releaseOutputBuffer(index, false)
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) return
                }
            }
        }
    }

    val pixels = IntArray(CARD_WIDTH * CARD_HEIGHT)
    // A frame into the encoder at [timeUs], or with none, the end of the video.
    fun queue(frame: Bitmap?, timeUs: Long) {
        var index = codec.dequeueInputBuffer(10_000)
        while (index < 0) {
            drain(ending = false)
            index = codec.dequeueInputBuffer(10_000)
        }
        if (frame == null) {
            codec.queueInputBuffer(index, 0, 0, timeUs, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
            return
        }
        val image = codec.getInputImage(index) ?: throw IOException("The encoder gave no picture to fill")
        frame.getPixels(pixels, 0, CARD_WIDTH, 0, 0, CARD_WIDTH, CARD_HEIGHT)
        writeYuv(image, pixels)
        codec.queueInputBuffer(index, 0, CARD_WIDTH * CARD_HEIGHT * 3 / 2, timeUs, 0)
    }

    var written = false
    try {
        codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        codec.start()
        val frame = createBitmap(CARD_WIDTH, CARD_HEIGHT)
        val canvas = Canvas(frame)
        // The last card's final frame, which the next fades in over.
        val previous = createBitmap(CARD_WIDTH, CARD_HEIGHT)
        val fade = Paint(Paint.FILTER_BITMAP_FLAG)
        var timeUs = 0L
        cards.forEachIndexed { cardIndex, card ->
            var parts: LiveCard? = null
            val base = drawRecordCard(context, card, pictures, live = { parts = it })
            val scene = parts?.let { LiveScene(card, pictures, it, tape) }
            val seconds = maxOf((scene?.restsAt ?: 0f) + HOLD_SECONDS, LEAST_SECONDS)
            val frames = (seconds * FPS).toInt()
            for (at in 0 until frames) {
                ensureActive()
                val time = at.toFloat() / FPS
                canvas.drawBitmap(base, 0f, 0f, null)
                scene?.draw(canvas, time)
                if (cardIndex > 0 && time < FADE_SECONDS) {
                    fade.alpha = ((1f - time / FADE_SECONDS) * 255).toInt()
                    canvas.drawBitmap(previous, 0f, 0f, fade)
                }
                queue(frame, timeUs)
                timeUs += 1_000_000L / FPS
                drain(ending = false)
                onProgress((cardIndex + (at + 1f) / frames) / cards.size)
            }
            Canvas(previous).drawBitmap(frame, 0f, 0f, null)
            base.recycle()
        }
        queue(null, timeUs)
        drain(ending = true)
        written = true
    } catch (e: IOException) {
        written = false
    } catch (e: IllegalStateException) {
        // Includes MediaCodec.CodecException, when this phone's encoder won't take the size or the colours.
        written = false
    } finally {
        runCatching { codec.stop() }
        codec.release()
        if (track >= 0) runCatching { muxer.stop() }
        muxer.release()
        if (!written) file.delete()
    }
    file.takeIf { written }
}

// The frame's colours into the encoder's picture as YUV 4:2:0, in the limited range video players expect.
private fun writeYuv(image: Image, argb: IntArray) {
    val (yPlane, uPlane, vPlane) = image.planes
    val y = yPlane.buffer
    for (row in 0 until CARD_HEIGHT) {
        val from = row * CARD_WIDTH
        val to = row * yPlane.rowStride
        for (column in 0 until CARD_WIDTH) {
            val colour = argb[from + column]
            val r = colour shr 16 and 0xff
            val g = colour shr 8 and 0xff
            val b = colour and 0xff
            y.put(to + column * yPlane.pixelStride, (((66 * r + 129 * g + 25 * b + 128) shr 8) + 16).toByte())
        }
    }
    val u = uPlane.buffer
    val v = vPlane.buffer
    for (row in 0 until CARD_HEIGHT / 2) {
        for (column in 0 until CARD_WIDTH / 2) {
            val colour = argb[row * 2 * CARD_WIDTH + column * 2]
            val r = colour shr 16 and 0xff
            val g = colour shr 8 and 0xff
            val b = colour and 0xff
            u.put(row * uPlane.rowStride + column * uPlane.pixelStride, (((-38 * r - 74 * g + 112 * b + 128) shr 8) + 128).toByte())
            v.put(row * vPlane.rowStride + column * vPlane.pixelStride, (((112 * r - 94 * g - 18 * b + 128) shr 8) + 128).toByte())
        }
    }
}
