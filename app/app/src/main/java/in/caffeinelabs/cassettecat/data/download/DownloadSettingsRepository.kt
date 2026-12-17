package `in`.caffeinelabs.cassettecat.data.download

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import `in`.caffeinelabs.cassettecat.data.resetWhenDamaged
import `in`.caffeinelabs.cassettecat.data.streaming.StreamQuality
import kotlin.math.abs
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable

private val Context.downloadSettingsDataStore by preferencesDataStore(name = "download_settings", corruptionHandler = resetWhenDamaged)
private val MAX_CACHE_BYTES = longPreferencesKey("max_cache_bytes")
private val AUTO_DOWNLOAD_FAVORITES = booleanPreferencesKey("auto_download_favorites")
private val MOST_PLAYED = intPreferencesKey("download_most_played")
private val RECENTLY_PLAYED = intPreferencesKey("download_recently_played")
private val DOWNLOAD_KBPS = intPreferencesKey("download_kbps")
private val RULE_DOWNLOADS = stringSetPreferencesKey("rule_downloads")
internal const val DEFAULT_MAX_CACHE_BYTES = 2L * 1024 * 1024 * 1024
internal val DOWNLOAD_CACHE_LIMIT_OPTIONS_MB = listOf(1024, 2048, 5120, 10240, 20480)
val MOST_PLAYED_OPTIONS = listOf(0, 25, 50, 100, 250)
val RECENTLY_PLAYED_OPTIONS = listOf(0, 25, 50, 100)

/** Which server songs are kept on the phone without being downloaded one by one. */
@Serializable
data class DownloadRules(
    val liked: Boolean = false,
    val mostPlayed: Int = 0,
    val recentlyPlayed: Int = 0,
    val kbps: Int = 0,
    val limitBytes: Long = DEFAULT_MAX_CACHE_BYTES
) {
    // A saved value that isn't one of the choices, such as a limit from before the choices changed, moves to the nearest.
    fun validated() = copy(
        mostPlayed = MOST_PLAYED_OPTIONS.minBy { abs(it - mostPlayed) },
        recentlyPlayed = RECENTLY_PLAYED_OPTIONS.minBy { abs(it - recentlyPlayed) },
        kbps = StreamQuality.choicesKbps.minBy { abs(it - kbps) },
        limitBytes = DOWNLOAD_CACHE_LIMIT_OPTIONS_MB.map { it * 1024L * 1024 }.minBy { abs(it - limitBytes) }
    )
}

class DownloadSettingsRepository(private val context: Context) {
    val rules: Flow<DownloadRules> = context.downloadSettingsDataStore.data.map { prefs ->
        DownloadRules(
            liked = prefs[AUTO_DOWNLOAD_FAVORITES] ?: false,
            mostPlayed = prefs[MOST_PLAYED] ?: 0,
            recentlyPlayed = prefs[RECENTLY_PLAYED] ?: 0,
            kbps = prefs[DOWNLOAD_KBPS] ?: 0,
            limitBytes = prefs[MAX_CACHE_BYTES] ?: DEFAULT_MAX_CACHE_BYTES
        ).validated()
    }

    val maxCacheBytes: Flow<Long> = rules.map { it.limitBytes }

    val autoDownloadFavorites: Flow<Boolean> = rules.map { it.liked }

    /**
     * Songs the rules downloaded, which they may also remove; songs downloaded by hand are left alone. Null until the
     * rules first plan, on a phone updated from before they kept this list.
     */
    val ruleDownloads: Flow<Set<String>?> = context.downloadSettingsDataStore.data.map { it[RULE_DOWNLOADS] }

    suspend fun setMaxCacheBytes(bytes: Long) {
        context.downloadSettingsDataStore.edit { it[MAX_CACHE_BYTES] = bytes }
    }

    suspend fun setAutoDownloadFavorites(enabled: Boolean) {
        context.downloadSettingsDataStore.edit { it[AUTO_DOWNLOAD_FAVORITES] = enabled }
    }

    suspend fun setMostPlayed(count: Int) {
        context.downloadSettingsDataStore.edit { it[MOST_PLAYED] = count }
    }

    suspend fun setRecentlyPlayed(count: Int) {
        context.downloadSettingsDataStore.edit { it[RECENTLY_PLAYED] = count }
    }

    suspend fun setDownloadKbps(kbps: Int) {
        context.downloadSettingsDataStore.edit { it[DOWNLOAD_KBPS] = kbps }
    }

    suspend fun setRules(rules: DownloadRules) {
        context.downloadSettingsDataStore.edit {
            it[AUTO_DOWNLOAD_FAVORITES] = rules.liked
            it[MOST_PLAYED] = rules.mostPlayed
            it[RECENTLY_PLAYED] = rules.recentlyPlayed
            it[DOWNLOAD_KBPS] = rules.kbps
            it[MAX_CACHE_BYTES] = rules.limitBytes
        }
    }

    suspend fun setRuleDownloads(ids: Set<String>) {
        context.downloadSettingsDataStore.edit { it[RULE_DOWNLOADS] = ids }
    }
}
