package app.phototriage

import android.Manifest
import app.phototriage.access.AccessLevel
import app.phototriage.access.PhotoAccess
import app.phototriage.locale.AppLanguage
import app.phototriage.media.BackupNames
import app.phototriage.media.MediaQueries
import app.phototriage.media.ReviewWindow
import app.phototriage.media.SecRange
import app.phototriage.media.SourceKind
import app.phototriage.reminder.ReminderScheduler
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Duration
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.ZonedDateTime

class LogicTest {
    @Test
    fun permissions_perAndroidVersion() {
        assertArrayEquals(arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE), PhotoAccess.permissionsToRequest(30))
        assertArrayEquals(
            arrayOf(Manifest.permission.READ_MEDIA_IMAGES, Manifest.permission.READ_MEDIA_VIDEO),
            PhotoAccess.permissionsToRequest(33),
        )
        assertArrayEquals(
            arrayOf(
                Manifest.permission.READ_MEDIA_IMAGES,
                Manifest.permission.READ_MEDIA_VIDEO,
                Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED,
            ),
            PhotoAccess.permissionsToRequest(34),
        )
    }

    @Test
    fun videosMissing_onlyWhenPhotosAreAllowedButVideosNot() {
        val photosOnly = setOf(Manifest.permission.READ_MEDIA_IMAGES)
        assertTrue(PhotoAccess.videosMissing(34) { it in photosOnly })
        assertFalse(PhotoAccess.videosMissing(34) { it in photosOnly + Manifest.permission.READ_MEDIA_VIDEO })
        // Partial access: the picked videos are visible already.
        assertFalse(PhotoAccess.videosMissing(34) { it == Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED })
        // Android 11–12: one storage permission covers both.
        assertFalse(PhotoAccess.videosMissing(30) { it == Manifest.permission.READ_EXTERNAL_STORAGE })
    }

    @Test
    fun accessLevel_partialOnAndroid14() {
        val partial = setOf(Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED)
        assertEquals(AccessLevel.PARTIAL, PhotoAccess.levelFor(34) { it in partial })
        assertEquals(AccessLevel.FULL, PhotoAccess.levelFor(34) { true })
        assertEquals(AccessLevel.NONE, PhotoAccess.levelFor(34) { false })
        assertEquals(AccessLevel.FULL, PhotoAccess.levelFor(30) { it == Manifest.permission.READ_EXTERNAL_STORAGE })
        assertEquals(AccessLevel.FULL, PhotoAccess.levelFor(33) { it == Manifest.permission.READ_MEDIA_IMAGES })
    }

    @Test
    fun selection_usesDateAdded_andExcludesBackupAlbumAndOwnFiles() {
        val sel = MediaQueries.reviewSelection(ReviewWindow(listOf(SecRange(100), SecRange(10, 20))), "pkg", maxIdInclusive = 9)
        assertTrue(sel.sql.contains("date_added >= ?"))
        assertFalse(sel.sql.contains("datetaken"))
        assertTrue(sel.sql.contains("relative_path NOT LIKE ?"))
        assertTrue(sel.sql.contains("owner_package_name != ?"))
        assertArrayEquals(arrayOf("100", "10", "20", "Pictures/Yedeklenecekler/%", "pkg", "9"), sel.args)
    }

    @Test
    fun backupFolder_isTheSameInEveryLanguage() {
        assertEquals("Pictures/Yedeklenecekler/", MediaQueries.BACKUP_RELATIVE_PATH)
    }

    @Test
    fun uniqueNames_neverOverwrite() {
        assertEquals("a.jpg", BackupNames.unique("a.jpg", emptySet()))
        assertEquals("a (2).jpg", BackupNames.unique("a.jpg", setOf("A.JPG")))
        assertEquals("a (3).jpg", BackupNames.unique("a.jpg", setOf("a.jpg", "a (2).jpg")))
        assertEquals("noext (2)", BackupNames.unique("noext", setOf("noext")))
    }

    @Test
    fun sourceKinds() {
        assertEquals(SourceKind.CAMERA, SourceKind.classify("DCIM/Camera/", "Camera"))
        assertEquals(SourceKind.WHATSAPP, SourceKind.classify("Android/media/com.whatsapp/WhatsApp/Media/WhatsApp Images/", null))
        assertEquals(SourceKind.SCREENSHOTS, SourceKind.classify("DCIM/Screenshots/", "Screenshots"))
        assertEquals(SourceKind.SCREENSHOTS, SourceKind.classify("Pictures/Screenshots/", null))
        assertEquals(SourceKind.DOWNLOADS, SourceKind.classify("Download/", "Download"))
        assertEquals(SourceKind.OTHER, SourceKind.classify("Pictures/Telegram/", "Telegram"))
        assertEquals(SourceKind.OTHER, SourceKind.classify(null, null))
    }

    @Test
    fun reminderDelay_nextOccurrence() {
        val zone = ZoneId.of("Europe/Berlin")
        val now = ZonedDateTime.of(2026, 12, 10, 19, 30, 0, 0, zone)
        assertEquals(Duration.ofMinutes(30), ReminderScheduler.initialDelay(now, 20, 0))
        assertEquals(Duration.ofHours(23).plusMinutes(30), ReminderScheduler.initialDelay(now, 19, 0))
    }

    @Test
    fun languageTags() {
        assertEquals(AppLanguage.GERMAN, AppLanguage.fromTag("de-DE"))
        assertEquals(AppLanguage.TURKISH, AppLanguage.fromTag("tr"))
        assertEquals(AppLanguage.SYSTEM, AppLanguage.fromTag("fr"))
    }
}
