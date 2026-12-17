package `in`.caffeinelabs.cassettecat.data.playback

import android.content.Context
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import java.util.Locale
import java.util.UUID
import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.pow
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import `in`.caffeinelabs.cassettecat.data.resetWhenDamaged
import `in`.caffeinelabs.cassettecat.data.streaming.sharedJson

private val Context.equalizerDataStore by preferencesDataStore(name = "equalizer_settings", corruptionHandler = resetWhenDamaged)
private val EQUALIZER_STATE = stringPreferencesKey("equalizer_state_json")

@Serializable
data class CustomEqualizerPreset(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val bandLevelsMb: List<Int>,
    val bassBoostStrength: Int = 0,
    val virtualizerStrength: Int = 0,
    val preampGainMb: Int = 0
)

@Serializable
data class EqualizerLevels(
    val bandLevelsMb: List<Int> = emptyList(),
    val enabled: Boolean = true,
    val bassBoostStrength: Int = 0,
    val virtualizerStrength: Int = 0,
    val selectedPresetIndex: Int = -1,
    val selectedCustomPresetId: String? = null,
    val preampGainMb: Int = 0,
    val loudnessNormalization: Boolean = false,
    val customPresets: List<CustomEqualizerPreset> = emptyList(),
    val advanced: Boolean = false,
    val advancedPreampDb: Float = 0f,
    val filters: List<EqFilter> = emptyList(),
    val perOutput: Boolean = false,
    val output: String? = null,
    val outputProfiles: Map<String, OutputEqualizer> = emptyMap()
)

/** The equalizer one output keeps when each output has its own. */
@Serializable
data class OutputEqualizer(
    val enabled: Boolean,
    val bandLevelsMb: List<Int>,
    val preampGainMb: Int,
    val selectedPresetIndex: Int,
    val selectedCustomPresetId: String?,
    val advanced: Boolean,
    val advancedPreampDb: Float,
    val filters: List<EqFilter>,
    // Null in a profile saved before outputs kept their own effects, which then keep the current ones.
    val bassBoostStrength: Int? = null,
    val virtualizerStrength: Int? = null,
    val loudnessNormalization: Boolean? = null
)

private fun EqualizerLevels.profile() =
    OutputEqualizer(
        enabled, bandLevelsMb, preampGainMb, selectedPresetIndex, selectedCustomPresetId, advanced, advancedPreampDb, filters,
        bassBoostStrength, virtualizerStrength, loudnessNormalization
    )

// Earlier saves left out effects that were 0 or off, so a profile with any effect saved had the missing ones off. One
// with none saved may be from before outputs kept their own effects.
private fun EqualizerLevels.using(profile: OutputEqualizer): EqualizerLevels {
    val older = profile.bassBoostStrength == null && profile.virtualizerStrength == null && profile.loudnessNormalization == null
    return copy(
    enabled = profile.enabled,
    bandLevelsMb = toTenBands(profile.bandLevelsMb),
    preampGainMb = profile.preampGainMb,
    selectedPresetIndex = profile.selectedPresetIndex,
    selectedCustomPresetId = profile.selectedCustomPresetId,
    advanced = profile.advanced,
    advancedPreampDb = profile.advancedPreampDb,
    filters = profile.filters,
    bassBoostStrength = profile.bassBoostStrength ?: if (older) bassBoostStrength else 0,
    virtualizerStrength = profile.virtualizerStrength ?: if (older) virtualizerStrength else 0,
    loudnessNormalization = profile.loudnessNormalization ?: (older && loudnessNormalization)
    )
}

internal fun EqualizerLevels.reset(): EqualizerLevels {
    val effectsOff = copy(bassBoostStrength = 0, virtualizerStrength = 0, loudnessNormalization = false)
    return if (advanced) {
        effectsOff.copy(filters = emptyList(), advancedPreampDb = 0f)
    } else {
        effectsOff.copy(bandLevelsMb = List(EQ_BAND_HZ.size) { 0 }, selectedPresetIndex = -1, selectedCustomPresetId = null, preampGainMb = 0)
    }
}

/** Moves to [key]'s own equalizer when each output keeps one; an output seen for the first time starts from the current one. */
internal fun EqualizerLevels.onOutput(key: String): EqualizerLevels {
    if (key == output) return this
    val profile = outputProfiles[key]
    return (if (perOutput && profile != null) using(profile) else this).copy(output = key)
}

/**
 * Applies [change] to [output]'s equalizer. When each output keeps its own and another is in use by now, only [output]'s
 * saved one changes, so the change lands where it was made and the one playing is left alone.
 */
internal fun EqualizerLevels.changedFor(output: String?, change: EqualizerLevels.() -> EqualizerLevels): EqualizerLevels =
    if (!perOutput || output == null || output == this.output) {
        change()
    } else {
        copy(outputProfiles = outputProfiles + (output to onOutput(output).change().profile()))
    }

