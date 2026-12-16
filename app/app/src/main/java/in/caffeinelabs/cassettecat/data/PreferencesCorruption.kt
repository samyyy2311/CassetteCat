package `in`.caffeinelabs.cassettecat.data

import android.util.Log
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.preferencesOf

// A settings file damaged by a crash or a full disk can never be read again, so it starts over rather than crash every launch.
internal val resetWhenDamaged = resetWhenDamagedTo()

internal fun resetWhenDamagedTo(vararg values: Preferences.Pair<*>) = ReplaceFileCorruptionHandler<Preferences> {
    Log.w("Preferences", "A settings file was damaged and has been reset", it)
    preferencesOf(*values)
}
