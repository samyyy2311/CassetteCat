package `in`.caffeinelabs.cassettecat.data.playback

import android.content.Context
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import java.util.UUID
import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.pow
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import `in`.caffeinelabs.cassettecat.data.streaming.sharedJson

private val Context.equalizerDataStore by preferencesDataStore(name = "equalizer_settings")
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
    val customPresets: List<CustomEqualizerPreset> = emptyList()
)

// The same curves as the desktop's presets, in dB per band.
enum class EqPreset(val bandsDb: List<Int>) {
    FLAT(listOf(0, 0, 0, 0, 0, 0, 0, 0, 0, 0)),
    BASS_BOOST(listOf(6, 5, 4, 2, 0, 0, 0, 0, 0, 0)),
    TREBLE_BOOST(listOf(0, 0, 0, 0, 0, 0, 1, 3, 5, 6)),
    VOCAL(listOf(-2, -2, -1, 0, 2, 3, 3, 2, 0, -1)),
    LOUDNESS(listOf(4, 3, 1, 0, -1, -1, 0, 1, 3, 4))
}

const val EQ_LIMIT_MB = 1200

fun EqualizerLevels.curve() = EqualizerCurve(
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

private fun EqualizerLevels.withTenBands(): EqualizerLevels {
    if (bandLevelsMb.isEmpty() || bandLevelsMb.size == EQ_BAND_HZ.size) return this
    // The old preset index pointed into the phone's own preset list.
    return copy(
        bandLevelsMb = toTenBands(bandLevelsMb),
        selectedPresetIndex = -1,
        customPresets = customPresets.map { it.copy(bandLevelsMb = toTenBands(it.bandLevelsMb)) }
    )
}

class EqualizerSettingsRepository(private val context: Context) {
    val levels: Flow<EqualizerLevels> = context.equalizerDataStore.data.map { prefs -> prefs.decode() }

    suspend fun saveSettings(settings: EqualizerLevels) {
        context.equalizerDataStore.edit { prefs -> prefs[EQUALIZER_STATE] = sharedJson.encodeToString(settings) }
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
            prefs[EQUALIZER_STATE] = sharedJson.encodeToString(updated)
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
            prefs[EQUALIZER_STATE] = sharedJson.encodeToString(updated)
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
            prefs[EQUALIZER_STATE] = sharedJson.encodeToString(updated)
        }
    }

    suspend fun setEnabled(enabled: Boolean) {
        context.equalizerDataStore.edit { prefs ->
            val current = prefs.decode()
            val updated = current.copy(enabled = enabled)
            prefs[EQUALIZER_STATE] = sharedJson.encodeToString(updated)
        }
    }

    suspend fun setBassBoostStrength(strength: Int) {
        context.equalizerDataStore.edit { prefs ->
            val current = prefs.decode()
            val updated = current.copy(bassBoostStrength = strength)
            prefs[EQUALIZER_STATE] = sharedJson.encodeToString(updated)
        }
    }

    suspend fun setVirtualizerStrength(strength: Int) {
        context.equalizerDataStore.edit { prefs ->
            val current = prefs.decode()
            val updated = current.copy(virtualizerStrength = strength)
            prefs[EQUALIZER_STATE] = sharedJson.encodeToString(updated)
        }
    }

    suspend fun setPreampGainMb(gainMb: Int) {
        context.equalizerDataStore.edit { prefs ->
            val current = prefs.decode()
            val updated = current.copy(preampGainMb = gainMb)
            prefs[EQUALIZER_STATE] = sharedJson.encodeToString(updated)
        }
    }

    suspend fun setLoudnessNormalization(enabled: Boolean) {
        context.equalizerDataStore.edit { prefs ->
            val current = prefs.decode()
            val updated = current.copy(loudnessNormalization = enabled)
            prefs[EQUALIZER_STATE] = sharedJson.encodeToString(updated)
        }
    }

    private fun Preferences.decode(): EqualizerLevels =
        (this[EQUALIZER_STATE]?.let { runCatching { sharedJson.decodeFromString<EqualizerLevels>(it) }.getOrNull() } ?: EqualizerLevels())
            .withTenBands()
}
