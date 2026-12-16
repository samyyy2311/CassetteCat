package `in`.caffeinelabs.cassettecat.ui.util

import android.Manifest
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import `in`.caffeinelabs.cassettecat.data.library.Song
import java.io.File

/** Deletes a song's file, asking for permission where Android needs it, then calls [onFinished]. */
@Composable
fun rememberSongDeleter(onFinished: () -> Unit): (Song) -> Unit {
    val resolver = LocalContext.current.contentResolver
    // Saved, as Android can close the app's screen while its own question is open.
    var pendingUri by rememberSaveable { mutableStateOf<Uri?>(null) }
    var pendingPath by rememberSaveable { mutableStateOf<String?>(null) }
    val systemDelete = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { onFinished() }
    val storagePermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        val uri = pendingUri
        if (granted && uri != null) {
            runCatching { resolver.delete(uri, null, null) }
            // Android 10 can drop the song from its list and still leave the file.
            pendingPath?.let { File(it).delete() }
        }
        pendingUri = null
        pendingPath = null
        onFinished()
    }
    return { song ->
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val request = MediaStore.createDeleteRequest(resolver, listOf(song.contentUri))
            systemDelete.launch(IntentSenderRequest.Builder(request.intentSender).build())
        } else {
            pendingUri = song.contentUri
            pendingPath = song.filePath
            storagePermission.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
        }
    }
}