// The same curves as the desktop's presets, in dB per band.
enum class EqPreset(val bandsDb: List<Int>) {
    FLAT(listOf(0, 0, 0, 0, 0, 0, 0, 0, 0, 0)),
    BASS_BOOST(listOf(6, 5, 4, 2, 0, 0, 0, 0, 0, 0)),
    TREBLE_BOOST(listOf(0, 0, 0, 0, 0, 0, 1, 3, 5, 6)),
    VOCAL(listOf(-2, -2, -1, 0, 2, 3, 3, 2, 0, -1)),
    LOUDNESS(listOf(4, 3, 1, 0, -1, -1, 0, 1, 3, 4))
}

const val EQ_LIMIT_MB = 1200

const val EQ_MAX_FILTERS = 10
val EQ_FILTER_HZ = 20f..20_000f
val EQ_FILTER_GAIN_DB = -20f..20f
val EQ_FILTER_Q = 0.1f..10f
val EQ_ADVANCED_PREAMP_DB = -30f..12f

/** Keeps at most ten filters and brings each value into range, so an edited save or import can't misbehave. */
// A typed or imported NaN would pass the range checks and turn the audio into NaN, so such a filter is dropped.
fun normalizedFilters(filters: List<EqFilter>): List<EqFilter> = filters.filter {
    it.hz.isFinite() && it.gainDb.isFinite() && it.q.isFinite()
}.take(EQ_MAX_FILTERS).map {
    it.copy(hz = it.hz.coerceIn(EQ_FILTER_HZ), gainDb = it.gainDb.coerceIn(EQ_FILTER_GAIN_DB), q = it.q.coerceIn(EQ_FILTER_Q))
}

fun EqualizerLevels.curve() = if (advanced) {
    EqualizerCurve(enabled, filters, advancedPreampDb)
} else EqualizerCurve(
    enabled = enabled,
    filters = bandLevelsMb.mapIndexed { band, mb ->
        EqFilter(EqFilterType.PEAK, EQ_BAND_HZ[band].toFloat(), mb.coerceIn(-EQ_LIMIT_MB, EQ_LIMIT_MB) / 100f, EQ_BAND_Q)
    },
    preampDb = preampGainMb.coerceIn(-EQ_LIMIT_MB, EQ_LIMIT_MB) / 100f
)

// Saves from before the app had its own equalizer hold the phone's bands, almost always five at these centres.
private val PHONE_BAND_HZ = listOf(60.0, 230.0, 910.0, 3600.0, 14000.0)

/** Brings levels saved for the phone's equalizer onto the ten bands, each taking the nearest old band. */
internal fun toTenBands(levelsMb: List<Int>): List<Int> {
    if (levelsMb.isEmpty() || levelsMb.size == EQ_BAND_HZ.size) return levelsMb
    val oldHz = if (levelsMb.size == PHONE_BAND_HZ.size) {
        PHONE_BAND_HZ
    } else {
        List(levelsMb.size) { 60.0 * (14000.0 / 60.0).pow(it / (levelsMb.size - 1).coerceAtLeast(1).toDouble()) }
    }
    return EQ_BAND_HZ.map { hz ->
        levelsMb[oldHz.indices.minBy { abs(ln(oldHz[it] / hz)) }].coerceIn(-EQ_LIMIT_MB, EQ_LIMIT_MB)
    }
}

// A NaN passes a range check as it is, so it's turned into no change.
private fun normalizedPreamp(db: Float): Float = if (db.isFinite()) db.coerceIn(EQ_ADVANCED_PREAMP_DB) else 0f

internal fun EqualizerLevels.normalized(): EqualizerLevels {
    // Saved presets are brought over on their own, as a restored backup can leave them on the old bands with none active.
    val checked = copy(
        filters = normalizedFilters(filters),
        advancedPreampDb = normalizedPreamp(advancedPreampDb),
        outputProfiles = outputProfiles.mapValues { (_, profile) ->
            profile.copy(filters = normalizedFilters(profile.filters), advancedPreampDb = normalizedPreamp(profile.advancedPreampDb))
        },
        customPresets = customPresets.map { it.copy(bandLevelsMb = toTenBands(it.bandLevelsMb)) }
    )
    if (bandLevelsMb.isEmpty() || bandLevelsMb.size == EQ_BAND_HZ.size) return checked
    // The old preset index pointed into the phone's own preset list.
    return checked.copy(bandLevelsMb = toTenBands(bandLevelsMb), selectedPresetIndex = -1)
}

