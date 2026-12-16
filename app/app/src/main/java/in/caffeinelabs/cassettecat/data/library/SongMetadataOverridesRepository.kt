package `in`.caffeinelabs.cassettecat.data.library

import android.content.Context
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import `in`.caffeinelabs.cassettecat.data.streaming.sharedJson

@Serializable
data class SongMetadataOverride(
    val songId: String,
    val title: String? = null,
    val artist: String? = null,
    val album: String? = null,
    val releaseYear: Int? = null,
    val releaseYearSet: Boolean = false,
    val genres: List<String>? = null,
    val originalTitle: String? = null,
    val originalArtist: String? = null,
    val originalAlbum: String? = null,
    val originalReleaseYear: Int? = null,
    val originalGenres: List<String>? = null
)

class SongMetadataOverridesRepository private constructor(context: Context) {
    private val file = File(context.filesDir, "song_metadata_overrides.json")
    private val writeMutex = Mutex()
    private val _overrides = MutableStateFlow<Map<String, SongMetadataOverride>>(emptyMap())
    val overrides: StateFlow<Map<String, SongMetadataOverride>> = _overrides.asStateFlow()

    init {
        loadFromDisk()
    }

    private fun loadFromDisk() {
        if (!file.exists()) return
        runCatching {
            val list = sharedJson.decodeFromString<List<SongMetadataOverride>>(file.readText())
            _overrides.value = list.associateBy { it.songId }
        }
    }

    // One write for the whole batch, so editing many songs does not rewrite the file per song.
    suspend fun saveOverrides(overrides: List<SongMetadataOverride>) = withContext(Dispatchers.IO) {
        writeMutex.withLock {
            val updated = _overrides.value + overrides.associateBy { it.songId }
            _overrides.value = updated
            persist(updated)
        }
    }

    suspend fun removeOverrides(songIds: Collection<String>) = withContext(Dispatchers.IO) {
        writeMutex.withLock {
            val updated = _overrides.value - songIds.toSet()
            if (updated.size != _overrides.value.size) {
                _overrides.value = updated
                persist(updated)
            }
        }
    }

    suspend fun changeSongIds(newId: (String) -> String) = withContext(Dispatchers.IO) {
        writeMutex.withLock {
            val updated = _overrides.value.values.map { it.copy(songId = newId(it.songId)) }.associateBy { it.songId }
            if (updated != _overrides.value) {
                write(updated)
                _overrides.value = updated
            }
        }
    }

    private fun persist(overrides: Map<String, SongMetadataOverride>) {
        runCatching { write(overrides) }
    }

    private fun write(overrides: Map<String, SongMetadataOverride>) {
        val tempFile = File(file.parentFile, "${file.name}.tmp")
        tempFile.writeText(sharedJson.encodeToString(overrides.values.toList()))
        if (!tempFile.renameTo(file)) {
            tempFile.copyTo(file, overwrite = true)
            tempFile.delete()
        }
    }

    fun hasOverride(songId: String): Boolean = _overrides.value.containsKey(songId)

    fun applyTo(song: Song): Song {
        val ov = _overrides.value[song.id] ?: return song
        return song.copy(
            title = ov.title?.ifBlank { null } ?: song.title,
            artist = ov.artist?.ifBlank { null } ?: song.artist,
            album = ov.album?.ifBlank { null } ?: song.album,
            releaseYear = if (ov.releaseYearSet) ov.releaseYear else (ov.releaseYear ?: song.releaseYear),
            genres = ov.genres ?: song.genres
        )
    }

    fun applyTo(songs: List<Song>): List<Song> {
        if (_overrides.value.isEmpty()) return songs
        return songs.map { applyTo(it) }
    }

    companion object {
        @Volatile private var instance: SongMetadataOverridesRepository? = null

        fun getInstance(context: Context): SongMetadataOverridesRepository =
            instance ?: synchronized(this) {
                instance ?: SongMetadataOverridesRepository(context.applicationContext).also { instance = it }
            }
    }
}

/** Changed fields from the editor; null (or yearEdited = false) leaves that field as it was. */
internal data class TagEdits(
    val title: String? = null,
    val artist: String? = null,
    val album: String? = null,
    val genres: List<String>? = null,
    val yearEdited: Boolean = false,
    val year: Int? = null
)

internal fun applyTagEdits(song: Song, existing: SongMetadataOverride?, edits: TagEdits): Pair<SongMetadataOverride, Song> {
    val updated = song.copy(
        title = edits.title?.trim()?.ifBlank { null } ?: song.title,
        artist = edits.artist?.trim()?.ifBlank { null } ?: song.artist,
        album = edits.album?.trim()?.ifBlank { null } ?: song.album,
        genres = edits.genres ?: song.genres,
        releaseYear = if (edits.yearEdited) edits.year else song.releaseYear
    )
    // Only edited fields are overridden, so a later rescan still shows changes to the rest of the file's tags.
    val override = SongMetadataOverride(
        songId = song.id,
        title = edits.title?.let { updated.title } ?: existing?.title,
        artist = edits.artist?.let { updated.artist } ?: existing?.artist,
        album = edits.album?.let { updated.album } ?: existing?.album,
        releaseYear = if (edits.yearEdited) updated.releaseYear else existing?.releaseYear,
        releaseYearSet = edits.yearEdited || existing?.releaseYearSet == true,
        genres = edits.genres ?: existing?.genres,
        originalTitle = existing?.originalTitle ?: song.title,
        originalArtist = existing?.originalArtist ?: song.artist,
        originalAlbum = existing?.originalAlbum ?: song.album,
        originalReleaseYear = if (existing != null) existing.originalReleaseYear else song.releaseYear,
        originalGenres = existing?.originalGenres ?: song.genres
    )
    return override to updated
}
