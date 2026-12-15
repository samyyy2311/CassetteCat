@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
package `in`.caffeinelabs.cassettecat.data.playback

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt
import kotlinx.serialization.Serializable

val EQ_BAND_HZ = listOf(31, 62, 125, 250, 500, 1000, 2000, 4000, 8000, 16000)

// An octave wide, the same as the desktop's sliders.
const val EQ_BAND_Q = 1.41f

enum class EqFilterType { PEAK, LOW_SHELF, HIGH_SHELF }

@Serializable
data class EqFilter(val type: EqFilterType, val hz: Float, val gainDb: Float, val q: Float)

data class EqualizerCurve(val enabled: Boolean, val filters: List<EqFilter>, val preampDb: Float)

object EqualizerEngine {
    @Volatile
    var curve = EqualizerCurve(enabled = false, filters = emptyList(), preampDb = 0f)
}

/** RBJ cookbook coefficients, normalised so a0 is 1: b0, b1, b2, a1, a2. */
internal fun biquadFor(filter: EqFilter, sampleRate: Int): DoubleArray {
    val highest = sampleRate / 2.0 - 1000
    // Audio at a low sample rate holds nothing that high, so a filter there isn't moved down onto sounds it wasn't set
    // for: a peak or high shelf is left out, and a low shelf, which covers everything below it, becomes its gain.
    if (filter.hz > highest) {
        val gain = if (filter.type == EqFilterType.LOW_SHELF) 10.0.pow(filter.gainDb / 20.0) else 1.0
        return doubleArrayOf(gain, 0.0, 0.0, 0.0, 0.0)
    }
    val a = 10.0.pow(filter.gainDb / 40.0)
    val w = 2 * PI * filter.hz.toDouble().coerceIn(10.0, highest) / sampleRate
    val cosW = cos(w)
    val alpha = sin(w) / (2 * filter.q)
    val c = when (filter.type) {
        EqFilterType.PEAK -> doubleArrayOf(1 + alpha * a, -2 * cosW, 1 - alpha * a, 1 + alpha / a, -2 * cosW, 1 - alpha / a)
        EqFilterType.LOW_SHELF, EqFilterType.HIGH_SHELF -> {
            val shelf = 2 * sqrt(a) * alpha
            val sign = if (filter.type == EqFilterType.LOW_SHELF) 1 else -1
            doubleArrayOf(
                a * ((a + 1) - sign * (a - 1) * cosW + shelf),
                sign * 2 * a * ((a - 1) - sign * (a + 1) * cosW),
                a * ((a + 1) - sign * (a - 1) * cosW - shelf),
                (a + 1) + sign * (a - 1) * cosW + shelf,
                -sign * 2 * ((a - 1) + sign * (a + 1) * cosW),
                (a + 1) + sign * (a - 1) * cosW - shelf
            )
        }
    }
    return doubleArrayOf(c[0] / c[3], c[1] / c[3], c[2] / c[3], c[4] / c[3], c[5] / c[3])
}

/** The combined gain of [filters] at [hz], in dB. */
fun responseDb(filters: List<EqFilter>, hz: Double, sampleRate: Int = 48_000): Double {
    val w = 2 * PI * hz / sampleRate
    // z^-1 and z^-2 on the unit circle.
    val c1 = cos(w); val s1 = -sin(w)
    val c2 = cos(2 * w); val s2 = -sin(2 * w)
    return filters.sumOf { filter ->
        val (b0, b1, b2, a1, a2) = biquadFor(filter, sampleRate).toList()
        val num = hypot(b0 + b1 * c1 + b2 * c2, b1 * s1 + b2 * s2)
        val den = hypot(1 + a1 * c1 + a2 * c2, a1 * s1 + a2 * s2)
        20 * log10(num / den)
    }
}

class EqualizerProcessor : BaseAudioProcessor() {
    private var applied: EqualizerCurve? = null
    private var coefficients = emptyArray<DoubleArray>()
    private var preamp = 1.0
    // Two state values per filter per channel; kept while the same filters change values so moving a slider doesn't
    // click. Coming back on, or a filter added or removed, starts afresh, as old state on another filter pops.
    private var state = DoubleArray(0)

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        if (inputAudioFormat.encoding != C.ENCODING_PCM_16BIT && inputAudioFormat.encoding != C.ENCODING_PCM_FLOAT) {
            throw AudioProcessor.UnhandledAudioFormatException(inputAudioFormat)
        }
        return inputAudioFormat
    }

    override fun onFlush() {
        applied = null
        state = DoubleArray(0)
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val size = inputBuffer.remaining()
        if (size == 0) return
        val output = replaceOutputBuffer(size)
        val curve = EqualizerEngine.curve
        if (!curve.enabled) {
            applied = null
            output.put(inputBuffer).flip()
            return
        }
        if (curve !== applied) prepare(curve)
        val channels = inputAudioFormat.channelCount
        val float = inputAudioFormat.encoding == C.ENCODING_PCM_FLOAT
        val input = inputBuffer.order(ByteOrder.nativeOrder())
        output.order(ByteOrder.nativeOrder())
        var channel = 0
        while (input.hasRemaining()) {
            var x = (if (float) input.float.toDouble() else input.short / 32768.0) * preamp
            for (f in coefficients.indices) {
                val c = coefficients[f]
                val s = (f * channels + channel) * 2
                val y = c[0] * x + state[s]
                state[s] = c[1] * x - c[3] * y + state[s + 1]
                state[s + 1] = c[2] * x - c[4] * y
                x = y
            }
            val clipped = x.coerceIn(-1.0, 1.0)
            if (float) output.putFloat(clipped.toFloat()) else output.putShort((clipped * 32767).toInt().toShort())
            channel = (channel + 1) % channels
        }
        output.flip()
    }

    private fun prepare(curve: EqualizerCurve) {
        coefficients = curve.filters.map { biquadFor(it, inputAudioFormat.sampleRate) }.toTypedArray()
        preamp = 10.0.pow(curve.preampDb / 20.0)
        val channels = inputAudioFormat.channelCount
        val before = applied?.filters
        if (before == null || before.size != curve.filters.size) {
            state = DoubleArray(coefficients.size * channels * 2)
        } else {
            // A filter changed to another type starts afresh, as the old one's state would ring through it. Moving a
            // point keeps its state, so a drag sweeps smoothly rather than clicking on every buffer.
            curve.filters.indices.filter { curve.filters[it].type != before[it].type }.forEach { f ->
                state.fill(0.0, f * channels * 2, (f + 1) * channels * 2)
            }
        }
        applied = curve
    }
}
