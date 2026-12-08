package `in`.caffeinelabs.cassettecat.ui.util

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.core.net.toUri
import `in`.caffeinelabs.cassettecat.R

const val DISCORD_INVITE_URL = "https://discord.gg/5Ejyj72uUk"

/** Opens [url] in the browser, or says so when the phone has none, as some phones without Google apps don't. */
fun openLink(context: Context, url: String) {
    try {
        context.startActivity(Intent(Intent.ACTION_VIEW, url.toUri()))
    } catch (e: ActivityNotFoundException) {
        Toast.makeText(context, R.string.open_link_no_app, Toast.LENGTH_LONG).show()
    }
}
