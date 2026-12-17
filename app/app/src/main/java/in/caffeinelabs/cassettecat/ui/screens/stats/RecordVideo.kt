package `in`.caffeinelabs.cassettecat.ui.screens.stats

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import android.view.Surface
import androidx.core.content.ContextCompat
import com.composables.icons.lucide.R
import java.io.File
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

private const val FPS = 30

private const val HOLD_SECONDS = 2f
private const val LEAST_SECONDS = 3.5f
private const val FADE_SECONDS = 0.3f

private class VideoCard(val base: Bitmap, val scene: LiveScene?, val seconds: Float) {
    fun draw(canvas: Canvas, time: Float) {
        canvas.drawBitmap(base, 0f, 0f, null)
        scene?.draw(canvas, time)
    }
}

// Returns null when this phone's encoder can't make the video.
internal suspend fun writeRecordVideo(
    context: Context,
    cards: List<RecordCard>,
    pictures: Map<String, Bitmap?>,
    onProgress: (Float) -> Unit
): File? = withContext(Dispatchers.Default) {
    // Keeps the previous one, which an app it was just shared to may still be reading.
    val folder = File(context.cacheDir, "shared_video").apply { mkdirs() }
    folder.listFiles()?.sortedByDescending { it.lastModified() }?.drop(1)?.forEach { it.delete() }
    val file = File(folder, "rewind_${System.currentTimeMillis()}.mp4")
    val tape = ContextCompat.getDrawable(context, R.drawable.lucide_ic_cassette_tape)?.mutate()

    val format = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, CARD_WIDTH, CARD_HEIGHT).apply {
        setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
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
    var framesOut = 0L
    val info = MediaCodec.BufferInfo()

    // Surface frames are stamped with when they were drawn, so each is timed by its place in the video instead.
    fun drain(ending: Boolean) {
        var waits = 0
        while (true) {
            ensureActive()
            val index = codec.dequeueOutputBuffer(info, if (ending) 10_000 else 0)
            when {
                index == MediaCodec.INFO_TRY_AGAIN_LATER -> {
                    if (!ending) return
                    // Ten seconds with nothing back: the encoder is stuck.
                    check(++waits < 1_000) { "The encoder never finished" }
                }
                index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                    track = muxer.addTrack(codec.outputFormat)
                    muxer.start()
                }
                index >= 0 -> {
                    waits = 0
                    val data = codec.getOutputBuffer(index)
                    val config = info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0
                    if (!config && info.size > 0 && track >= 0 && data != null) {
                        info.presentationTimeUs = framesOut++ * 1_000_000L / FPS
                        muxer.writeSampleData(track, data, info)
                    }
                    codec.releaseOutputBuffer(index, false)
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) return
                }
            }
        }
    }

    var written = false
    var previous: VideoCard? = null
    var surface: Surface? = null
    try {
        codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        val input = codec.createInputSurface().also { surface = it }
        codec.start()
        cards.forEachIndexed { cardIndex, card ->
            var parts: LiveCard? = null
            val base = drawRecordCard(context, card, pictures, live = { parts = it })
            val scene = parts?.let { LiveScene(card, pictures, it, tape) }
            val current = VideoCard(base, scene, maxOf((scene?.restsAt ?: 0f) + HOLD_SECONDS, LEAST_SECONDS))
            val frames = (current.seconds * FPS).toInt()
            for (at in 0 until frames) {
                ensureActive()
                val time = at.toFloat() / FPS
                val canvas = input.lockHardwareCanvas()
                try {
                    current.draw(canvas, time)
                    val last = previous
                    if (last != null && time < FADE_SECONDS) {
                        canvas.saveLayerAlpha(null, ((1f - time / FADE_SECONDS) * 255).toInt())
                        last.draw(canvas, last.seconds)
                        canvas.restore()
                    }
                } finally {
                    input.unlockCanvasAndPost(canvas)
                }
                drain(ending = false)
                onProgress((cardIndex + (at + 1f) / frames) / cards.size)
            }
            previous?.base?.recycle()
            previous = current
        }
        codec.signalEndOfInputStream()
        drain(ending = true)
        muxer.stop()
        track = -1
        written = true
    } catch (e: CancellationException) {
        throw e
    } catch (e: IOException) {
        written = false
    } catch (e: IllegalStateException) {
        // Includes MediaCodec.CodecException, when this phone's encoder won't take the size.
        written = false
    } catch (e: IllegalArgumentException) {
        // Some encoders reject the format this way instead.
        written = false
    } finally {
        previous?.base?.recycle()
        surface?.release()
        runCatching { codec.stop() }
        codec.release()
        if (track >= 0) runCatching { muxer.stop() }
        muxer.release()
        if (!written) file.delete()
    }
    file.takeIf { written }
}
