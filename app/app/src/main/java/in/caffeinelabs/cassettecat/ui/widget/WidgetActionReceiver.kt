@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package `in`.caffeinelabs.cassettecat.ui.widget

import android.os.Looper
import android.os.Handler
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.core.content.ContextCompat
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionToken
import `in`.caffeinelabs.cassettecat.data.playback.PlaybackService

/** Uses the media session, which Android allows from the background, unlike starting the service. */
class WidgetActionReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        val pending = goAsync()
        // A receiver's own context may not bind to services.
        val appContext = context.applicationContext
        val token = SessionToken(appContext, ComponentName(appContext, PlaybackService::class.java))
        val future = MediaController.Builder(appContext, token).buildAsync()
        var finished = false
        val finish = Runnable {
            if (!finished) {
                finished = true
                MediaController.releaseFuture(future)
                pending.finish()
            }
        }
        // Android stops waiting ten seconds after the tap.
        Handler(Looper.getMainLooper()).postDelayed(finish, TIMEOUT_MS)
        future.addListener({
            val controller = runCatching { future.get() }.getOrNull()
            if (action == ACTION_LIKE && controller != null) {
                // Letting go sooner closes the service before the like is saved.
                controller.sendCustomCommand(SessionCommand(PlaybackService.ACTION_CUSTOM_FAVORITE, Bundle.EMPTY), Bundle.EMPTY)
                    .addListener(finish, ContextCompat.getMainExecutor(appContext))
            } else {
                try {
                    controller?.let { perform(it, action) }
                } finally {
                    finish.run()
                }
            }
        }, ContextCompat.getMainExecutor(appContext))
    }

    private fun perform(controller: MediaController, action: String) {
        when (action) {
            ACTION_NEXT -> controller.seekToNext()
            ACTION_PREVIOUS -> controller.seekToPrevious()
            ACTION_SHUFFLE -> controller.shuffleModeEnabled = !controller.shuffleModeEnabled
            ACTION_REPEAT -> controller.repeatMode = nextRepeatMode(controller.repeatMode)
        }
    }

    companion object {
        private const val TIMEOUT_MS = 7_000L
        const val ACTION_NEXT = "in.caffeinelabs.cassettecat.widget.NEXT"
        const val ACTION_PREVIOUS = "in.caffeinelabs.cassettecat.widget.PREVIOUS"
        const val ACTION_SHUFFLE = "in.caffeinelabs.cassettecat.widget.SHUFFLE"
        const val ACTION_REPEAT = "in.caffeinelabs.cassettecat.widget.REPEAT"
        const val ACTION_LIKE = "in.caffeinelabs.cassettecat.widget.LIKE"
    }
}

internal fun nextRepeatMode(mode: Int): Int = when (mode) {
    Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
    Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
    else -> Player.REPEAT_MODE_OFF
}
