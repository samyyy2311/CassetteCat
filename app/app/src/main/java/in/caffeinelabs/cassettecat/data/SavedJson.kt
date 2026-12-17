package `in`.caffeinelabs.cassettecat.data

import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.builtins.MapSerializer
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.stringPreferencesKey
import `in`.caffeinelabs.cassettecat.data.streaming.sharedJson
import kotlinx.serialization.KSerializer

/**
 * A value kept as JSON. One saved by a newer version can't always be read by an older one, so it's set aside instead of
 * overwritten, and [join]ed with what was saved since once the app is updated again.
 */
internal class SavedJson<T>(name: String, private val serializer: KSerializer<T>, private val empty: T, private val join: (old: T, new: T) -> T) {
    private val key = stringPreferencesKey(name)
    private val setAside = stringPreferencesKey("${name}_unreadable")

    fun read(prefs: Preferences): T {
        val saved = prefs[key]?.let(::decoded) ?: empty
        return prefs[setAside]?.let(::decoded)?.let { join(it, saved) } ?: saved
    }

    fun write(prefs: MutablePreferences, value: T) {
        val unreadable = prefs[key]?.takeIf { decoded(it) == null }
        if (unreadable != null) prefs[setAside] = unreadable
        else if (prefs[setAside]?.let(::decoded) != null) prefs.remove(setAside)
        prefs[key] = sharedJson.encodeToString(serializer, value)
    }

    fun clear(prefs: MutablePreferences) {
        prefs.remove(key)
        prefs.remove(setAside)
    }

    private fun decoded(json: String): T? = runCatching { sharedJson.decodeFromString(serializer, json) }.getOrNull()
}

/** Covers by what they're for. The one picked last wins. */
internal fun savedCovers(name: String) =
    SavedJson(name, MapSerializer(String.serializer(), String.serializer()), emptyMap()) { old, new -> old + new }