private val PREAMP_LINE = Regex("""^\s*Preamp:\s*([+-]?[\d.]+)\s*dB""", RegexOption.IGNORE_CASE)
private val FILTER_LINE = Regex(
    """^\s*Filter\s*\d*\s*:\s*ON\s+([A-Z]+)\s+Fc\s+([\d.]+)\s*Hz(?:\s+Gain\s*(\S*?)(?:\s*dB\b|(?=\s|$)))?(?:\s+Q\s*(\S*))?""",
    RegexOption.IGNORE_CASE
)
private val FILTER_CODES = mapOf(
    "PK" to EqFilterType.PEAK, "PEQ" to EqFilterType.PEAK,
    "LS" to EqFilterType.LOW_SHELF, "LSC" to EqFilterType.LOW_SHELF, "LSQ" to EqFilterType.LOW_SHELF,
    "HS" to EqFilterType.HIGH_SHELF, "HSC" to EqFilterType.HIGH_SHELF, "HSQ" to EqFilterType.HIGH_SHELF
)

/**
 * Reads the "Preamp: X dB" and "Filter N: ON PK Fc 1000 Hz Gain 2.0 dB Q 1.41" text that headphone correction
 * sites publish, skipping filters that are off or of a type this equalizer doesn't have. Null when there are none.
 */
fun equalizerFromText(text: String): EqualizerCurve? {
    var preamp = 0f
    val filters = mutableListOf<EqFilter>()
    for (line in text.lineSequence()) {
        val preampMatch = PREAMP_LINE.find(line)
        if (preampMatch != null) {
            preampMatch.groupValues[1].toFloatOrNull()?.let { preamp = it }
            continue
        }
        val match = FILTER_LINE.find(line) ?: continue
        val type = FILTER_CODES[match.groupValues[1].uppercase(Locale.ROOT)] ?: continue
        val hz = match.groupValues[2].toFloatOrNull() ?: continue
        val defaultQ = if (type == EqFilterType.PEAK) EQ_BAND_Q else 0.71f
        // A gain or Q left out takes the usual value; one named but missing or unreadable leaves the filter out instead.
        val gain = (match.groups[3]?.value ?: "0").toFloatOrNull() ?: continue
        val q = (match.groups[4]?.value ?: "$defaultQ").toFloatOrNull()?.takeIf { it > 0 } ?: continue
        filters += EqFilter(type, hz, gain, q)
    }
    val usable = normalizedFilters(filters)
    if (usable.isEmpty()) return null
    return EqualizerCurve(enabled = true, filters = usable, preampDb = preamp.coerceIn(EQ_ADVANCED_PREAMP_DB))
}

fun equalizerText(preampDb: Float, filters: List<EqFilter>): String = buildString {
    append(String.format(Locale.US, "Preamp: %.2f dB\n", preampDb))
    filters.forEachIndexed { index, filter ->
        val code = when (filter.type) {
            EqFilterType.PEAK -> "PK"
            EqFilterType.LOW_SHELF -> "LSC"
            EqFilterType.HIGH_SHELF -> "HSC"
        }
        append(String.format(Locale.US, "Filter %d: ON %s Fc %.0f Hz Gain %.2f dB Q %.2f\n", index + 1, code, filter.hz, filter.gainDb, filter.q))
    }
}

class EqualizerSettingsRepository(private val context: Context) {
    val levels: Flow<EqualizerLevels> = context.equalizerDataStore.data.map { prefs -> prefs.decode() }

    suspend fun saveSettings(settings: EqualizerLevels) {
        context.equalizerDataStore.edit { prefs -> prefs.save(settings) }
    }

    suspend fun setBandLevels(levels: List<Int>, presetIndex: Int = -1, customPresetId: String? = null, preampGainMb: Int? = null) {
        context.equalizerDataStore.edit { prefs ->
            val current = prefs.decode()
            val updated = current.copy(
                bandLevelsMb = levels,
                selectedPresetIndex = presetIndex,
                selectedCustomPresetId = customPresetId,
                preampGainMb = preampGainMb ?: current.preampGainMb
            )
            prefs.save(updated)
        }
    }

    suspend fun saveCustomPreset(
        name: String,
        bandLevelsMb: List<Int>,
        bassBoost: Int,
        virtualizer: Int,
        preamp: Int
    ): CustomEqualizerPreset {
        val newPreset = CustomEqualizerPreset(
            name = name.trim(),
            bandLevelsMb = bandLevelsMb,
            bassBoostStrength = bassBoost,
            virtualizerStrength = virtualizer,
            preampGainMb = preamp
        )
        context.equalizerDataStore.edit { prefs ->
            val current = prefs.decode()
            val updatedList = current.customPresets.filterNot { it.name.equals(name.trim(), ignoreCase = true) } + newPreset
            val updated = current.copy(
                customPresets = updatedList,
                selectedPresetIndex = -1,
                selectedCustomPresetId = newPreset.id
            )
            prefs.save(updated)
        }
        return newPreset
    }

