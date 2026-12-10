package app.phototriage.reminder

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import app.phototriage.MainActivity
import app.phototriage.PhotoTriageApp
import app.phototriage.R
import app.phototriage.access.AccessLevel
import app.phototriage.access.PhotoAccess
import app.phototriage.locale.LanguageManager
import app.phototriage.review.windowFor
import java.time.Duration
import java.time.ZonedDateTime
import java.util.concurrent.TimeUnit

object Notifications {
    const val CHANNEL_ID = "daily_reminder"
    private const val NOTIFICATION_ID = 1

    /** Creates or renames the channel in the given (localized) context's language. */
    fun ensureChannel(context: Context) {
        val channel = NotificationChannel(
            CHANNEL_ID,
            context.getString(R.string.notif_channel_name),
            NotificationManager.IMPORTANCE_DEFAULT,
        ).apply { description = context.getString(R.string.notif_channel_desc) }
        context.getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
    }

    fun canPost(context: Context): Boolean {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return false
        return NotificationManagerCompat.from(context).areNotificationsEnabled()
    }

    fun showReminder(context: Context, count: Int) {
        if (!canPost(context)) return
        ensureChannel(context)
        val open = PendingIntent.getActivity(
            context, 0,
            Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val n = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(context.getString(R.string.notif_title))
            .setContentText(context.resources.getQuantityString(R.plurals.notif_text, count, count))
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        try {
            NotificationManagerCompat.from(context).notify(NOTIFICATION_ID, n)
        } catch (_: SecurityException) {
            // Permission withdrawn in the meantime: no reminder.
        }
    }
}

object ReminderScheduler {
    private const val WORK_NAME = "daily_reminder"

    /** Time until the next [hour]:[minute] after [now] (today if still ahead, else tomorrow). */
    fun initialDelay(now: ZonedDateTime, hour: Int, minute: Int): Duration {
        var next = now.withHour(hour).withMinute(minute).withSecond(0).withNano(0)
        if (!next.isAfter(now)) next = next.plusDays(1)
        return Duration.between(now, next)
    }

    fun schedule(context: Context, hour: Int, minute: Int) {
        val delay = initialDelay(ZonedDateTime.now(), hour, minute)
        // WorkManager runs it approximately; a reminder a few minutes late is fine.
        val request = PeriodicWorkRequestBuilder<ReminderWorker>(24, TimeUnit.HOURS)
            .setInitialDelay(delay.toMillis(), TimeUnit.MILLISECONDS)
            .build()
        WorkManager.getInstance(context)
            .enqueueUniquePeriodicWork(WORK_NAME, ExistingPeriodicWorkPolicy.CANCEL_AND_REENQUEUE, request)
    }

    fun cancel(context: Context) {
        WorkManager.getInstance(context).cancelUniqueWork(WORK_NAME)
    }
}

class ReminderWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val app = applicationContext as PhotoTriageApp
        val settings = app.settings.current
        if (!settings.reminderEnabled || !settings.onboarded) return Result.success()
        val access = PhotoAccess.level(app)
        if (access == AccessLevel.NONE) return Result.success()
        val count = runCatching { app.repository.countPending(windowFor(settings, access)) }.getOrDefault(0)
        // No photos waiting: no notification.
        if (count > 0) Notifications.showReminder(LanguageManager.localizedContext(app, app.settings), count)
        return Result.success()
    }
}
