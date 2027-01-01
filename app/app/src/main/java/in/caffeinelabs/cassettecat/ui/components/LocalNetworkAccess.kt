package `in`.caffeinelabs.cassettecat.ui.components

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.ManagedActivityResultLauncher
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import `in`.caffeinelabs.cassettecat.data.streaming.isOnHomeNetwork
import `in`.caffeinelabs.cassettecat.ui.util.openSettings
import kotlinx.coroutines.CompletableDeferred

/** Android 17 and newer block computers, servers and rooms on the same Wi-Fi until this is allowed. */
class LocalNetworkAccess internal constructor(private val context: Context, private val activity: Activity?) {
    internal lateinit var launcher: ManagedActivityResultLauncher<String, Boolean>
    private var answer: CompletableDeferred<Boolean>? = null

    internal fun answered(allowed: Boolean) {
        answer?.complete(allowed)
    }

    /**
     * Asks when it's still needed, and returns whether that allowed it just now. With [orSettings], opens the app's
     * settings when Android no longer shows the question.
     */
    suspend fun ask(orSettings: Boolean = false): Boolean {
        if (!blocked()) return false
        // A second tap shares the question already on screen.
        answer?.takeIf { it.isActive }?.let { return it.await() }
        val couldExplain = shouldExplain()
        val asked = CompletableDeferred<Boolean>().also { answer = it }
        launcher.launch(Manifest.permission.ACCESS_LOCAL_NETWORK)
        val allowed = asked.await()
        if (!allowed && orSettings && !couldExplain && !shouldExplain()) {
            openSettings(context, Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null)))
        }
        return allowed
    }

    /** [ask], only when one of [servers] is on the home network. */
    suspend fun askFor(servers: List<String>, orSettings: Boolean = false): Boolean =
        blocked() && servers.any { isOnHomeNetwork(it) } && ask(orSettings)

    private fun blocked() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.CINNAMON_BUN &&
        ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_LOCAL_NETWORK) != PackageManager.PERMISSION_GRANTED

    private fun shouldExplain() = activity?.shouldShowRequestPermissionRationale(Manifest.permission.ACCESS_LOCAL_NETWORK) == true
}

@Composable
fun rememberLocalNetworkAccess(): LocalNetworkAccess {
    val context = LocalContext.current
    val activity = LocalActivity.current
    val access = remember(context, activity) { LocalNetworkAccess(context, activity) }
    access.launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission(), access::answered)
    return access
}
