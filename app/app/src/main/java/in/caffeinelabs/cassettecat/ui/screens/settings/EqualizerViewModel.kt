package `in`.caffeinelabs.cassettecat.ui.screens.settings

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import `in`.caffeinelabs.cassettecat.data.playback.AutoEqProfile
import `in`.caffeinelabs.cassettecat.data.playback.AutoEqProfiles
import `in`.caffeinelabs.cassettecat.data.playback.CustomEqualizerPreset
import `in`.caffeinelabs.cassettecat.data.playback.EQ_BAND_HZ
import `in`.caffeinelabs.cassettecat.data.playback.EQ_LIMIT_MB
import `in`.caffeinelabs.cassettecat.data.playback.EqPreset
import `in`.caffeinelabs.cassettecat.data.playback.EqualizerController
import `in`.caffeinelabs.cassettecat.data.playback.EqualizerEngine
import `in`.caffeinelabs.cassettecat.data.playback.EqualizerLevels
import `in`.caffeinelabs.cassettecat.data.playback.EqualizerSettingsRepository
import `in`.caffeinelabs.cassettecat.data.playback.curve
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class EqualizerViewModel(app: Application) : AndroidViewModel(app) {
    private val repository = EqualizerSettingsRepository(app)
    private val audioDspScope = CoroutineScope(Dispatchers.Default + SupervisorJob())

    val levels: StateFlow<EqualizerLevels> =
        repository.levels.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), EqualizerLevels())

    val isBassBoostSupported: StateFlow<Boolean> = EqualizerController.isBassBoostSupported
    val isVirtualizerSupported: StateFlow<Boolean> = EqualizerController.isVirtualizerSupported
    val isLoudnessEnhancerSupported: StateFlow<Boolean> = EqualizerController.isLoudnessEnhancerSupported

    fun setMasterEnabled(enabled: Boolean) {
        EqualizerController.setMasterEnabled(enabled)
        EqualizerEngine.curve = levels.value.copy(enabled = enabled).curve()
        viewModelScope.launch { repository.setEnabled(enabled) }
    }

    // While a slider moves only the sound changes; the setting is saved once it's let go.
    fun setBandLevelLive(band: Int, levelMb: Int) {
        EqualizerEngine.curve = levels.value.copy(bandLevelsMb = bandsWith(band, levelMb)).curve()
    }

    fun setBandLevel(band: Int, levelMb: Int) {
        val updated = bandsWith(band, levelMb)
        EqualizerEngine.curve = levels.value.copy(bandLevelsMb = updated).curve()
        viewModelScope.launch { repository.setBandLevels(updated) }
    }

    fun setPreampLive(gainMb: Int) {
        EqualizerEngine.curve = levels.value.copy(preampGainMb = gainMb).curve()
    }

    fun setPreamp(gainMb: Int) {
        EqualizerEngine.curve = levels.value.copy(preampGainMb = gainMb).curve()
        viewModelScope.launch { repository.setPreampGainMb(gainMb) }
    }

    fun setBassBoostStrengthLive(strength: Int) {
        audioDspScope.launch { EqualizerController.setBassBoostStrength(strength) }
    }

    fun setBassBoostStrength(strength: Int) {
        EqualizerController.setBassBoostStrength(strength)
        viewModelScope.launch { repository.setBassBoostStrength(strength) }
    }

    fun setVirtualizerStrengthLive(strength: Int) {
        audioDspScope.launch { EqualizerController.setVirtualizerStrength(strength) }
    }

    fun setVirtualizerStrength(strength: Int) {
        EqualizerController.setVirtualizerStrength(strength)
        viewModelScope.launch { repository.setVirtualizerStrength(strength) }
    }

    fun applyPreset(preset: EqPreset) = applyCurve(preset.bandsDb.map { it * 100 }, presetIndex = preset.ordinal)

    fun applyCustomPreset(preset: CustomEqualizerPreset) {
        val bands = List(EQ_BAND_HZ.size) { preset.bandLevelsMb.getOrElse(it) { 0 } }
        EqualizerEngine.curve = levels.value.copy(bandLevelsMb = bands, preampGainMb = preset.preampGainMb).curve()
        EqualizerController.setBassBoostStrength(preset.bassBoostStrength)
        EqualizerController.setVirtualizerStrength(preset.virtualizerStrength)
        viewModelScope.launch {
            repository.setBandLevels(bands, customPresetId = preset.id, preampGainMb = preset.preampGainMb)
            repository.setBassBoostStrength(preset.bassBoostStrength)
            repository.setVirtualizerStrength(preset.virtualizerStrength)
        }
    }

    fun saveCurrentAsPreset(name: String) {
        val current = levels.value
        viewModelScope.launch {
            repository.saveCustomPreset(
                name = name,
                bandLevelsMb = bands(),
                bassBoost = current.bassBoostStrength,
                virtualizer = current.virtualizerStrength,
                preamp = current.preampGainMb
            )
        }
    }

    fun deleteCustomPreset(id: String) {
        viewModelScope.launch { repository.deleteCustomPreset(id) }
    }

    fun applyAutoEq(profile: AutoEqProfile) =
        applyCurve(AutoEqProfiles.calculateBandGains(profile, EQ_BAND_HZ, -EQ_LIMIT_MB..EQ_LIMIT_MB), presetIndex = -1)

    fun setLoudnessNormalization(enabled: Boolean) {
        EqualizerController.setLoudnessNormalization(enabled)
        viewModelScope.launch { repository.setLoudnessNormalization(enabled) }
    }

    fun reset() {
        val flat = List(EQ_BAND_HZ.size) { 0 }
        EqualizerController.setBassBoostStrength(0)
        EqualizerController.setVirtualizerStrength(0)
        EqualizerController.setLoudnessNormalization(false)
        val updated = levels.value.copy(
            bandLevelsMb = flat,
            bassBoostStrength = 0,
            virtualizerStrength = 0,
            selectedPresetIndex = -1,
            selectedCustomPresetId = null,
            preampGainMb = 0,
            loudnessNormalization = false
        )
        EqualizerEngine.curve = updated.curve()
        viewModelScope.launch { repository.saveSettings(updated) }
    }

    // A boost would clip loud songs, so a whole new curve lowers the preamp by its largest boost.
    private fun applyCurve(bandsMb: List<Int>, presetIndex: Int) {
        val preamp = -(bandsMb.maxOrNull() ?: 0).coerceAtLeast(0)
        EqualizerEngine.curve = levels.value.copy(bandLevelsMb = bandsMb, preampGainMb = preamp).curve()
        viewModelScope.launch { repository.setBandLevels(bandsMb, presetIndex = presetIndex, preampGainMb = preamp) }
    }

    private fun bands(): List<Int> = List(EQ_BAND_HZ.size) { levels.value.bandLevelsMb.getOrElse(it) { 0 } }

    private fun bandsWith(band: Int, levelMb: Int): List<Int> = bands().toMutableList().apply { this[band] = levelMb }

    override fun onCleared() {
        audioDspScope.cancel()
    }
}
