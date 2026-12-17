@file:Suppress("DEPRECATION")
package `in`.caffeinelabs.cassettecat.data.playback

import android.media.audiofx.AudioEffect
import android.media.audiofx.BassBoost
import android.media.audiofx.LoudnessEnhancer
import android.media.audiofx.Virtualizer
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

object EqualizerController {
    // 0 until attached. An effect made on session 0 would apply to every app's audio, so none is made before then.
    private var sessionId: Int = 0
    private var bassBoost: BassBoost? = null
    private var virtualizer: Virtualizer? = null
    private var loudnessEnhancer: LoudnessEnhancer? = null

    private val _isBassBoostSupported = MutableStateFlow(false)
    val isBassBoostSupported: StateFlow<Boolean> = _isBassBoostSupported.asStateFlow()

    private val _isVirtualizerSupported = MutableStateFlow(false)
    val isVirtualizerSupported: StateFlow<Boolean> = _isVirtualizerSupported.asStateFlow()

    private val _isLoudnessEnhancerSupported = MutableStateFlow(false)
    val isLoudnessEnhancerSupported: StateFlow<Boolean> = _isLoudnessEnhancerSupported.asStateFlow()

    fun attach(audioSessionId: Int, bassBoostActive: Boolean, virtualizerActive: Boolean, loudnessActive: Boolean) {
        runCatching {
            release()
            sessionId = audioSessionId
            loudnessOn = loudnessActive

            val availableTypes = runCatching {
                AudioEffect.queryEffects()?.map { it.type }?.toSet()
            }.getOrNull() ?: emptySet()

            if (availableTypes.isEmpty() || availableTypes.contains(AudioEffect.EFFECT_TYPE_BASS_BOOST)) {
                val bb = runCatching { BassBoost(0, audioSessionId) }.getOrNull()
                _isBassBoostSupported.value = bb?.strengthSupported ?: false
                bassBoost = if (bassBoostActive) bb else { runCatching { bb?.release() }; null }
            }

            if (availableTypes.isEmpty() || availableTypes.contains(AudioEffect.EFFECT_TYPE_VIRTUALIZER)) {
                val virt = runCatching { Virtualizer(0, audioSessionId) }.getOrNull()
                _isVirtualizerSupported.value = virt?.strengthSupported ?: false
                virtualizer = if (virtualizerActive) virt else { runCatching { virt?.release() }; null }
            }

            if (availableTypes.isEmpty() || availableTypes.contains(AudioEffect.EFFECT_TYPE_LOUDNESS_ENHANCER)) {
                val le = runCatching { LoudnessEnhancer(audioSessionId) }.getOrNull()
                _isLoudnessEnhancerSupported.value = le != null
                loudnessEnhancer = if (loudnessActive) le else { runCatching { le?.release() }; null }
            }
        }.onFailure {
            _isBassBoostSupported.value = false
            _isVirtualizerSupported.value = false
            _isLoudnessEnhancerSupported.value = false
        }
    }

    private var masterEnabled = true
    private var loudnessOn = false

    fun setMasterEnabled(enabled: Boolean) {
        masterEnabled = enabled
        // Each on its own, so one the phone refuses doesn't leave the others as they were.
        runCatching { bassBoost?.let { it.enabled = enabled && it.roundedStrength > 0 } }
        runCatching { virtualizer?.let { it.enabled = enabled && it.roundedStrength > 0 } }
        runCatching { loudnessEnhancer?.enabled = enabled && loudnessOn }
    }

    fun setBassBoostStrength(strength: Int) {
        val bb = bassBoost ?: if (sessionId > 0 && strength > 0 && _isBassBoostSupported.value) {
            runCatching { BassBoost(0, sessionId) }.getOrNull()?.also { bassBoost = it }
        } else null
        bb?.let {
            runCatching {
                it.enabled = masterEnabled && strength > 0
                it.setStrength(strength.coerceIn(0, 1000).toShort())
            }
        }
    }

    fun setVirtualizerStrength(strength: Int) {
        val virt = virtualizer ?: if (sessionId > 0 && strength > 0 && _isVirtualizerSupported.value) {
            runCatching { Virtualizer(0, sessionId) }.getOrNull()?.also { virtualizer = it }
        } else null
        virt?.let {
            runCatching {
                it.enabled = masterEnabled && strength > 0
                it.setStrength(strength.coerceIn(0, 1000).toShort())
            }
        }
    }

    fun setLoudnessNormalization(enabled: Boolean) {
        loudnessOn = enabled
        val le = loudnessEnhancer ?: if (sessionId > 0 && enabled) {
            runCatching { LoudnessEnhancer(sessionId) }.getOrNull()?.also { loudnessEnhancer = it }
        } else null
        le?.let {
            runCatching {
                it.enabled = masterEnabled && enabled
                it.setTargetGain(if (enabled) 600 else 0)
            }
        }
    }

    fun release() {
        runCatching { bassBoost?.release() }
        runCatching { virtualizer?.release() }
        runCatching { loudnessEnhancer?.release() }
        bassBoost = null
        virtualizer = null
        loudnessEnhancer = null
        sessionId = 0
        masterEnabled = true
        _isBassBoostSupported.value = false
        _isVirtualizerSupported.value = false
        _isLoudnessEnhancerSupported.value = false
    }
}
