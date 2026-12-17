package `in`.caffeinelabs.cassettecat.data.library

import kotlinx.coroutines.flow.first
import java.io.File
import android.content.Context
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import java.util.UUID
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import `in`.caffeinelabs.cassettecat.data.resetWhenDamaged
import `in`.caffeinelabs.cassettecat.data.streaming.sharedJson

private val Context.playlistDataStore by preferencesDataStore(name = "playlists", corruptionHandler = resetWhenDamaged)
private val PLAYLISTS_KEY = stringPreferencesKey("playlists_json")
private val UNREADABLE_PLAYLISTS_KEY = stringPreferencesKey("playlists_json_unreadable")

enum class PlaylistCoverType { NONE, IMAGE, ICON, EMOJI }

@Serializable
enum class SmartRuleType(val exclusivityGroup: Int? = null) {
    RECENTLY_ADDED,
    FAVORITES_ONLY,
    MIN_DURATION(exclusivityGroup = 1),
    MAX_DURATION(exclusivityGroup = 1),
    DECADE_90S(exclusivityGroup = 2),
    DECADE_2000S(exclusivityGroup = 2),
    DECADE_2010S(exclusivityGroup = 2),
    DECADE_2020S(exclusivityGroup = 2)
}

@Serializable
data class SmartPlaylistCriteria(
    val rules: List<SmartRuleType> = emptyList(),
    val maxSongs: Int = 100
)

@Serializable
data class Playlist(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val songIds: List<String> = emptyList(),
    val coverType: PlaylistCoverType = PlaylistCoverType.NONE,
    // File path for IMAGE, key for ICON, or literal character for EMOJI.
    val coverValue: String? = null,
    val isSmart: Boolean = false,
    val smartCriteria: SmartPlaylistCriteria? = null
)

class PlaylistRepository(private val context: Context) {
    private val coverStorage = PlaylistCoverStorage(context)

    val playlists: Flow<List<Playlist>> = context.playlistDataStore.data.map { prefs -> prefs.decode() }

    suspend fun create(
        name: String,
        songIds: List<String> = emptyList(),
        coverType: PlaylistCoverType = PlaylistCoverType.NONE,
        coverValue: String? = null
    ): Playlist {
        val playlist = Playlist(
            name = name,
            songIds = songIds.distinct(),
            coverType = coverType,
            coverValue = coverValue
        )
        update { it + playlist }
        return playlist
    }

    suspend fun createSmartPlaylist(name: String, criteria: SmartPlaylistCriteria): Playlist {
        val playlist = Playlist(
            name = name,
            isSmart = true,
            smartCriteria = criteria,
            coverType = PlaylistCoverType.ICON,
            coverValue = "sparkles"
        )
        update { it + playlist }
        return playlist
    }

    suspend fun rename(id: String, name: String) = update { list ->
        list.map { if (it.id == id) it.copy(name = name) else it }
    }

    suspend fun delete(id: String) = update { list -> list.filterNot { it.id == id } }

    suspend fun setCover(id: String, type: PlaylistCoverType, value: String?) = update { list ->
        list.map { if (it.id == id) it.copy(coverType = type, coverValue = value) else it }
    }

    suspend fun clearCover(id: String) = setCover(id, PlaylistCoverType.NONE, null)

    suspend fun restore(restored: List<Playlist>) = update { current -> withRestored(current, restored) }

    suspend fun replaceAll(playlists: List<Playlist>) = update { playlists }

    suspend fun import(imported: List<Playlist>) = update { current -> withImported(current, imported) }

    suspend fun setSongs(playlistId: String, songIds: List<String>) = update { list ->
        list.map { if (it.id == playlistId) it.copy(songIds = songIds.distinct()) else it }
    }

    suspend fun changeSongIds(newId: (String) -> String) = update { list ->
        list.map { it.copy(songIds = it.songIds.map(newId)) }
    }

    suspend fun addSong(playlistId: String, songId: String) = update { list ->
        list.map { if (it.id == playlistId && songId !in it.songIds) it.copy(songIds = it.songIds + songId) else it }
    }

    suspend fun addSongs(playlistId: String, songIds: List<String>) = update { list ->
        list.map { if (it.id == playlistId) it.copy(songIds = it.songIds + (songIds.distinct() - it.songIds.toSet())) else it }
    }

    /** Removes the [copy]th time the song is in the playlist, counted from 1, as a playlist can hold a song twice. */
    suspend fun removeSong(playlistId: String, songId: String, copy: Int = 1) = update { list ->
        list.map { playlist ->
            val at = playlist.songIds.indices.filter { playlist.songIds[it] == songId }.getOrNull(copy - 1)
            if (playlist.id == playlistId && at != null) playlist.copy(songIds = playlist.songIds.filterIndexed { i, _ -> i != at }) else playlist
        }
    }

    private suspend fun update(transform: (List<Playlist>) -> List<Playlist>) {
        var unusedCovers = emptySet<String>()
        context.playlistDataStore.edit { prefs ->
            val before = prefs.decode()
            // Playlists saved by a newer version can't always be read by an older one, so they're set aside, and come back
            // when the app is updated again.
            val unreadable = prefs[PLAYLISTS_KEY]?.takeIf { decoded(it) == null }
            if (unreadable != null) prefs[UNREADABLE_PLAYLISTS_KEY] = unreadable
            else if (prefs[UNREADABLE_PLAYLISTS_KEY]?.let(::decoded) != null) prefs.remove(UNREADABLE_PLAYLISTS_KEY)
            val after = transform(before)
            unusedCovers = before.coverFiles() - after.coverFiles()
            prefs[PLAYLISTS_KEY] = sharedJson.encodeToString(after)
        }
        unusedCovers.forEach(coverStorage::delete)
    }

