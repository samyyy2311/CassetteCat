@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package `in`.caffeinelabs.cassettecat.data.download

import androidx.media3.exoplayer.scheduler.PlatformScheduler
import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Intent
import androidx.media3.exoplayer.offline.Download
import androidx.media3.exoplayer.offline.DownloadManager
import androidx.media3.exoplayer.offline.DownloadNotificationHelper
import androidx.media3.exoplayer.offline.DownloadService
import androidx.media3.exoplayer.scheduler.Scheduler
import com.composables.icons.lucide.R
import `in`.caffeinelabs.cassettecat.MainActivity
import `in`.caffeinelabs.cassettecat.R as AppR
import `in`.caffeinelabs.cassettecat.data.streaming.blackoutActive

private const val NOTIFICATION_ID = 2
private const val SUMMARY_NOTIFICATION_ID = 3
// Away from the ids other background work in the app counts up from zero.
private const val SCHEDULER_JOB_ID = 1_000_000
private const val CHANNEL_ID = "cassettecat_downloads"

class SongDownloadService : DownloadService(
    NOTIFICATION_ID,
    DownloadService.DEFAULT_FOREGROUND_NOTIFICATION_UPDATE_INTERVAL,
    CHANNEL_ID,
    AppR.string.download_channel_name,
    0
) {
    private val notificationHelper by lazy { DownloadNotificationHelper(this, CHANNEL_ID) }

    // The last outcome of each song, so a failed one that's retried and finishes counts as finished.
    private val outcomes = mutableMapOf<String, Int>()
    private val summary = object : DownloadManager.Listener {
        override fun onDownloadChanged(downloadManager: DownloadManager, download: Download, finalException: Exception?) {
            if (download.state == Download.STATE_COMPLETED || download.state == Download.STATE_FAILED) {
                outcomes[download.request.id] = download.state
            }
        }

        // Once for the whole batch, as the progress notification goes when it ends.
        override fun onIdle(downloadManager: DownloadManager) {
            // Also idle while songs wait for a network or are paused, which isn't the batch ending.
            if (outcomes.isEmpty() || downloadManager.currentDownloads.isNotEmpty()) return
            val failed = outcomes.values.count { it == Download.STATE_FAILED }
            val finished = outcomes.size - failed
            val open = PendingIntent.getActivity(
                this@SongDownloadService, 0, Intent(this@SongDownloadService, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE
            )
            val notification = if (failed > 0) {
                notificationHelper.buildDownloadFailedNotification(
                    this@SongDownloadService, R.drawable.lucide_ic_download, open,
                    resources.getQuantityString(AppR.plurals.notification_downloads_failed, failed, failed)
                )
            } else {
                notificationHelper.buildDownloadCompletedNotification(
                    this@SongDownloadService, R.drawable.lucide_ic_download, open,
                    resources.getQuantityString(AppR.plurals.notification_downloads_finished, finished, finished)
                )
            }
            getSystemService(NotificationManager::class.java).notify(SUMMARY_NOTIFICATION_ID, notification)
            outcomes.clear()
        }
    }

    override fun onCreate() {
        super.onCreate()
        // Starting the service resumes every download, even when it was only started to remove one.
        if (blackoutActive) downloadManager.pauseDownloads()
        downloadManager.addListener(summary)
    }

    override fun onDestroy() {
        downloadManager.removeListener(summary)
        super.onDestroy()
    }

    override fun getDownloadManager(): DownloadManager = SongDownloadRepository.getInstance(this).downloadManager

    // Starts downloads waiting for a network again once the app is gone. Only asked for before Android 12, which doesn't
    // let a service start from the background.
    override fun getScheduler(): Scheduler = PlatformScheduler(this, SCHEDULER_JOB_ID)

    override fun getForegroundNotification(downloads: MutableList<Download>, notMetRequirements: Int): Notification =
        notificationHelper.buildProgressNotification(
            this,
            R.drawable.lucide_ic_download,
            null,
            null,
            downloads,
            notMetRequirements
        )
}
