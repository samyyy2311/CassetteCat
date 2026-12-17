package `in`.caffeinelabs.cassettecat.ui.screens.onboarding

import android.app.Application
import android.net.Uri
import android.widget.Toast
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import `in`.caffeinelabs.cassettecat.R
import `in`.caffeinelabs.cassettecat.data.library.FolderFilterConfig
import `in`.caffeinelabs.cassettecat.data.library.FolderFilterMode
import `in`.caffeinelabs.cassettecat.data.library.LibraryFolderRepository
import `in`.caffeinelabs.cassettecat.data.library.resolveFolderPath
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class LibraryScanViewModel(app: Application) : AndroidViewModel(app) {
    private val repository = LibraryFolderRepository(app)

    val config: StateFlow<FolderFilterConfig> =
        repository.folderFilterConfig.stateIn(viewModelScope, SharingStarted.Eagerly, FolderFilterConfig())

    fun setMode(mode: FolderFilterMode) = update { it.copy(mode = mode) }

    fun addFolder(treeUri: Uri) {
        val path = resolveFolderPath(getApplication(), treeUri)
        if (path == null) {
            Toast.makeText(getApplication(), R.string.scan_folder_unsupported, Toast.LENGTH_LONG).show()
            return
        }
        update { it.copy(folders = it.folders + path) }
    }

    fun removeFolder(path: String) = update { it.copy(folders = it.folders - path) }

    private fun update(change: (FolderFilterConfig) -> FolderFilterConfig) {
        viewModelScope.launch { withContext(NonCancellable) { repository.updateFolderFilter(change) } }
    }

    fun finish(onSaved: () -> Unit) {
        viewModelScope.launch {
            // Changes are saved in order, so this one waits for the folders picked just before.
            repository.updateFolderFilter { it }
            val saved = repository.folderFilterConfig.first()
            if (saved.mode != FolderFilterMode.WHITELIST || saved.folders.isNotEmpty()) onSaved()
        }
    }

    fun skip(onSkipped: () -> Unit) {
        viewModelScope.launch {
            repository.setFolderFilter(FolderFilterConfig())
            onSkipped()
        }
    }
}
