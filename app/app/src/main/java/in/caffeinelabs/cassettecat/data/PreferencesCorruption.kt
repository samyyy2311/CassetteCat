package `in`.caffeinelabs.cassettecat.data

import android.util.Log
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.preferencesOf
import java.io.File

// A settings file damaged by a crash or a full disk can never be read again, so it starts over rather than crash every launch.
internal val resetWhenDamaged = resetWhenDamagedTo(null)

/** Starts a damaged file over with [values], and has the person told about it when [store] is one of [ResetSettings]. */
internal fun resetWhenDamagedTo(store: String?, vararg values: Preferences.Pair<*>) = ReplaceFileCorruptionHandler<Preferences> {
    Log.w("Preferences", "A settings file was damaged and has been reset", it)
    if (store != null) ResetSettings.add(store)
    preferencesOf(*values)
}

/** The settings files started over since the person was last told, kept in a file of their own. */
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
