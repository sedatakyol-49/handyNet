package app.phototriage.review

import android.database.sqlite.SQLiteFullException
import androidx.room.withTransaction
import app.phototriage.data.AppDatabase
import app.phototriage.data.AppSettings
import app.phototriage.data.BackupCopyEntity
import app.phototriage.data.Decision
import app.phototriage.data.DecisionEntity
import app.phototriage.media.AlbumWriter
import app.phototriage.media.MediaEntry
import app.phototriage.media.MediaQueries
import app.phototriage.media.MediaSource
import app.phototriage.media.ReviewWindow
import app.phototriage.media.SecRange
import app.phototriage.access.AccessLevel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.IOException
import java.time.LocalDate
import java.time.ZoneId

/**
 * One review batch: the photos that were pending when it was opened.
 * Bulk actions ("keep the rest") apply only to these ids, never to photos that arrive later.
 */
data class ReviewGroup(val maxId: Long, val entries: List<MediaEntry>) {
    val ids: List<Long> get() = entries.map { it.id }
}

/** What the date buttons on the review screen select. */
sealed interface Period {
    /** Everything added since the app was set up and not yet reviewed (missed days pile up here). */
    data object New : Period
    /** One calendar day, as local epoch day. */
    data class Day(val epochDay: Long) : Period
    /** Several calendar days, both ends included. */
    data class Range(val fromEpochDay: Long, val toEpochDay: Long) : Period
}

/** What the app can see at all, to explain an empty date. */
data class LibraryStats(val count: Int, val oldestMillis: Long, val newestMillis: Long)

data class BackupOutcome(
    val added: List<Long>,
    val alreadyInAlbum: List<Long>,
    val failed: List<Long>,
    val storageFull: Boolean,
) {
    val done: List<Long> get() = added + alreadyInAlbum
}

fun windowFor(settings: AppSettings, access: AccessLevel): ReviewWindow =
    ReviewWindow(listOf(SecRange(settings.baselineStartSec)), ignoreDates = access == AccessLevel.PARTIAL)

/** The DATE_ADDED window for a date button. A chosen day always filters by that day. */
fun windowFor(period: Period, settings: AppSettings, access: AccessLevel, zone: ZoneId = ZoneId.systemDefault()): ReviewWindow =
    when (period) {
        Period.New -> windowFor(settings, access)
        is Period.Day -> daysWindow(period.epochDay, period.epochDay, zone)
        is Period.Range -> daysWindow(period.fromEpochDay, period.toEpochDay, zone)
    }

private fun daysWindow(from: Long, to: Long, zone: ZoneId): ReviewWindow {
    val start = LocalDate.ofEpochDay(minOf(from, to)).atStartOfDay(zone).toEpochSecond()
    val end = LocalDate.ofEpochDay(maxOf(from, to)).plusDays(1).atStartOfDay(zone).toEpochSecond()
    return ReviewWindow(listOf(SecRange(start, end)), matchCaptureDate = true, includeDecided = true)
}

class ReviewRepository(
    private val source: MediaSource,
    private val db: AppDatabase,
    private val writer: AlbumWriter,
    private val ownPackage: String,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val decisions = db.decisions()
    private val copies = db.backupCopies()
    private val backupLock = Mutex()

    /** Pending = in the window and never decided. Nothing depends on "last opened". */
    suspend fun openGroup(window: ReviewWindow): ReviewGroup {
        val maxId = source.maxId()
        val entries = source.queryEntries(MediaQueries.reviewSelection(window, ownPackage, maxIdInclusive = maxId))
        if (window.includeDecided) return ReviewGroup(maxId, entries)
        val pending = undecided(entries.map { it.id }).toHashSet()
        return ReviewGroup(maxId, entries.filter { it.id in pending })
    }

    /** All photos the app can read (any date), excluding the backup album. */
    suspend fun libraryStats(): LibraryStats {
        val dates = source.queryDates(MediaQueries.reviewSelection(ReviewWindow(emptyList(), ignoreDates = true), ownPackage)).filter { it > 0 }
        return LibraryStats(dates.size, dates.minOrNull() ?: 0, dates.maxOrNull() ?: 0)
    }

    suspend fun countPending(window: ReviewWindow): Int =
        undecided(source.queryIds(MediaQueries.reviewSelection(window, ownPackage))).size

    /** Photos that arrived after [group] was opened and are still pending. */
    suspend fun countNewSince(window: ReviewWindow, group: ReviewGroup): Int =
        undecided(source.queryIds(MediaQueries.reviewSelection(window, ownPackage, minIdExclusive = group.maxId))).size

    suspend fun undecided(ids: List<Long>): List<Long> {
        if (ids.isEmpty()) return ids
        val decided = HashSet<Long>()
        for (chunk in ids.chunked(500)) decided += decisions.decidedAmong(chunk)
        return ids.filterNot { it in decided }
    }

    suspend fun keep(ids: List<Long>) {
        val now = clock()
        decisions.insertIfAbsent(ids.map { DecisionEntity(it, Decision.KEEP, now) })
    }

    /**
     * Called with the result of the system trash dialog. If the user cancelled, nothing is
     * recorded and the photos stay pending. Otherwise only photos that really left the
     * visible library are recorded as trashed. Returns the trashed ids.
     */
    suspend fun completeTrash(ids: List<Long>, confirmed: Boolean): List<Long> {
        if (!confirmed || ids.isEmpty()) return emptyList()
        var stillVisible = source.visibleIds(ids)
        // The system may finish moving to the trash just after the dialog returns.
        var tries = 0
        while (stillVisible.isNotEmpty() && tries < 5) {
            delay(200)
            stillVisible = source.visibleIds(ids)
            tries++
        }
        val trashed = ids.filterNot { it in stillVisible }
        val now = clock()
        decisions.upsert(trashed.map { DecisionEntity(it, Decision.TRASH, now) })
        return trashed
    }

    /**
     * Copies the originals into the backup album. A photo copied before is not copied again.
     * A failed copy leaves no file and no decision, so it stays pending and can be retried.
     */
    suspend fun prepareBackup(ids: List<Long>): BackupOutcome = backupLock.withLock {
        val added = mutableListOf<Long>()
        val already = mutableListOf<Long>()
        val failed = mutableListOf<Long>()
        var storageFull = false
        val items = source.loadItems(ids).associateBy { it.id }
        for (id in ids.distinct()) {
            val existing = copies.get(id)
            if (existing != null && writer.exists(existing.targetUri)) {
                decisions.upsert(listOf(DecisionEntity(id, Decision.BACKUP, clock())))
                already += id
                continue
            }
            val item = items[id]
            if (item == null) {
                failed += id
                continue
            }
            try {
                val copy = writer.copyToAlbum(item)
                val now = clock()
                db.withTransaction {
                    copies.insert(BackupCopyEntity(id, copy.uri, copy.displayName, now))
                    decisions.upsert(listOf(DecisionEntity(id, Decision.BACKUP, now)))
                }
                added += id
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                failed += id
                if (isStorageFull(e)) storageFull = true
            }
        }
        BackupOutcome(added, already, failed, storageFull)
    }

    private fun isStorageFull(e: Throwable): Boolean =
        e is SQLiteFullException ||
            (e is IOException && (e.message?.contains("ENOSPC") == true || e.message?.contains("No space", true) == true))
}
