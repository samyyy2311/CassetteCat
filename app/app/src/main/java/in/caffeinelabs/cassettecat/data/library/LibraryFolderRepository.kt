package `in`.caffeinelabs.cassettecat.data.library

import `in`.caffeinelabs.cassettecat.data.readable
import `in`.caffeinelabs.cassettecat.data.resetWhenDamaged
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.storage.StorageManager
import android.provider.DocumentsContract
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable

private val Context.libraryFolderDataStore by preferencesDataStore(name = "library_folders", corruptionHandler = resetWhenDamaged)
private val FOLDER_MODE = stringPreferencesKey("folder_filter_mode")
private val FOLDER_PATHS = stringSetPreferencesKey("folder_filter_paths")

enum class FolderFilterMode { NONE, WHITELIST, BLACKLIST, OFF }

@Serializable
data class FolderFilterConfig(
    val mode: FolderFilterMode = FolderFilterMode.NONE,
    val folders: Set<String> = emptySet()
)

class LibraryFolderRepository(private val context: Context) {
    val folderFilterConfig: Flow<FolderFilterConfig> = context.libraryFolderDataStore.readable().map { it.folderFilter() }

    private fun Preferences.folderFilter() = FolderFilterConfig(
        mode = this[FOLDER_MODE]?.let { runCatching { FolderFilterMode.valueOf(it) }.getOrNull() }
            ?: FolderFilterMode.NONE,
        folders = this[FOLDER_PATHS] ?: emptySet()
    )

    suspend fun setFolderFilter(config: FolderFilterConfig) = updateFolderFilter { config }

    suspend fun updateFolderFilter(change: (FolderFilterConfig) -> FolderFilterConfig) {
        context.libraryFolderDataStore.edit { prefs ->
            val config = change(prefs.folderFilter())
            prefs[FOLDER_MODE] = config.mode.name
            prefs[FOLDER_PATHS] = config.folders
        }
    }
}

fun resolveFolderPath(context: Context, treeUri: Uri): String? {
    val docId = DocumentsContract.getTreeDocumentId(treeUri)
    val parts = docId.split(":", limit = 2)
    val volume = parts.getOrNull(0) ?: return null
    val relativePath = parts.getOrElse(1) { "" }

    if (volume == "primary") {
        @Suppress("DEPRECATION")
        return "${Environment.getExternalStorageDirectory().absolutePath}/$relativePath"
    }

    val storageVolume = context.getSystemService(StorageManager::class.java)?.storageVolumes?.firstOrNull { it.uuid == volume }
        ?: return null
    // Before Android 11 a volume has no path, but SD cards are always under /storage.
    val volumePath = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) storageVolume.directory?.absolutePath else "/storage/$volume"
    return volumePath?.let { "$it/$relativePath" }
}
