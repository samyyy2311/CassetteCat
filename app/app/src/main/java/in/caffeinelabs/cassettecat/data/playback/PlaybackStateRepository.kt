package `in`.caffeinelabs.cassettecat.data.playback

import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.builtins.MapSerializer
import `in`.caffeinelabs.cassettecat.data.SavedJson
import android.content.Context
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.first
import kotlinx.serialization.Serializable
import `in`.caffeinelabs.cassettecat.data.resetWhenDamaged
import `in`.caffeinelabs.cassettecat.data.streaming.sharedJson

private val Context.playbackStateDataStore by preferencesDataStore(name = "playback_state", corruptionHandler = resetWhenDamaged)
private val PLAYBACK_STATE_KEY = stringPreferencesKey("playback_state_json")
private val RESUME_POSITIONS = SavedJson("resume_positions_json", MapSerializer(String.serializer(), Long.serializer()), emptyMap()) { old, new -> old + new }

// Tracks longer than this, such as mixes and audiobooks, pick up where they were left.
internal const val LONG_TRACK_MS = 20 * 60_000L
private const val RESUME_MARGIN_MS = 60_000L

// A long track's place is kept between its first and last minute, and forgotten outside them.
internal fun updateResumePositions(positions: Map<String, Long>, songId: String, positionMs: Long, durationMs: Long): Map<String, Long> {
    if (durationMs <= LONG_TRACK_MS) return positions
    val midway = positionMs > RESUME_MARGIN_MS && positionMs < durationMs - RESUME_MARGIN_MS
    return if (midway) positions + (songId to positionMs) else positions - songId
}

/** A place saved before places were kept per server is moved to [key] the first time it's looked up. */
internal fun movedResumePosition(positions: Map<String, Long>, songId: String, key: String): Map<String, Long> {
    if (key == songId || key in positions) return positions
    val old = positions[songId] ?: return positions
    return positions - songId + (key to old)
}

@Serializable
data class SavedPlaybackState(
    val queueSongIds: List<String>,
    val currentIndex: Int,
    val positionMs: Long,
    val historySongIds: List<String> = emptyList()
)

class PlaybackStateRepository(private val context: Context) {
    suspend fun save(state: SavedPlaybackState) {
        context.playbackStateDataStore.edit { prefs -> prefs[PLAYBACK_STATE_KEY] = sharedJson.encodeToString(state) }
    }

    /** Saves the queue playing while the app is closed, which keeps no history of its own, and keeps the history saved. */
    suspend fun saveQueue(songIds: List<String>, currentIndex: Int, positionMs: Long) {
        context.playbackStateDataStore.edit { prefs ->
            val history = prefs.playbackState()?.historySongIds.orEmpty()
            prefs[PLAYBACK_STATE_KEY] = sharedJson.encodeToString(SavedPlaybackState(songIds, currentIndex, positionMs, history))
        }
    }

    suspend fun load(): SavedPlaybackState? =
        runCatching { context.playbackStateDataStore.data.first() }.getOrNull()?.playbackState()

    private fun Preferences.playbackState(): SavedPlaybackState? =
        this[PLAYBACK_STATE_KEY]?.let { runCatching { sharedJson.decodeFromString<SavedPlaybackState>(it) }.getOrNull() }

    suspend fun saveResumePositions(positions: Map<String, Long>) {
        context.playbackStateDataStore.edit { prefs -> RESUME_POSITIONS.write(prefs, positions) }
    }

    /** Null when the storage can't be read, so the places in it aren't written over with none. */
    suspend fun loadResumePositions(): Map<String, Long>? =
        runCatching { context.playbackStateDataStore.data.first() }.getOrNull()?.let(RESUME_POSITIONS::read)
}
