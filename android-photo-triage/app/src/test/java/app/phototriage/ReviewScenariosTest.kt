package app.phototriage

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.phototriage.access.AccessLevel
import app.phototriage.data.AppDatabase
import app.phototriage.data.AppSettings
import app.phototriage.data.Decision
import app.phototriage.media.MediaQueries
import app.phototriage.media.SourceKind
import app.phototriage.review.Period
import app.phototriage.review.ReviewRepository
import app.phototriage.review.windowFor
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.time.LocalDate
import java.time.ZoneOffset

/** The scenarios from the requirements, on the real query, decision and backup logic. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class ReviewScenariosTest {
    private val own = "app.phototriage"
    private val day = 86_400L
    // "Today" = 2026-12-10 00:00 UTC; the tests use plain epoch seconds.
    private val today = 1_796_860_800L
    private lateinit var db: AppDatabase
    private lateinit var store: FakeMediaStore
    private lateinit var writer: FakeAlbumWriter
    private lateinit var repo: ReviewRepository

    @Before
    fun setUp() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(ctx, AppDatabase::class.java).allowMainThreadQueries().build()
        store = FakeMediaStore()
        writer = FakeAlbumWriter(store, own)
        repo = ReviewRepository(store, db, writer, own) { today * 1000 }
    }

    @After
    fun tearDown() = db.close()

    private fun settings(baseline: Long = today) = AppSettings(onboarded = true, baselineStartSec = baseline)

    private fun window(s: AppSettings = settings(), access: AccessLevel = AccessLevel.FULL) = windowFor(s, access)

    @Test
    fun firstInstall_oldArchiveDoesNotFillTheList() = runBlocking {
        // 2000 photos added over the last years, 3 today.
        repeat(2000) { i -> store.add("OLD_$i.jpg", "DCIM/Camera/", today - (i + 1) * 3_600L * 7) }
        val todays = (1..3).map { store.add("NEW_$it.jpg", "DCIM/Camera/", today + it * 60) }

        val group = repo.openGroup(window())

        assertEquals(todays.reversed(), group.ids) // newest first
    }

    @Test
    fun pickingADate_listsThatDaysPhotos_withTheirSources() = runBlocking {
        val zone = ZoneOffset.UTC
        val picked = LocalDate.ofEpochDay(today / day - 40)
        val start = picked.atStartOfDay(zone).toEpochSecond()
        val wa = store.add("wa.jpg", "Android/media/com.whatsapp/WhatsApp/Media/WhatsApp Images/", start + 100)
        val dl = store.add("dl.jpg", "Download/", start + 200)
        val cam = store.add("cam.jpg", "DCIM/Camera/", start + 300)
        store.add("dayBefore.jpg", "DCIM/Camera/", start - 10)
        store.add("dayAfter.jpg", "DCIM/Camera/", start + day)

        val w = windowFor(Period.Day(picked.toEpochDay()), settings(), AccessLevel.FULL, zone)
        val group = repo.openGroup(w)

        assertEquals(listOf(cam, dl, wa), group.ids)
        assertEquals(
            listOf(SourceKind.CAMERA, SourceKind.DOWNLOADS, SourceKind.WHATSAPP),
            group.entries.map { it.source },
        )
        // A chosen date lists every photo of that day, also ones decided before.
        repo.keep(listOf(dl))
        assertEquals(listOf(cam, dl, wa), repo.openGroup(w).ids)
    }

    @Test
    fun pickingADate_alsoFindsPhotosTakenThatDay_butAddedLater() = runBlocking {
        val zone = ZoneOffset.UTC
        val picked = LocalDate.ofEpochDay(today / day - 400)
        val start = picked.atStartOfDay(zone).toEpochSecond()
        // Taken long ago, copied to this phone later (e.g. phone transfer).
        val moved = store.add("moved.jpg", "DCIM/Camera/", today - 30 * day, dateTakenMillis = (start + 500) * 1000)
        store.add("other.jpg", "DCIM/Camera/", today - 30 * day, dateTakenMillis = (start - 500) * 1000)

        assertEquals(listOf(moved), repo.openGroup(windowFor(Period.Day(picked.toEpochDay()), settings(), AccessLevel.FULL, zone)).ids)
    }

    @Test
    fun emptyDate_explainsWhatTheAppCanSee() = runBlocking {
        val old = store.add("old.jpg", "DCIM/Camera/", today - 100 * day)
        store.add("new.jpg", "WhatsApp/Media/WhatsApp Images/", today - day, dateTakenMillis = 0)
        store.add("copy.jpg", "Pictures/Yedeklenecekler/", today)
        val stats = repo.libraryStats()
        assertEquals(2, stats.count)
        assertEquals((today - 100 * day) * 1000, stats.oldestMillis)
        assertEquals((today - day) * 1000, stats.newestMillis)
        assertEquals(listOf(old), repo.openGroup(windowFor(Period.Day((today - 100 * day) / day), settings(), AccessLevel.FULL, ZoneOffset.UTC)).ids)
    }

    @Test
    fun pickingTwoDates_listsEverythingBetweenThem() = runBlocking {
        val zone = ZoneOffset.UTC
        val from = LocalDate.ofEpochDay(today / day - 40)
        val start = from.atStartOfDay(zone).toEpochSecond()
        val first = store.add("first.jpg", "DCIM/Camera/", start + 10)
        val middle = store.add("middle.jpg", "Download/", start + day + 10)
        val last = store.add("last.jpg", "DCIM/Camera/", start + 3 * day - 10)
        store.add("before.jpg", "DCIM/Camera/", start - 10)
        store.add("after.jpg", "DCIM/Camera/", start + 3 * day + 10)

        val w = windowFor(Period.Range(from.toEpochDay(), from.toEpochDay() + 2), settings(), AccessLevel.FULL, zone)
        assertEquals(listOf(last, middle, first), repo.openGroup(w).ids)
    }

    @Test
    fun newPeriod_isTheDefault_andStartsAtInstallDay() = runBlocking {
        store.add("old.jpg", "DCIM/Camera/", today - 5 * day)
        val fresh = store.add("fresh.jpg", "DCIM/Camera/", today + 5)

        assertEquals(listOf(fresh), repo.openGroup(windowFor(Period.New, settings(), AccessLevel.FULL)).ids)
    }

    @Test
    fun oldPhotoSavedToday_isListedToday_becauseDateAddedCounts() = runBlocking {
        val taken2020 = 1_590_000_000_000L
        val savedToday = store.add("IMG-20200520-WA0001.jpg", "Android/media/com.whatsapp/WhatsApp/Media/WhatsApp Images/", today + 600, taken2020)
        // Taken today but added to the library yesterday: not in today's list.
        store.add("x.jpg", "DCIM/Camera/", today - 600, today * 1000 + 1)

        val group = repo.openGroup(window())

        assertEquals(listOf(savedToday), group.ids)
        assertEquals("WHATSAPP", store.loadItems(group.ids).single().source.name)
    }

    @Test
    fun missedDays_accumulate_untilReviewed() = runBlocking {
        val baseline = today - 3 * day // onboarding three days ago
        val d0 = store.add("d0.jpg", "DCIM/Camera/", baseline + 100)
        val d1 = store.add("d1.jpg", "Download/", baseline + day + 100)
        val d2 = store.add("d2.jpg", "Pictures/Screenshots/", baseline + 2 * day + 100)
        val d3 = store.add("d3.jpg", "Pictures/Unknown/", baseline + 3 * day + 100)
        val w = window(settings(baseline))

        // Opened only on day 0 and kept that one photo.
        repo.keep(listOf(d0))
        // App opened again without any action: nothing changes.
        repo.openGroup(w)

        assertEquals(listOf(d3, d2, d1), repo.openGroup(w).ids)
        assertEquals(3, repo.countPending(w))
    }

    @Test
    fun partialAccess_showsOnlySelectedPhotos_evenIfOlder() = runBlocking {
        val selected = store.add("picked.jpg", "DCIM/Camera/", today - 400 * day)
        store.add("hidden.jpg", "DCIM/Camera/", today + 10, visible = false)

        val group = repo.openGroup(window(access = AccessLevel.PARTIAL))

        assertEquals(listOf(selected), group.ids)
    }

    @Test
    fun trashDialogCancelled_nothingCountsAsReviewed() = runBlocking {
        val ids = (1..3).map { store.add("t$it.jpg", "DCIM/Camera/", today + it) }

        val trashed = repo.completeTrash(ids, confirmed = false)

        assertTrue(trashed.isEmpty())
        assertEquals(ids.reversed(), repo.openGroup(window()).ids)
        ids.forEach { assertNull(db.decisions().get(it)) }
    }

    @Test
    fun trashConfirmed_recordsOnlyPhotosTheSystemReallyTrashed() = runBlocking {
        val ids = (1..3).map { store.add("t$it.jpg", "DCIM/Camera/", today + it) }
        store.trash(ids.take(2)) // what the system dialog did

        val trashed = repo.completeTrash(ids, confirmed = true)

        assertEquals(ids.take(2), trashed)
        assertEquals(listOf(ids[2]), repo.openGroup(window()).ids)
        assertEquals(Decision.TRASH, db.decisions().get(ids[0])!!.decision)
    }

    @Test
    fun videos_areListedWithPhotos_andCanBeTrashedOrPrepared() = runBlocking {
        val photo = store.add("IMG_1.jpg", "DCIM/Camera/", today + 10)
        val video = store.add("VID_1.mp4", "Android/media/com.whatsapp/WhatsApp/Media/WhatsApp Video/", today + 20, video = true, durationMs = 65_000)
        val clip = store.add("VID_2.mp4", "DCIM/Camera/", today + 30, video = true)

        val group = repo.openGroup(window())
        assertEquals(listOf(clip, video, photo), group.ids)
        assertEquals(listOf(true, true, false), group.entries.map { it.isVideo })
        assertEquals(SourceKind.WHATSAPP, group.entries[1].source)
        val item = store.loadItems(listOf(video)).single()
        assertTrue(item.isVideo)
        assertEquals(65_000L, item.durationMs)

        // Trash a video like a photo.
        store.trash(listOf(clip))
        assertEquals(listOf(clip), repo.completeTrash(listOf(clip), confirmed = true))
        // Prepare a video for backup: the copy is a video too and never shows up for review.
        val outcome = repo.prepareBackup(listOf(video))
        assertEquals(listOf(video), outcome.added)
        assertEquals(1, store.count(MediaQueries.BACKUP_RELATIVE_PATH))
        assertEquals(listOf(photo), repo.openGroup(window()).ids)
    }

    @Test
    fun sameItemPreparedTwice_isCopiedOnce() = runBlocking {
        val id = store.add("IMG_1.jpg", "DCIM/Camera/", today + 5)

        val first = repo.prepareBackup(listOf(id))
        val second = repo.prepareBackup(listOf(id, id))

        assertEquals(listOf(id), first.added)
        assertEquals(listOf(id), second.alreadyInAlbum)
        assertEquals(1, writer.copies)
        assertEquals(1, store.count(MediaQueries.BACKUP_RELATIVE_PATH))
    }

    @Test
    fun twoDifferentPhotosWithSameName_areBothKept() = runBlocking {
        val a = store.add("IMG_0001.jpg", "DCIM/Camera/", today + 5)
        val b = store.add("IMG_0001.jpg", "Download/", today + 6, size = 2000)

        val outcome = repo.prepareBackup(listOf(a, b))

        assertEquals(listOf(a, b), outcome.added)
        assertEquals(setOf("IMG_0001.jpg", "IMG_0001 (2).jpg"), store.namesIn(MediaQueries.BACKUP_RELATIVE_PATH))
    }

    @Test
    fun backupAlbumCopies_neverShowUpForReview() = runBlocking {
        val id = store.add("IMG_1.jpg", "DCIM/Camera/", today + 5)
        repo.prepareBackup(listOf(id))
        // Also a file someone else put into the album folder.
        store.add("other.jpg", MediaQueries.BACKUP_RELATIVE_PATH, today + 50)

        assertTrue(repo.openGroup(window()).ids.isEmpty())
    }

    @Test
    fun failedCopy_isNotReviewed_andCanBeRetried() = runBlocking {
        val id = store.add("IMG_1.jpg", "DCIM/Camera/", today + 5)
        writer.failNext = ioFailure()

        val failed = repo.prepareBackup(listOf(id))

        assertEquals(listOf(id), failed.failed)
        assertNull(db.decisions().get(id))
        assertEquals(0, store.count(MediaQueries.BACKUP_RELATIVE_PATH))
        assertEquals(listOf(id), repo.openGroup(window()).ids)

        val retry = repo.prepareBackup(listOf(id))
        assertEquals(listOf(id), retry.added)
        assertEquals(Decision.BACKUP, db.decisions().get(id)!!.decision)
    }

    @Test
    fun keepRest_appliesOnlyToTheOpenGroup_notToPhotosArrivingMeanwhile() = runBlocking {
        val a = store.add("a.jpg", "DCIM/Camera/", today + 1)
        val b = store.add("b.jpg", "DCIM/Camera/", today + 2)
        val group = repo.openGroup(window())
        val late = store.add("late.jpg", "DCIM/Camera/", today + 3) // arrives while reviewing

        repo.keep(group.ids)

        assertEquals(listOf(b, a), group.ids)
        assertEquals(1, repo.countNewSince(window(), group))
        assertEquals(listOf(late), repo.openGroup(window()).ids)
    }
}
