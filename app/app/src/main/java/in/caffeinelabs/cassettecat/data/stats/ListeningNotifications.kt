package `in`.caffeinelabs.cassettecat.data.stats

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.composables.icons.lucide.R
import `in`.caffeinelabs.cassettecat.AppShortcutAction
import `in`.caffeinelabs.cassettecat.BuildConfig
import `in`.caffeinelabs.cassettecat.MainActivity
import `in`.caffeinelabs.cassettecat.data.settings.AppPreferencesRepository
import `in`.caffeinelabs.cassettecat.data.settings.ExternalService
import `in`.caffeinelabs.cassettecat.data.settings.ServiceSettingsRepository
import `in`.caffeinelabs.cassettecat.data.update.UpdateCheckResult
import `in`.caffeinelabs.cassettecat.data.update.markUpdateNotified
import `in`.caffeinelabs.cassettecat.data.update.updateToNotify
import `in`.caffeinelabs.cassettecat.ui.screens.stats.MIN_REWIND_MS
import `in`.caffeinelabs.cassettecat.ui.screens.stats.RecordPeriod
import `in`.caffeinelabs.cassettecat.ui.screens.stats.dueRewind
import java.text.NumberFormat
import java.time.DayOfWeek
import java.time.Duration
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.TextStyle
import java.util.Locale
import kotlinx.coroutines.flow.first
import `in`.caffeinelabs.cassettecat.R as AppR

private const val REWIND_CHANNEL = "rewind"
private const val WEEKLY_CHANNEL = "weekly_recap"
private const val UPDATE_CHANNEL = "app_updates"
private const val REWIND_NOTIFICATION = 10
private const val WEEKLY_NOTIFICATION = 11
private const val UPDATE_NOTIFICATION = 13
private const val SEND_AT_HOUR = 18

fun scheduleListeningNotifications(context: Context) {
    val manager = context.getSystemService(NotificationManager::class.java)
    manager.createNotificationChannels(
        listOf(
            NotificationChannel(REWIND_CHANNEL, context.getString(AppR.string.notification_channel_rewind), NotificationManager.IMPORTANCE_DEFAULT)
                .apply { description = context.getString(AppR.string.notification_channel_rewind_description) },
            // Created off, so it only arrives once turned on in the system settings.
            NotificationChannel(WEEKLY_CHANNEL, context.getString(AppR.string.notification_channel_weekly), NotificationManager.IMPORTANCE_NONE)
                .apply { description = context.getString(AppR.string.notification_channel_weekly_description) }
        )
    )
    if (BuildConfig.UPDATE_CHECKS) {
        manager.createNotificationChannel(
            NotificationChannel(UPDATE_CHANNEL, context.getString(AppR.string.notification_channel_updates), NotificationManager.IMPORTANCE_LOW)
                .apply { description = context.getString(AppR.string.notification_channel_updates_description) }
        )
    }
    enqueueNextRun(context, ExistingWorkPolicy.KEEP)
}

// Each run books the next for the coming evening, as a daily period would keep a run Android delayed into the night.
private fun enqueueNextRun(context: Context, policy: ExistingWorkPolicy) {
    val now = LocalDateTime.now()
    val next = now.toLocalDate().atTime(SEND_AT_HOUR, 0).let { if (it.isAfter(now)) it else it.plusDays(1) }
    val request = OneTimeWorkRequestBuilder<ListeningNotificationWorker>().setInitialDelay(Duration.between(now, next)).build()
    WorkManager.getInstance(context).enqueueUniqueWork("listening_notifications", policy, request)
}

class ListeningNotificationWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        // Queued after this run, which it would cancel if it replaced it.
        enqueueNextRun(applicationContext, ExistingWorkPolicy.APPEND_OR_REPLACE)
        val now = LocalDateTime.now()
        if (isQuietHours()) return Result.success()
        val notifications = applicationContext.getSystemService(NotificationManager::class.java)
        if (!notifications.areNotificationsEnabled()) return Result.success()
        val preferences = AppPreferencesRepository(applicationContext)
        if (preferences.preferences.first().listeningStatsEnabled) notifyListening(now, notifications, preferences)

        if (BuildConfig.UPDATE_CHECKS && ServiceSettingsRepository(applicationContext).settings.first().isEnabled(ExternalService.GITHUB_UPDATES)) {
            val update = updateToNotify(applicationContext, BuildConfig.VERSION_NAME)
            // The check can take long enough to reach the quiet hours.
            if (update != null && !isQuietHours()) {
                notifications.notify(UPDATE_NOTIFICATION, updateNotification(update))
                markUpdateNotified(applicationContext, update.version)
            }
        }
        return Result.success()
    }

    private fun isQuietHours() = LocalDateTime.now().hour !in 9..21

    private suspend fun notifyListening(now: LocalDateTime, notifications: NotificationManager, preferences: AppPreferencesRepository) {
        val stats = ListeningStatsRepository(applicationContext)
        val period = dueRewind(now.toLocalDate())
        val rewindOn = notifications.getNotificationChannel(REWIND_CHANNEL)?.importance != NotificationManager.IMPORTANCE_NONE
        if (period != null && rewindOn && period.key != preferences.rewindNotified() && period.key != preferences.homeRewindDismissed()) {
            val prefix = if (period is RecordPeriod.InMonth) period.month.toString() else "${period.year}-"
            val months = stats.monthlyStats.first().filterKeys { it.startsWith(prefix) }.values
            val ms = months.sumOf { it.listeningMs }
            if (ms >= MIN_REWIND_MS && months.any { month -> month.songPlayCounts.values.any { it > 0 } }) {
                notifications.notify(REWIND_NOTIFICATION, rewindNotification(period, ms))
                preferences.setRewindNotified(period.key)
            }
        }

        if (now.dayOfWeek == DayOfWeek.SUNDAY && notifications.getNotificationChannel(WEEKLY_CHANNEL)?.importance != NotificationManager.IMPORTANCE_NONE) {
            val since = now.minusDays(7).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
            val week = stats.listens.first().filter { it.at >= since }
            val top = week.filter { it.counted }.groupBy { it.statsSongId }.maxByOrNull { (_, plays) -> plays.size }?.value?.first()
            val minutes = week.sumOf { it.ms } / 60_000
            if (top != null && minutes > 0) notifications.notify(WEEKLY_NOTIFICATION, weeklyNotification(minutes, top.title))
        }
    }

    private fun rewindNotification(period: RecordPeriod, ms: Long): Notification {
        val context = applicationContext
        val name = when (period) {
            is RecordPeriod.InMonth -> period.month.month.getDisplayName(TextStyle.FULL_STANDALONE, Locale.getDefault())
            else -> period.year.toString()
        }
        val minutes = (ms / 60_000).toInt()
        return NotificationCompat.Builder(context, REWIND_CHANNEL)
            .setSmallIcon(R.drawable.lucide_ic_disc_3)
            .setContentTitle(context.getString(AppR.string.notification_rewind_title, name))
            .setContentText(context.resources.getQuantityString(AppR.plurals.home_rewind_minutes, minutes, NumberFormat.getIntegerInstance().format(minutes)))
            .setContentIntent(openApp(REWIND_NOTIFICATION, AppShortcutAction.OPEN_REWIND, period.key))
            .setAutoCancel(true)
            .build()
    }

    private fun weeklyNotification(minutes: Long, topSong: String): Notification {
        val context = applicationContext
        return NotificationCompat.Builder(context, WEEKLY_CHANNEL)
            .setSmallIcon(R.drawable.lucide_ic_disc_3)
            .setContentTitle(context.getString(AppR.string.notification_weekly_title))
            .setContentText(
                context.resources.getQuantityString(
                    AppR.plurals.notification_weekly_text,
                    minutes.toInt(),
                    NumberFormat.getIntegerInstance().format(minutes),
                    topSong
                )
            )
            .setContentIntent(openApp(WEEKLY_NOTIFICATION, null))
            .setAutoCancel(true)
            .build()
    }

    private fun updateNotification(update: UpdateCheckResult.UpdateAvailable): Notification {
        val context = applicationContext
        val message = context.getString(AppR.string.update_prompt_message, update.version)
        val notes = update.notes.flatMap { it.notes }.take(5).map { "• $it" }
        return NotificationCompat.Builder(context, UPDATE_CHANNEL)
            .setSmallIcon(R.drawable.lucide_ic_download)
            .setContentTitle(context.getString(AppR.string.update_prompt_title))
            .setContentText(message)
            .setStyle(NotificationCompat.BigTextStyle().bigText((listOf(message) + notes).joinToString("\n")))
            .setContentIntent(openApp(UPDATE_NOTIFICATION, AppShortcutAction.OPEN_UPDATE))
            .setAutoCancel(true)
            .build()
    }

    private fun openApp(id: Int, action: String?, query: String? = null): PendingIntent {
        val intent = Intent(applicationContext, MainActivity::class.java).setAction(action).putExtra("query", query)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        return PendingIntent.getActivity(applicationContext, id, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    }
}