    /** Deletes the cover files no playlist uses, as ones left by a restore or an edit that was cut off. */
    suspend fun deleteUnusedCovers() {
        val prefs = context.playlistDataStore.data.first()
        // Playlists that can't be read now still need their covers.
        if (listOfNotNull(prefs[PLAYLISTS_KEY], prefs[UNREADABLE_PLAYLISTS_KEY]).any { decoded(it) == null }) return
        unusedCovers(coverStorage.files(), prefs.decode().coverFiles(), System.currentTimeMillis()).forEach { coverStorage.delete(it.path) }
    }

    private fun List<Playlist>.coverFiles(): Set<String> =
        mapNotNullTo(HashSet()) { playlist -> playlist.coverValue.takeIf { playlist.coverType == PlaylistCoverType.IMAGE } }

    private fun Preferences.decode(): List<Playlist> =
        withRestored(this[PLAYLISTS_KEY]?.let(::decoded).orEmpty(), this[UNREADABLE_PLAYLISTS_KEY]?.let(::decoded).orEmpty())

    private fun decoded(json: String): List<Playlist>? =
        runCatching { sharedJson.decodeFromString<List<Playlist>>(json) }.getOrNull()
}

/** A cover is saved just before its playlist, so one less than an hour old may only be waiting for it. */
internal fun unusedCovers(files: List<File>, used: Set<String>, nowMs: Long): List<File> {
    val usedNames = used.mapTo(HashSet()) { File(it).name }
    return files.filter { it.name !in usedNames && nowMs - it.lastModified() > UNUSED_COVER_AGE_MS }
}

private const val UNUSED_COVER_AGE_MS = 60 * 60 * 1_000L

/** Playlists made since a backup are kept: the backup's replace those with the same id, and add the rest. */
internal fun withRestored(current: List<Playlist>, restored: List<Playlist>): List<Playlist> {
    val byId = restored.associateBy { it.id }
    val currentIds = current.mapTo(HashSet()) { it.id }
    return current.map { byId[it.id] ?: it } + restored.filterNot { it.id in currentIds }
}

/**
 * Playlists from another service. One named like a playlist here, matched in order when several share a name, gains
 * the songs it lacks instead of being replaced, so an edited playlist loses nothing and importing again adds nothing.
 */
internal fun withImported(current: List<Playlist>, imported: List<Playlist>): List<Playlist> {
    val byName = current.filterNot { it.isSmart }.groupBy { it.name }
    val seenNames = HashMap<String, Int>()
    val merged = current.associateByTo(LinkedHashMap()) { it.id }
    val added = mutableListOf<Playlist>()
    imported.filter { it.songIds.isNotEmpty() }.forEach { playlist ->
        val match = byName[playlist.name]?.getOrNull(seenNames.merge(playlist.name, 1, Int::plus)!! - 1)
        if (match == null) {
            added += playlist.copy(songIds = playlist.songIds.distinct())
        } else {
            val songIds = merged.getValue(match.id).songIds
            merged[match.id] = match.copy(songIds = (songIds + playlist.songIds).distinct())
        }
    }
    return merged.values.toList() + added
}

/** The playlist's songs that are in the library; a smart playlist's are the ones that match its rules now. */
fun Playlist.songsIn(library: List<Song>, favorites: Set<String>): List<Song> {
    if (isSmart && smartCriteria != null) return filterSongsForSmartCriteria(library, favorites, smartCriteria)
    val byId = library.associateBy { it.id }
    return songIds.mapNotNull { byId[it] }
}

fun filterSongsForSmartCriteria(songs: List<Song>, favorites: Set<String>, criteria: SmartPlaylistCriteria): List<Song> {
    var filtered = songs
    for (rule in criteria.rules) {
        filtered = when (rule) {
            SmartRuleType.FAVORITES_ONLY -> filtered.filter { it.id in favorites }
            SmartRuleType.RECENTLY_ADDED -> {
                val thirtyDaysAgoMs = System.currentTimeMillis() - (30L * 86400_000L)
                filtered.filter { it.dateAddedMs >= thirtyDaysAgoMs }
            }
            SmartRuleType.MIN_DURATION -> filtered.filter { it.durationMs >= 300_000L }
            SmartRuleType.MAX_DURATION -> filtered.filter { it.durationMs in 1..180_000L }
            SmartRuleType.DECADE_90S -> filtered.filter { (it.releaseYear ?: 0) in 1990..1999 }
            SmartRuleType.DECADE_2000S -> filtered.filter { (it.releaseYear ?: 0) in 2000..2009 }
            SmartRuleType.DECADE_2010S -> filtered.filter { (it.releaseYear ?: 0) in 2010..2019 }
            SmartRuleType.DECADE_2020S -> filtered.filter { (it.releaseYear ?: 0) >= 2020 }
        }
    }
    return filtered.take(criteria.maxSongs.coerceAtLeast(0))
}
