package app.phototriage

import android.Manifest
import android.app.AlarmManager
import android.app.Application
import android.app.NotificationManager
import android.content.Intent
import android.os.Looper
import android.provider.MediaStore
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.phototriage.reminder.Notifications
import app.phototriage.reminder.ReminderReceiver
import app.phototriage.reminder.ReminderScheduler
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowAlarmManager
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime

/** The daily reminder: an alarm at the chosen time, a notification only when something waits. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class ReminderTest {
    private val app get() = ApplicationProvider.getApplicationContext<PhotoTriageApp>()
    private val alarms get() = app.getSystemService(AlarmManager::class.java)
    private val notifications get() = app.getSystemService(NotificationManager::class.java)

    @Before
    fun setUp() {
        shadowOf(ApplicationProvider.getApplicationContext<Application>())
            .grantPermissions(Manifest.permission.READ_MEDIA_IMAGES, Manifest.permission.READ_MEDIA_VIDEO, Manifest.permission.POST_NOTIFICATIONS)
        ShadowAlarmManager.setCanScheduleExactAlarms(true)
        MediaStoreSourceTest.PhoneLikeMediaProvider.rows.clear()
        Robolectric.setupContentProvider(MediaStoreSourceTest.PhoneLikeMediaProvider::class.java, MediaStore.AUTHORITY)
        app.settings.update { it.copy(onboarded = true, baselineStartSec = 0, reminderEnabled = true, reminderHour = 20, reminderMinute = 0) }
    }

    @Test
    fun turningOn_setsAnExactAlarmForEightPm() {
        val zone = ZoneId.systemDefault()
        val now = ZonedDateTime.of(2026, 12, 10, 19, 30, 0, 0, zone)

        ReminderScheduler.schedule(app, 20, 0, now)

        val alarm = shadowOf(alarms).nextScheduledAlarm!!
        assertEquals(ZonedDateTime.of(2026, 12, 10, 20, 0, 0, 0, zone).toInstant().toEpochMilli(), alarm.triggerAtMs)
        assertEquals(AlarmManager.RTC_WAKEUP, alarm.type)
        assertTrue(alarm.isAllowWhileIdle)
    }

    @Test
    fun afterEightPm_theAlarmIsForTomorrow() {
        val zone = ZoneId.systemDefault()
        ReminderScheduler.schedule(app, 20, 0, ZonedDateTime.of(2026, 12, 10, 20, 0, 30, 0, zone))
        assertEquals(
            ZonedDateTime.of(2026, 12, 11, 20, 0, 0, 0, zone).toInstant().toEpochMilli(),
            shadowOf(alarms).nextScheduledAlarm!!.triggerAtMs,
        )
    }

    @Test
    fun turningOff_removesTheAlarm() {
        ReminderScheduler.schedule(app, 20, 0)
        ReminderScheduler.cancel(app)
        assertNull(shadowOf(alarms).nextScheduledAlarm)
    }

    @Test
    fun alarmWithPhotosWaiting_showsANotification_andSetsTomorrowsAlarm() {
        MediaStoreSourceTest.PhoneLikeMediaProvider.rows += MediaStoreSourceTest.Row(1, "DCIM/Camera/", 1_000)
        MediaStoreSourceTest.PhoneLikeMediaProvider.rows += MediaStoreSourceTest.Row(2, "Download/", 1_001, video = true)

        fire()

        val posted = waitForNotification()
        assertEquals(Notifications.CHANNEL_ID, posted.channelId)
        assertEquals(NotificationManager.IMPORTANCE_HIGH, notifications.getNotificationChannel(Notifications.CHANNEL_ID).importance)
        val next = Instant.ofEpochMilli(shadowOf(alarms).nextScheduledAlarm!!.triggerAtMs).atZone(ZoneId.systemDefault())
        assertEquals(20, next.hour)
        assertTrue(next.isAfter(ZonedDateTime.now()))
    }

    @Test
    fun alarmWithNothingWaiting_staysQuiet() {
        fire()
        Thread.sleep(500)
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue(shadowOf(notifications).allNotifications.isEmpty())
        // ...and still sets tomorrow's alarm.
        assertTrue(shadowOf(alarms).nextScheduledAlarm != null)
    }

    private fun fire() {
        app.sendBroadcast(Intent(app, ReminderReceiver::class.java).setAction(ReminderScheduler.ACTION_FIRE))
        shadowOf(Looper.getMainLooper()).idle()
    }

    private fun waitForNotification(): android.app.Notification {
        repeat(50) {
            shadowOf(notifications).allNotifications.firstOrNull()?.let { return it }
            Thread.sleep(100)
            shadowOf(Looper.getMainLooper()).idle()
        }
        error("no notification")
    }
}
