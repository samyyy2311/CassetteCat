package `in`.caffeinelabs.cassettecat.ui.components

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import `in`.caffeinelabs.cassettecat.data.library.FolderFilterMode
import `in`.caffeinelabs.cassettecat.data.library.LibraryFolderRepository
import `in`.caffeinelabs.cassettecat.ui.screens.onboarding.OnboardingPermissions
import `in`.caffeinelabs.cassettecat.ui.util.openSettings

private val MUSIC_PERMISSION = OnboardingPermissions.required().first()

private fun canReadMusic(context: Context) =
    ContextCompat.checkSelfPermission(context, MUSIC_PERMISSION) == PackageManager.PERMISSION_GRANTED

/** Null when there's nothing to ask for, including when no music from this phone is wanted. */
@Composable
fun rememberMusicAccessRequest(onGranted: () -> Unit): (() -> Unit)? {
    val context = LocalContext.current
    val activity = LocalActivity.current
    val folders by remember { LibraryFolderRepository(context).folderFilterConfig }.collectAsStateWithLifecycle(null)
    var granted by remember { mutableStateOf(canReadMusic(context)) }
    var couldExplain by remember { mutableStateOf(false) }
    fun noticeAccess() {
        if (!granted && canReadMusic(context)) {
            granted = true
            onGranted()
        }
    }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { allowed ->
        noticeAccess()
        // Android stops asking after the second no; only the settings page can change it then.
        val blocked = !allowed && !couldExplain && activity?.shouldShowRequestPermissionRationale(MUSIC_PERMISSION) == false
        if (blocked) {
            openSettings(context, Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null)))
        }
    }
    LifecycleResumeEffect(Unit) {
        noticeAccess()
        onPauseOrDispose {}
    }
    if (granted || (folders?.mode ?: FolderFilterMode.OFF) == FolderFilterMode.OFF) return null
    return {
        couldExplain = activity?.shouldShowRequestPermissionRationale(MUSIC_PERMISSION) == true
        launcher.launch(MUSIC_PERMISSION)
    }
}
