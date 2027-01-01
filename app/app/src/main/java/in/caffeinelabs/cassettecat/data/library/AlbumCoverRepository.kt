package `in`.caffeinelabs.cassettecat.data.library

import `in`.caffeinelabs.cassettecat.data.readable
import `in`.caffeinelabs.cassettecat.data.savedCovers
import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.preferencesDataStore
import `in`.caffeinelabs.cassettecat.data.resetWhenDamaged
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

private val Context.albumCoverDataStore by preferencesDataStore(name = "album_covers", corruptionHandler = resetWhenDamaged)
private val savedAlbumCovers = savedCovers("album_covers_json")

class AlbumCoverRepository private constructor(private val context: Context) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    val albumCovers: StateFlow<Map<String, String>> = context.albumCoverDataStore.readable()
        .map(savedAlbumCovers::read)
        .stateIn(scope, SharingStarted.Eagerly, emptyMap())

    fun getCoverPath(album: String, artist: String, albumId: String = ""): String? {
        val current = albumCovers.value
        val key = albumKey(album, artist)
        return current[key]
            ?: (if (albumId.isNotBlank()) current[albumId] else null)
    }

    suspend fun setCover(album: String, artist: String, albumId: String = "", coverPath: String) {
        context.albumCoverDataStore.edit { prefs ->
            val current = savedAlbumCovers.read(prefs)
            val updated = current.toMutableMap()
            val key = albumKey(album, artist)
            updated[key] = coverPath
            if (albumId.isNotBlank()) {
                updated[albumId] = coverPath
            }
            savedAlbumCovers.write(prefs, updated)
        }
    }

    suspend fun clearCover(album: String, artist: String, albumId: String = "") {
        context.albumCoverDataStore.edit { prefs ->
            val current = savedAlbumCovers.read(prefs)
            val updated = current.toMutableMap()
            val key = albumKey(album, artist)
            updated.remove(key)
            if (albumId.isNotBlank()) {
                updated.remove(albumId)
            }
            if (album.isNotBlank()) {
                updated.remove(albumOnlyKey(album))
            }
            savedAlbumCovers.write(prefs, updated)
        }
    }

    suspend fun clearAllCovers() {
        context.albumCoverDataStore.edit { savedAlbumCovers.clear(it) }
    }

    companion object {
        fun albumKey(album: String, artist: String): String =
            "${album.trim().lowercase()}|${artist.trim().lowercase()}"

        // Old key that gave a cover to every album of that name.
        private fun albumOnlyKey(album: String): String =
            "album:${album.trim().lowercase()}"

        @Volatile private var instance: AlbumCoverRepository? = null

        fun getInstance(context: Context): AlbumCoverRepository =
            instance ?: synchronized(this) {
                instance ?: AlbumCoverRepository(context.applicationContext).also { instance = it }
            }
    }
}
