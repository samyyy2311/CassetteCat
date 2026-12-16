package `in`.caffeinelabs.cassettecat.ui.util

import android.app.Activity
import android.app.RecoverableSecurityException
import android.content.Context
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.ActivityResultLauncher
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
    val context = LocalContext.current
    // Saved, as Android can close the app's screen while its own question is open.
    var pendingUri by rememberSaveable { mutableStateOf<Uri?>(null) }
    var pendingPath by rememberSaveable { mutableStateOf<String?>(null) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { result ->
        if (result.resultCode == Activity.RESULT_OK) pendingUri?.let { retryDeleteAfterConsent(context, it, pendingPath) }
        pendingUri = null
        pendingPath = null
        onFinished()
    }
    return { song ->
        deleteSongFile(context, song, launcher) {
            pendingUri = song.contentUri
            pendingPath = song.filePath
        }
        onFinished()
    }
}

private fun deleteSongFile(
    context: Context,
    song: Song,
    recoveryLauncher: ActivityResultLauncher<IntentSenderRequest>,
    onNeedsConsentRetry: () -> Unit
) {
    val resolver = context.contentResolver
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        val pendingIntent = MediaStore.createDeleteRequest(resolver, listOf(song.contentUri))
        recoveryLauncher.launch(IntentSenderRequest.Builder(pendingIntent.intentSender).build())
        return
    }
    try {
        resolver.delete(song.contentUri, null, null)
        song.filePath?.let { File(it).delete() }
    } catch (e: SecurityException) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && e is RecoverableSecurityException) {
            onNeedsConsentRetry()
            recoveryLauncher.launch(IntentSenderRequest.Builder(e.userAction.actionIntent.intentSender).build())
        }
    }
}

private fun retryDeleteAfterConsent(context: Context, uri: Uri, filePath: String?) {
    val deletedRows = runCatching { context.contentResolver.delete(uri, null, null) }.getOrDefault(0)
    if (deletedRows > 0) {
        filePath?.let { File(it).delete() }
    }
}