    suspend fun deleteCustomPreset(id: String) {
        context.equalizerDataStore.edit { prefs ->
            val current = prefs.decode()
            val updatedList = current.customPresets.filterNot { it.id == id }
            val updated = current.copy(
                customPresets = updatedList,
                selectedCustomPresetId = if (current.selectedCustomPresetId == id) null else current.selectedCustomPresetId
            )
            prefs.save(updated)
        }
    }

    /**
     * Flattens the curve in use, the bands or Advanced mode's filters, and turns the phone's effects off, leaving the
     * output and the other outputs' settings as they are.
     */
    suspend fun resetLevels() {
        context.equalizerDataStore.edit { prefs -> prefs.save(prefs.decode().reset()) }
    }

    /** Takes a backup's equalizer, kept for this phone's current output rather than the one the backup was made on. */
    suspend fun restore(backup: EqualizerLevels) {
        context.equalizerDataStore.edit { prefs ->
            val output = prefs.decode().output
            val restored = backup.normalized().copy(output = null)
            prefs.save(if (output == null) restored else restored.onOutput(output))
        }
    }

    suspend fun setEnabled(enabled: Boolean) {
        context.equalizerDataStore.edit { prefs ->
            val current = prefs.decode()
            val updated = current.copy(enabled = enabled)
            prefs.save(updated)
        }
    }

    /** Saved to [output]'s equalizer, even if another output is in use by now. */
    suspend fun setAdvanced(output: String?, advanced: Boolean, preampDb: Float, filters: List<EqFilter>, enabled: Boolean? = null) {
        context.equalizerDataStore.edit { prefs ->
            prefs.save(
                prefs.decode().changedFor(output) {
                    copy(advanced = advanced, advancedPreampDb = preampDb, filters = filters, enabled = enabled ?: this.enabled)
                }
            )
        }
    }

    suspend fun setBassBoostStrength(strength: Int) {
        context.equalizerDataStore.edit { prefs ->
            val current = prefs.decode()
            val updated = current.copy(bassBoostStrength = strength)
            prefs.save(updated)
        }
    }

    suspend fun setVirtualizerStrength(strength: Int) {
        context.equalizerDataStore.edit { prefs ->
            val current = prefs.decode()
            val updated = current.copy(virtualizerStrength = strength)
            prefs.save(updated)
        }
    }

    suspend fun setPreampGainMb(gainMb: Int) {
        context.equalizerDataStore.edit { prefs ->
            val current = prefs.decode()
            val updated = current.copy(preampGainMb = gainMb)
            prefs.save(updated)
        }
    }

    suspend fun setLoudnessNormalization(enabled: Boolean) {
        context.equalizerDataStore.edit { prefs ->
            val current = prefs.decode()
            val updated = current.copy(loudnessNormalization = enabled)
            prefs.save(updated)
        }
    }

    /** A custom preset's bands, preamp and effects in one save, to [output]'s equalizer even if another is in use by now. */
    suspend fun applyCustomPreset(output: String?, preset: CustomEqualizerPreset, bandLevelsMb: List<Int>) {
        context.equalizerDataStore.edit { prefs ->
            prefs.save(
                prefs.decode().changedFor(output) {
                    copy(
                        bandLevelsMb = bandLevelsMb,
                        selectedPresetIndex = -1,
                        selectedCustomPresetId = preset.id,
                        preampGainMb = preset.preampGainMb,
                        bassBoostStrength = preset.bassBoostStrength,
                        virtualizerStrength = preset.virtualizerStrength
                    )
                }
            )
        }
    }

    suspend fun setPerOutput(perOutput: Boolean) {
        context.equalizerDataStore.edit { prefs ->
            val current = prefs.decode()
            // While it was off the output kept changing without its own equalizer loading, so that's loaded now
            // rather than written over with the one in use.
            val profile = current.output?.let(current.outputProfiles::get)?.takeIf { perOutput && !current.perOutput }
            prefs.save((if (profile != null) current.using(profile) else current).copy(perOutput = perOutput))
        }
    }

    suspend fun useOutput(key: String) {
        context.equalizerDataStore.edit { prefs -> prefs.save(prefs.decode().onOutput(key)) }
    }

    // Every change is also kept as the current output's own equalizer, so switching back finds it as it was left.
    private fun MutablePreferences.save(levels: EqualizerLevels) {
        val saved = if (levels.perOutput && levels.output != null) {
            levels.copy(outputProfiles = levels.outputProfiles + (levels.output to levels.profile()))
        } else {
            levels
        }
        this[EQUALIZER_STATE] = sharedJson.encodeToString(saved)
    }

    private fun Preferences.decode(): EqualizerLevels =
        (this[EQUALIZER_STATE]?.let { runCatching { sharedJson.decodeFromString<EqualizerLevels>(it) }.getOrNull() } ?: EqualizerLevels())
            .normalized()
}
