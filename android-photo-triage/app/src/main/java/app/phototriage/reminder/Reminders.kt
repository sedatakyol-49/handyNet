package app.phototriage.reminder

import android.Manifest
import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.work.WorkManager
import app.phototriage.MainActivity
import app.phototriage.PhotoTriageApp
import app.phototriage.R
import app.phototriage.access.AccessLevel
import app.phototriage.access.PhotoAccess
import app.phototriage.locale.LanguageManager
import app.phototriage.review.windowFor
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.time.Duration
import java.time.ZonedDateTime

object Notifications {
    /** High importance, so the reminder pops up on screen at the chosen time. */
    const val CHANNEL_ID = "reminder_alert"
    /** The quieter channel of earlier versions; a channel's importance cannot be raised later. */
    private const val OLD_CHANNEL_ID = "daily_reminder"
    private const val NOTIFICATION_ID = 1

    /** Creates or renames the channel in the given (localized) context's language. */
    fun ensureChannel(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java)
        manager.deleteNotificationChannel(OLD_CHANNEL_ID)
        val channel = NotificationChannel(
            CHANNEL_ID,
            context.getString(R.string.notif_channel_name),
            NotificationManager.IMPORTANCE_HIGH,
        ).apply { description = context.getString(R.string.notif_channel_desc) }
        manager.createNotificationChannel(channel)
    }

    fun canPost(context: Context): Boolean {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return false
        return NotificationManagerCompat.from(context).areNotificationsEnabled()
    }

    /** [count] waiting photos and videos; 0 only for the "try it now" button. */
    fun showReminder(context: Context, count: Int) {
        if (!canPost(context)) return
        ensureChannel(context)
        val open = PendingIntent.getActivity(
            context, 0,
            Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val text = if (count > 0) {
            context.resources.getQuantityString(R.plurals.notif_text, count, count)
        } else {
            context.getString(R.string.notif_text_none)
        }
        val n = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(context.getString(R.string.notif_title))
            .setContentText(text)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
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

/**
 * The daily reminder is an alarm at the chosen time (e.g. 20:00), set for one day at a time:
 * when it goes off it sets the next one. Exact where Android allows it, otherwise as close as
 * Android allows. Phone restarts and clock or time zone changes set it again.
 */
object ReminderScheduler {
    private const val LEGACY_WORK_NAME = "daily_reminder"
    private const val REQUEST_CODE = 20
    const val ACTION_FIRE = "app.phototriage.action.REMINDER"

    /** The next [hour]:[minute] after [now]: today if still ahead, else tomorrow. */
    fun nextTrigger(now: ZonedDateTime, hour: Int, minute: Int): ZonedDateTime {
        var next = now.withHour(hour).withMinute(minute).withSecond(0).withNano(0)
        if (!next.isAfter(now)) next = next.plusDays(1)
        return next
    }

    /** Time until the next [hour]:[minute] after [now]. */
    fun initialDelay(now: ZonedDateTime, hour: Int, minute: Int): Duration =
        Duration.between(now, nextTrigger(now, hour, minute))

    private fun pendingIntent(context: Context): PendingIntent = PendingIntent.getBroadcast(
        context, REQUEST_CODE,
        Intent(context, ReminderReceiver::class.java).setAction(ACTION_FIRE),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    fun canBeExact(context: Context): Boolean =
        Build.VERSION.SDK_INT < 31 || context.getSystemService(AlarmManager::class.java).canScheduleExactAlarms()

    fun schedule(context: Context, hour: Int, minute: Int, now: ZonedDateTime = ZonedDateTime.now()) {
        cancelLegacyWork(context)
        val at = nextTrigger(now, hour, minute).toInstant().toEpochMilli()
        val alarms = context.getSystemService(AlarmManager::class.java)
        val pi = pendingIntent(context)
        try {
            if (canBeExact(context)) {
                alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
            } else {
                alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
            }
        } catch (_: SecurityException) {
            alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
        }
    }

    fun cancel(context: Context) {
        cancelLegacyWork(context)
        context.getSystemService(AlarmManager::class.java).cancel(pendingIntent(context))
    }

    /** Sets or clears the alarm from the saved settings. */
    fun reschedule(context: Context) {
        val app = context.applicationContext as PhotoTriageApp
        val s = app.settings.current
        if (s.reminderEnabled && s.onboarded) schedule(app, s.reminderHour, s.reminderMinute) else cancel(app)
    }

    /** Earlier versions used a periodic background job. */
    private fun cancelLegacyWork(context: Context) {
        runCatching { WorkManager.getInstance(context).cancelUniqueWork(LEGACY_WORK_NAME) }
    }
}

object ReminderCheck {
    /** Photos and videos waiting since setup and not decided yet; 0 without access. */
    suspend fun pendingCount(app: PhotoTriageApp): Int {
        val settings = app.settings.current
        val access = PhotoAccess.level(app)
        if (access == AccessLevel.NONE) return 0
        return runCatching { app.repository.countPending(windowFor(settings, access)) }.getOrDefault(0)
    }

    /** At the reminder time: notify only if something is waiting. */
    suspend fun run(app: PhotoTriageApp) {
        val settings = app.settings.current
        if (!settings.reminderEnabled || !settings.onboarded) return
        val count = pendingCount(app)
        if (count > 0) Notifications.showReminder(LanguageManager.localizedContext(app, app.settings), count)
    }
}

/** The alarm went off: set tomorrow's, then notify if photos are waiting. */
class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ReminderScheduler.ACTION_FIRE) return
        val app = context.applicationContext as PhotoTriageApp
        val s = app.settings.current
        if (!s.reminderEnabled) return
        // One minute ahead, so an alarm that fires a few seconds early is not set again for today.
        ReminderScheduler.schedule(app, s.reminderHour, s.reminderMinute, ZonedDateTime.now().plusMinutes(1))
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                ReminderCheck.run(app)
            } finally {
                pending.finish()
            }
        }
    }
}

/** Alarms do not survive a restart, and a clock or time zone change moves "20:00". */
class RescheduleReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            Intent.ACTION_BOOT_COMPLETED,
            Intent.ACTION_MY_PACKAGE_REPLACED,
            Intent.ACTION_TIME_CHANGED,
            Intent.ACTION_TIMEZONE_CHANGED,
            AlarmManager.ACTION_SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED,
            -> ReminderScheduler.reschedule(context)
        }
    }
}
