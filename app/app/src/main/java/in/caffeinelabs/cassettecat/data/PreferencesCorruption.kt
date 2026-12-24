package `in`.caffeinelabs.cassettecat.data

import android.util.Log
import androidx.datastore.core.DataStore
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.preferencesOf
import java.io.File
import java.io.IOException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.retryWhen

internal val resetWhenDamaged = resetWhenDamagedTo(null)

internal fun resetWhenDamagedTo(store: String?, vararg values: Preferences.Pair<*>) = ReplaceFileCorruptionHandler<Preferences> {
    Log.w("Preferences", "A settings file was damaged and has been reset", it)
    if (store != null) ResetSettings.add(store)
    preferencesOf(*values)
}

/**
 * What's saved, reading again when the file can't be read, as taking it for an empty one would lose what's in it.
 * [meanwhile] is for settings the app can't go without until then.
 */
internal fun DataStore<Preferences>.readable(meanwhile: Preferences? = null): Flow<Preferences> = data.retryWhen { failure, attempt ->
    if (failure !is IOException) return@retryWhen false
    if (attempt == 0L) {
        Log.w("Preferences", "A settings file can't be read yet", failure)
        if (meanwhile != null) emit(meanwhile)
    }
    delay(READ_AGAIN_MS)
    true
}

private const val READ_AGAIN_MS = 1_000L

internal object ResetSettings {
    const val SERVICES = "service_settings"
    const val PREFERENCES = "app_preferences"
    const val LIKES = "favorites"

    @Volatile var file: File? = null

    fun add(store: String) {
        runCatching { file?.appendText("$store\n") }
    }

    fun read(): Set<String> = runCatching { file?.readLines()?.toSet() }.getOrNull().orEmpty()

    fun clear() {
        file?.delete()
    }
}
