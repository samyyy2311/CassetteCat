package `in`.caffeinelabs.cassettecat.data.library

import `in`.caffeinelabs.cassettecat.data.readable
import `in`.caffeinelabs.cassettecat.data.savedCovers
import android.content.Context
import android.net.Uri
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

private val Context.folderCoverDataStore by preferencesDataStore(name = "folder_covers", corruptionHandler = resetWhenDamaged)
private val savedFolderCovers = savedCovers("folder_covers_json")

class FolderCoverRepository private constructor(private val context: Context) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    val folderCovers: StateFlow<Map<String, String>> = context.folderCoverDataStore.readable()
        .map(savedFolderCovers::read)
        .stateIn(scope, SharingStarted.Eagerly, emptyMap())

    fun getCoverPath(folderPath: String): String? = folderCovers.value[folderPath]

    suspend fun replaceCover(storage: FolderCoverStorage, folderPath: String, sourceUri: Uri) {
        val newPath = storage.save(folderPath, sourceUri) ?: return
        var replaced: String? = null
        var stored = false
        try {
            replaced = setCover(folderPath, newPath)
            stored = true
        } finally {
            if (!stored) storage.delete(newPath)
        }
        if (replaced != null && replaced != newPath) storage.delete(replaced)
    }

    // Read in the same edit, so a quick second pick deletes the right file.
    private suspend fun setCover(folderPath: String, coverPath: String): String? {
        var previous: String? = null
        context.folderCoverDataStore.edit { prefs ->
            val current = savedFolderCovers.read(prefs)
            previous = current[folderPath]
            savedFolderCovers.write(prefs, current + (folderPath to coverPath))
        }
        return previous
    }

    suspend fun clearCover(folderPath: String) {
        context.folderCoverDataStore.edit { prefs ->
            val current = savedFolderCovers.read(prefs)
            savedFolderCovers.write(prefs, current - folderPath)
        }
    }

    companion object {
        @Volatile private var instance: FolderCoverRepository? = null

        fun getInstance(context: Context): FolderCoverRepository =
            instance ?: synchronized(this) {
                instance ?: FolderCoverRepository(context.applicationContext).also { instance = it }
            }
    }
}
