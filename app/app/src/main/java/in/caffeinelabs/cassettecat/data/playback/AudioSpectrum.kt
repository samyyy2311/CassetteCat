@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package `in`.caffeinelabs.cassettecat.data.playback

import android.os.SystemClock
import androidx.media3.common.C
import androidx.media3.exoplayer.audio.TeeAudioProcessor
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.log10
import kotlin.math.log2
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

const val SPECTRUM_BANDS = 32
private const val WINDOW = 2048
private const val LOW_HZ = 40.0
private const val HIGH_HZ = 16_000.0
private const val MIN_UPDATE_MS = 33L
private const val FALL = 0.82f

// The same bands and levels as the desktop app's visualizer, so both look alike on the same song.
internal fun spectrumBands(samples: FloatArray, sampleRate: Int): FloatArray {
    val n = samples.size
    val re = DoubleArray(n)
    val im = DoubleArray(n)
    var windowSum = 0.0
    for (i in 0 until n) {
        val hann = 0.5 - 0.5 * cos(2 * PI * i / (n - 1))
        windowSum += hann
        re[i] = samples[i] * hann
    }
    fft(re, im)
    val binHz = sampleRate.toDouble() / n
    return FloatArray(SPECTRUM_BANDS) { band ->
        val from = LOW_HZ * (HIGH_HZ / LOW_HZ).pow(band.toDouble() / SPECTRUM_BANDS)
        val to = LOW_HZ * (HIGH_HZ / LOW_HZ).pow((band + 1.0) / SPECTRUM_BANDS)
        // The lowest bands are narrower than one bin, so each band looks at least at the bin it starts in. At high
        // sample rates a bin is wider than the lowest band's start, which would land on bin 0, the steady offset.
        val first = (from / binHz).toInt().coerceAtLeast(1)
        val last = max(first, (to / binHz).toInt() - 1).coerceAtMost(n / 2)
        var peak = 0.0
        for (k in first..last) peak = max(peak, sqrt(re[k] * re[k] + im[k] * im[k]))
        val db = 20 * log10(2 * peak / windowSum + 1e-12) + 3 * log2(sqrt(from * to) / 1000)
        ((db + 60) / 60).toFloat().coerceIn(0f, 1f)
    }
}

private fun fft(re: DoubleArray, im: DoubleArray) {
    val n = re.size
    var j = 0
    for (i in 1 until n) {
        var bit = n shr 1
        while (j and bit != 0) {
            j = j xor bit
            bit = bit shr 1
        }
        j = j xor bit
        if (i < j) {
            re[i] = re[j].also { re[j] = re[i] }
            im[i] = im[j].also { im[j] = im[i] }
        }
    }
    val cosines = DoubleArray(n / 2) { cos(-2 * PI * it / n) }
    val sines = DoubleArray(n / 2) { sin(-2 * PI * it / n) }
    var size = 2
    while (size <= n) {
        val stride = n / size
        for (start in 0 until n step size) {
            for (k in 0 until size / 2) {
                val wr = cosines[k * stride]
                val wi = sines[k * stride]
                val a = start + k
                val b = a + size / 2
                val tr = re[b] * wr - im[b] * wi
                val ti = re[b] * wi + im[b] * wr
                re[b] = re[a] - tr
                im[b] = im[a] - ti
                re[a] += tr
                im[a] += ti
            }
        }
        size = size shl 1
    }
}

/** Reads the decoded audio on its way to the speaker, so the visualizer needs no microphone access. */
object AudioSpectrum : TeeAudioProcessor.AudioBufferSink {
    private val levels = MutableStateFlow(FloatArray(SPECTRUM_BANDS))
    val bars: StateFlow<FloatArray> = levels

    // Only analysed while the bars are on screen; otherwise each buffer is passed on untouched.
    @Volatile
    var listening = false
        set(value) {
            if (value && !field) restart = true
            // With the audio thread's update, so a frame it worked out just before can't put the bars back.
            synchronized(this) {
                field = value
                if (!value) levels.value = FloatArray(SPECTRUM_BANDS)
            }
        }

    // Cleared on the audio thread, so bars shown again wait for a whole window of new audio.
    @Volatile
    private var restart = false

    private val recent = FloatArray(WINDOW)
    private var written = 0
    private var sampleRate = 0
    private var channels = 0
    private var encoding = C.ENCODING_INVALID
    private var lastUpdateMs = 0L

    override fun flush(sampleRateHz: Int, channelCount: Int, encoding: Int) {
        sampleRate = sampleRateHz
        channels = channelCount
        this.encoding = encoding
        written = 0
    }

    override fun handleBuffer(buffer: ByteBuffer) {
        if (!listening || channels == 0) return
        if (restart) {
            restart = false
            written = 0
        }
        val data = buffer.duplicate().order(ByteOrder.nativeOrder())
        when (encoding) {
            C.ENCODING_PCM_16BIT -> while (data.remaining() >= 2 * channels) {
                var sum = 0f
                repeat(channels) { sum += data.short / 32768f }
                add(sum / channels)
            }
            C.ENCODING_PCM_FLOAT -> while (data.remaining() >= 4 * channels) {
                var sum = 0f
                repeat(channels) { sum += data.float }
                add(sum / channels)
            }
            else -> return
        }
        val now = SystemClock.elapsedRealtime()
        if (written < WINDOW || now - lastUpdateMs < MIN_UPDATE_MS) return
        lastUpdateMs = now
        val start = written % WINDOW
        val window = FloatArray(WINDOW) { recent[(start + it) % WINDOW] }
        val fresh = spectrumBands(window, sampleRate)
        synchronized(this) {
            val shown = levels.value
            if (listening) levels.value = FloatArray(SPECTRUM_BANDS) { max(fresh[it], shown[it] * FALL) }
        }
    }

    private fun add(sample: Float) {
        recent[written % WINDOW] = sample
        written++
        if (written == 2 * WINDOW) written = WINDOW
    }
}
