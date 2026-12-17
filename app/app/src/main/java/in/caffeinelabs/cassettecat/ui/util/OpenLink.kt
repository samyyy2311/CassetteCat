package `in`.caffeinelabs.cassettecat.ui.util

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.provider.Settings
import android.widget.Toast
import androidx.core.net.toUri
import `in`.caffeinelabs.cassettecat.R

const val DISCORD_INVITE_URL = "https://discord.gg/5Ejyj72uUk"

fun openSettings(context: Context, page: Intent) {
    try {
        context.startActivity(page)
    } catch (e: ActivityNotFoundException) {
        runCatching { context.startActivity(Intent(Settings.ACTION_SETTINGS)) }
            .onFailure { Toast.makeText(context, R.string.open_settings_failed, Toast.LENGTH_LONG).show() }
    }
}

/** Some phones without Google apps have no browser. */
fun openLink(context: Context, url: String) {
    try {
        context.startActivity(Intent(Intent.ACTION_VIEW, url.toUri()))
    } catch (e: ActivityNotFoundException) {
        Toast.makeText(context, R.string.open_link_no_app, Toast.LENGTH_LONG).show()
    }
}
