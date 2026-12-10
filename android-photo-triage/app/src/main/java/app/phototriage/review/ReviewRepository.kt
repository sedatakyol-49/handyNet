package app.phototriage.review

import android.database.sqlite.SQLiteFullException
import androidx.room.withTransaction
import app.phototriage.data.AppDatabase
import app.phototriage.data.AppSettings
import app.phototriage.data.BackupCopyEntity
import app.phototriage.data.Decision
import app.phototriage.data.DecisionEntity
import app.phototriage.media.AlbumWriter
import app.phototriage.media.MediaQueries
import app.phototriage.media.MediaSource
import app.phototriage.media.ReviewWindow
import app.phototriage.media.SecRange
import app.phototriage.access.AccessLevel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.IOException

/**
 * One review batch: the photos that were pending when it was opened.
 * Bulk actions ("keep the rest") apply only to these ids, never to photos that arrive later.
 */
data class ReviewGroup(val maxId: Long, val ids: List<Long>)

data class BackupOutcome(
    val added: List<Long>,
    val alreadyInAlbum: List<Long>,
    val failed: List<Long>,
    val storageFull: Boolean,
) {
    val done: List<Long> get() = added + alreadyInAlbum
}

fun windowFor(settings: AppSettings, access: AccessLevel): ReviewWindow {
    val ranges = buildList {
        add(SecRange(settings.baselineStartSec))
        val s = settings.archiveStartSec
        val e = settings.archiveEndSec
        if (s != null && e != null && e > s) add(SecRange(s, e))
    }
    return ReviewWindow(ranges, ignoreDates = access == AccessLevel.PARTIAL)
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
        val ids = source.queryIds(MediaQueries.reviewSelection(window, ownPackage, maxIdInclusive = maxId))
        return ReviewGroup(maxId, undecided(ids))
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
        val stillVisible = source.loadItems(ids).mapTo(HashSet()) { it.id }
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

    fun countSince(decision: Decision, sinceMillis: Long): Flow<Int> = decisions.countSince(decision, sinceMillis)

    private fun isStorageFull(e: Throwable): Boolean =
        e is SQLiteFullException ||
            (e is IOException && (e.message?.contains("ENOSPC") == true || e.message?.contains("No space", true) == true))
}
