@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package `in`.caffeinelabs.cassettecat.data.download

import androidx.media3.exoplayer.scheduler.PlatformScheduler
import android.app.Notification
import android.app.NotificationManager
import androidx.core.app.NotificationCompat
import androidx.media3.exoplayer.offline.Download
import androidx.media3.exoplayer.offline.DownloadManager
import androidx.media3.exoplayer.offline.DownloadService
import androidx.media3.exoplayer.scheduler.Requirements
import androidx.media3.exoplayer.scheduler.Scheduler
import `in`.caffeinelabs.cassettecat.R as AppR
import `in`.caffeinelabs.cassettecat.data.notifications.appNotification
import `in`.caffeinelabs.cassettecat.data.streaming.blackoutActive

private const val NOTIFICATION_ID = 2
private const val SUMMARY_NOTIFICATION_ID = 3
// Clear of the ids other background work counts up from zero.
private const val SCHEDULER_JOB_ID = 1_000_000
private const val CHANNEL_ID = "cassettecat_downloads"

class SongDownloadService : DownloadService(
    NOTIFICATION_ID,
    DownloadService.DEFAULT_FOREGROUND_NOTIFICATION_UPDATE_INTERVAL,
    CHANNEL_ID,
    AppR.string.download_channel_name,
    0
) {
    private val outcomes = mutableMapOf<String, Int>()
    private val summary = object : DownloadManager.Listener {
        override fun onDownloadChanged(downloadManager: DownloadManager, download: Download, finalException: Exception?) {
            if (download.state == Download.STATE_COMPLETED || download.state == Download.STATE_FAILED) {
                outcomes[download.request.id] = download.state
            }
        }

        override fun onIdle(downloadManager: DownloadManager) {
            // Also idle while songs wait for a network or are paused.
            if (outcomes.isEmpty() || downloadManager.currentDownloads.isNotEmpty()) return
            val failed = outcomes.values.count { it == Download.STATE_FAILED }
            val finished = outcomes.size - failed
            val finishedText = resources.getQuantityString(AppR.plurals.notification_downloads_finished, finished, finished)
            val notification = if (failed > 0) {
                val failedText = resources.getQuantityString(AppR.plurals.notification_downloads_failed, failed, failed)
                appNotification(this@SongDownloadService, CHANNEL_ID, SUMMARY_NOTIFICATION_ID, failedText, finishedText.takeIf { finished > 0 })
            } else {
                appNotification(
                    this@SongDownloadService, CHANNEL_ID, SUMMARY_NOTIFICATION_ID, finishedText, getString(AppR.string.notification_downloads_ready)
                )
            }
            getSystemService(NotificationManager::class.java).notify(SUMMARY_NOTIFICATION_ID, notification.build())
            outcomes.clear()
        }
    }

    override fun onCreate() {
        super.onCreate()
        // Starting the service resumes every download, even one started only to remove.
        if (blackoutActive) downloadManager.pauseDownloads()
        downloadManager.addListener(summary)
    }

    override fun onDestroy() {
        downloadManager.removeListener(summary)
        super.onDestroy()
    }

    override fun getDownloadManager(): DownloadManager = SongDownloadRepository.getInstance(this).downloadManager

    // Only used before Android 12, which blocks starting a service from the background.
    override fun getScheduler(): Scheduler = PlatformScheduler(this, SCHEDULER_JOB_ID)

    override fun getForegroundNotification(downloads: MutableList<Download>, notMetRequirements: Int): Notification {
        val current = downloads.firstOrNull { it.state == Download.STATE_DOWNLOADING }
        val waiting = downloads.filter { it.state != Download.STATE_REMOVING }.map { it.request.id }
        // A failed song being tried again is waiting, not done.
        val done = (outcomes.keys - waiting.toSet()).size
        val total = done + waiting.size
        val title = if (current == null) getString(AppR.string.downloads_title) else getString(AppR.string.notification_downloading, done + 1, total)
        val text = when {
            current != null -> current.request.data.decodeToString()
            notMetRequirements and Requirements.NETWORK_UNMETERED != 0 -> getString(AppR.string.download_rules_held_metered)
            notMetRequirements != 0 -> getString(AppR.string.notification_downloads_waiting)
            else -> null
        }
        return appNotification(this, CHANNEL_ID, NOTIFICATION_ID, title, text)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .setOngoing(true)
            .setAutoCancel(false)
            .setOnlyAlertOnce(true)
            .apply {
                if (current != null) {
                    // Negative while the server hasn't given the song's size.
                    val percent = current.percentDownloaded.toInt()
                    setProgress(total * 100, done * 100 + percent.coerceAtLeast(0), percent < 0)
                }
            }
            .build()
    }
}
