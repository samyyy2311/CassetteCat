package `in`.caffeinelabs.cassettecat.data

import android.util.Log
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.preferencesOf
import java.io.File

// A damaged settings file starts over instead of crashing every launch.
internal val resetWhenDamaged = resetWhenDamagedTo(null)

internal fun resetWhenDamagedTo(store: String?, vararg values: Preferences.Pair<*>) = ReplaceFileCorruptionHandler<Preferences> {
    Log.w("Preferences", "A settings file was damaged and has been reset", it)
    if (store != null) ResetSettings.add(store)
    preferencesOf(*values)
}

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
