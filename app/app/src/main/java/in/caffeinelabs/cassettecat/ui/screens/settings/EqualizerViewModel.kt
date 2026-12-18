package `in`.caffeinelabs.cassettecat.ui.screens.settings

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import `in`.caffeinelabs.cassettecat.data.playback.AutoEqProfile
import `in`.caffeinelabs.cassettecat.data.playback.AutoEqProfiles
import `in`.caffeinelabs.cassettecat.R
import `in`.caffeinelabs.cassettecat.data.playback.CustomEqualizerPreset
import `in`.caffeinelabs.cassettecat.data.playback.EQ_ADVANCED_PREAMP_DB
import `in`.caffeinelabs.cassettecat.data.playback.EQ_BAND_Q
import `in`.caffeinelabs.cassettecat.data.playback.EQ_MAX_FILTERS
import `in`.caffeinelabs.cassettecat.data.playback.EqFilter
import `in`.caffeinelabs.cassettecat.data.playback.EqFilterType
import `in`.caffeinelabs.cassettecat.data.playback.EQ_BAND_HZ
import `in`.caffeinelabs.cassettecat.data.playback.EQ_LIMIT_MB
import `in`.caffeinelabs.cassettecat.data.playback.EqPreset
import `in`.caffeinelabs.cassettecat.data.playback.EqualizerController
import `in`.caffeinelabs.cassettecat.data.playback.EqualizerEngine
import `in`.caffeinelabs.cassettecat.data.playback.EqualizerLevels
import `in`.caffeinelabs.cassettecat.data.playback.EqualizerSettingsRepository
import `in`.caffeinelabs.cassettecat.data.playback.curve
import `in`.caffeinelabs.cassettecat.data.playback.equalizerFromText
import `in`.caffeinelabs.cassettecat.data.playback.equalizerText
import `in`.caffeinelabs.cassettecat.data.playback.normalizedFilters
import `in`.caffeinelabs.cassettecat.data.playback.readNBytesCompat
import `in`.caffeinelabs.cassettecat.data.playback.reset
import `in`.caffeinelabs.cassettecat.data.playback.responseDb
import kotlin.math.ceil
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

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

    // Saved once let go.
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

    val fileMessage = MutableStateFlow<Int?>(null)

    // Starts from the sliders' curve, so switching doesn't change the sound.
    fun setAdvanced(advanced: Boolean) {
        val current = levels.value
        if (advanced && current.filters.isEmpty()) {
            val filters = EQ_BAND_HZ.indices.map { EqFilter(EqFilterType.PEAK, EQ_BAND_HZ[it].toFloat(), bands()[it] / 100f, EQ_BAND_Q) }
            saveAdvanced(current.copy(advanced = true, filters = filters, advancedPreampDb = current.preampGainMb / 100f))
        } else {
            saveAdvanced(current.copy(advanced = advanced))
        }
    }

    // Saved once let go.
    fun setFiltersLive(filters: List<EqFilter>) {
        EqualizerEngine.curve = levels.value.copy(filters = normalizedFilters(filters)).curve()
    }

    /** Unless another output is playing by now. */
    fun dropPreview(output: String?) {
        if (levels.value.output == output) EqualizerEngine.curve = levels.value.curve()
    }

    /** [output] is where the change began. */
    fun setFilters(filters: List<EqFilter>, output: String? = levels.value.output) =
        saveAdvanced(levels.value.copy(filters = normalizedFilters(filters), output = output))

    fun addFilter(): Int {
        val filters = levels.value.filters
        if (filters.size >= EQ_MAX_FILTERS) return filters.lastIndex
        setFilters(filters + EqFilter(EqFilterType.PEAK, 1000f, 0f, EQ_BAND_Q))
        return filters.size
    }

    fun removeFilter(index: Int) = setFilters(levels.value.filters.filterIndexed { i, _ -> i != index })

    fun clearFilters() = saveAdvanced(levels.value.copy(filters = emptyList(), advancedPreampDb = 0f))

    fun setAdvancedPreampLive(db: Float) {
        EqualizerEngine.curve = levels.value.copy(advancedPreampDb = db.coerceIn(EQ_ADVANCED_PREAMP_DB)).curve()
    }

    fun setAdvancedPreamp(db: Float) = saveAdvanced(levels.value.copy(advancedPreampDb = db.coerceIn(EQ_ADVANCED_PREAMP_DB)))

    /** Rounded up to a tenth of a dB. */
    fun preventClipping() {
        val cut = -(ceil(largestBoostDb(levels.value.filters) * 10) / 10).toFloat()
        fileMessage.value = if (cut < EQ_ADVANCED_PREAMP_DB.start) R.string.equalizer_clipping_beyond_preamp else null
        setAdvancedPreamp(cut)
    }

    private fun largestBoostDb(filters: List<EqFilter>): Double {
        // Each filter's frequency is checked too; resonant shelves can peak outside their own.
        val frequencies = (0..CLIPPING_SEARCH_POINTS).map { Math.pow(CLIPPING_SEARCH_TOP_HZ, it.toDouble() / CLIPPING_SEARCH_POINTS) } +
            filters.map { it.hz.toDouble() }
        return frequencies.maxOf { responseDb(filters, it) }.coerceAtLeast(0.0)
    }

    fun importFilters(uri: Uri) {
        // The output in use when the file was picked.
        val output = levels.value.output
        viewModelScope.launch {
            // Size-capped, so a wrong file can't fill memory.
            val bytes = withContext(Dispatchers.IO) {
                runCatching {
                    getApplication<Application>().contentResolver.openInputStream(uri)?.use { it.readNBytesCompat(IMPORT_MAX_BYTES + 1) }
                }.getOrNull()
            }
            if (bytes != null && bytes.size > IMPORT_MAX_BYTES) {
                fileMessage.value = R.string.equalizer_import_too_large
                return@launch
            }
            val imported = bytes?.let { withContext(Dispatchers.Default) { equalizerFromText(it.decodeToString()) } }
            if (imported == null) {
                fileMessage.value = R.string.equalizer_import_no_filters
                return@launch
            }
            fileMessage.value = null
            repository.setAdvanced(output, advanced = true, preampDb = imported.preampDb, filters = imported.filters, enabled = true)
        }
    }

    fun exportFilters(uri: Uri) {
        val current = levels.value
        viewModelScope.launch {
            val written = withContext(Dispatchers.IO) {
                runCatching {
                    checkNotNull(getApplication<Application>().contentResolver.openOutputStream(uri, "wt")).use {
                        it.write(equalizerText(current.advancedPreampDb, current.filters).toByteArray())
                    }
                }.isSuccess
            }
            fileMessage.value = if (written) R.string.equalizer_exported else R.string.equalizer_export_failed
        }
    }

    // The service plays the output in use, so another output's change can't reach it.
    private fun saveAdvanced(updated: EqualizerLevels) {
        viewModelScope.launch { repository.setAdvanced(updated.output, updated.advanced, updated.advancedPreampDb, updated.filters) }
    }

    fun setPerOutput(perOutput: Boolean) {
        viewModelScope.launch { repository.setPerOutput(perOutput) }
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
        // The sound follows once saved.
        val bands = List(EQ_BAND_HZ.size) { preset.bandLevelsMb.getOrElse(it) { 0 } }
        val output = levels.value.output
        viewModelScope.launch { repository.applyCustomPreset(output, preset, bands) }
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
        EqualizerController.setBassBoostStrength(0)
        EqualizerController.setVirtualizerStrength(0)
        EqualizerController.setLoudnessNormalization(false)
        EqualizerEngine.curve = levels.value.reset().curve()
        viewModelScope.launch { repository.resetLevels() }
    }

    // Neighbouring bands add up, so the preamp drops by the largest boost.
    private fun applyCurve(bandsMb: List<Int>, presetIndex: Int) {
        val boostMb = ceil(largestBoostDb(levels.value.copy(bandLevelsMb = bandsMb).curve().filters) * 100).toInt()
        val preamp = -boostMb.coerceAtMost(EQ_LIMIT_MB)
        EqualizerEngine.curve = levels.value.copy(bandLevelsMb = bandsMb, preampGainMb = preamp).curve()
        viewModelScope.launch { repository.setBandLevels(bandsMb, presetIndex = presetIndex, preampGainMb = preamp) }
    }

    // From the playing curve, so a band just let go keeps its level while saving.
    private fun bands(): List<Int> {
        val playing = EqualizerEngine.curve.filters
        if (!levels.value.advanced && playing.size == EQ_BAND_HZ.size) return playing.map { (it.gainDb * 100).roundToInt() }
        return List(EQ_BAND_HZ.size) { levels.value.bandLevelsMb.getOrElse(it) { 0 } }
    }

    private fun bandsWith(band: Int, levelMb: Int): List<Int> = bands().toMutableList().apply { this[band] = levelMb }

    override fun onCleared() {
        audioDspScope.cancel()
    }
}

private const val IMPORT_MAX_BYTES = 64 * 1024
// Well inside the narrowest bump the filters allow.
private const val CLIPPING_SEARCH_POINTS = 3000
// Just under Nyquist at 48 kHz.
private const val CLIPPING_SEARCH_TOP_HZ = 23_999.0
