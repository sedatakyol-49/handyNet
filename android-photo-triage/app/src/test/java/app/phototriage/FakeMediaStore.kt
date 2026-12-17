package app.phototriage

import android.content.ContentValues
import android.database.sqlite.SQLiteDatabase
import android.net.Uri
import android.provider.MediaStore.MediaColumns
import app.phototriage.media.AlbumCopy
import app.phototriage.media.AlbumWriter
import app.phototriage.media.BackupNames
import app.phototriage.media.DATE_PROJECTION
import app.phototriage.media.ENTRY_PROJECTION
import app.phototriage.media.MediaRow
import app.phototriage.media.ROW_PROJECTION
import app.phototriage.media.effectiveDateMillis
import app.phototriage.media.ITEM_PROJECTION
import app.phototriage.media.VIDEO_ITEM_PROJECTION
import app.phototriage.media.MediaEntry
import app.phototriage.media.SourceKind
import app.phototriage.media.MediaItem
import app.phototriage.media.MediaQueries
import app.phototriage.media.MediaSelection
import app.phototriage.media.MediaSource
import app.phototriage.media.toItem
import java.io.IOException

/**
 * A stand-in for the MediaStore images table, on real SQLite with the real column names,
 * so the app's real selection SQL is executed. Like MediaStore it hides trashed rows and,
 * for partial access, rows the user did not select.
 */
class FakeMediaStore : MediaSource {
    private val db = SQLiteDatabase.create(null).apply {
        execSQL(
            """CREATE TABLE images (
                ${MediaColumns._ID} INTEGER PRIMARY KEY AUTOINCREMENT,
                ${MediaColumns.DISPLAY_NAME} TEXT,
                ${MediaColumns.RELATIVE_PATH} TEXT,
                ${MediaColumns.MIME_TYPE} TEXT,
                ${MediaColumns.SIZE} INTEGER,
                ${MediaColumns.DATE_ADDED} INTEGER,
                ${MediaColumns.DATE_TAKEN} INTEGER,
                ${MediaColumns.BUCKET_DISPLAY_NAME} TEXT,
                ${MediaColumns.OWNER_PACKAGE_NAME} TEXT,
                ${MediaColumns.DURATION} INTEGER,
                is_video INTEGER NOT NULL DEFAULT 0,
                trashed INTEGER NOT NULL DEFAULT 0,
                visible INTEGER NOT NULL DEFAULT 1
            )"""
        )
    }
    private val implicit = "trashed = 0 AND visible = 1"

    fun add(
        name: String,
        relativePath: String,
        dateAddedSec: Long,
        dateTakenMillis: Long = dateAddedSec * 1000,
        owner: String? = null,
        size: Long = 1000,
        visible: Boolean = true,
        video: Boolean = false,
        durationMs: Long = if (video) 12_000 else 0,
    ): Long = db.insert("images", null, ContentValues().apply {
        put(MediaColumns.DISPLAY_NAME, name)
        put(MediaColumns.RELATIVE_PATH, relativePath)
        put(MediaColumns.MIME_TYPE, if (video) "video/mp4" else "image/jpeg")
        put("is_video", if (video) 1 else 0)
        if (video) put(MediaColumns.DURATION, durationMs)
        put(MediaColumns.SIZE, size)
        put(MediaColumns.DATE_ADDED, dateAddedSec)
        put(MediaColumns.DATE_TAKEN, dateTakenMillis)
        put(MediaColumns.BUCKET_DISPLAY_NAME, relativePath.trimEnd('/').substringAfterLast('/'))
        put(MediaColumns.OWNER_PACKAGE_NAME, owner)
        put("visible", if (visible) 1 else 0)
    })

    fun trash(ids: List<Long>) = ids.forEach {
        db.execSQL("UPDATE images SET trashed = 1 WHERE ${MediaColumns._ID} = ?", arrayOf(it))
    }

    fun namesIn(relativePath: String): Set<String> =
        db.rawQuery("SELECT ${MediaColumns.DISPLAY_NAME} FROM images WHERE ${MediaColumns.RELATIVE_PATH} = ?", arrayOf(relativePath))
            .use { c -> buildSet { while (c.moveToNext()) add(c.getString(0)) } }

    fun count(relativePath: String): Int = namesIn(relativePath).size

    override suspend fun maxId(): Long =
        db.rawQuery("SELECT MAX(${MediaColumns._ID}) FROM images WHERE $implicit", null).use { if (it.moveToFirst()) it.getLong(0) else 0 }

    override suspend fun queryEntries(selection: MediaSelection): List<MediaEntry> {
        val viaSql = db.query("images", ENTRY_PROJECTION + "is_video", "($implicit) AND (${selection.sql})", selection.args, null, null, MediaQueries.SORT)
            .use { c -> buildList { while (c.moveToNext()) add(MediaEntry(c.getLong(0), SourceKind.classify(c.getString(1), c.getString(2)), c.getInt(3) == 1)) } }
        // The app filters in Kotlin on the phone; it must give exactly what the SQL gives.
        val viaKotlin = allRows().filter(selection.matches)
            .sortedWith(compareByDescending<MediaRow> { it.dateAdded }.thenByDescending { it.id }).map { it.id }
        check(viaSql.map { it.id } == viaKotlin) { "SQL ${viaSql.map { it.id }} != Kotlin $viaKotlin for ${selection.sql}" }
        return viaSql
    }

    private fun allRows(): List<MediaRow> =
        db.query("images", ROW_PROJECTION + "is_video", implicit, null, null, null, null).use { c ->
            buildList {
                while (c.moveToNext()) add(
                    MediaRow(c.getLong(0), c.getString(1), c.getString(2), c.getLong(3), if (c.isNull(4)) 0 else c.getLong(4), c.getString(5), c.getInt(6) == 1),
                )
            }
        }

    override suspend fun loadItems(ids: List<Long>): List<MediaItem> {
        if (ids.isEmpty()) return emptyList()
        val sel = "$implicit AND ${MediaColumns._ID} IN (${ids.joinToString(",")})"
        val byId = db.query("images", VIDEO_ITEM_PROJECTION + "is_video", sel, null, null, null, null)
            .use { c -> buildMap { while (c.moveToNext()) c.toItem(::uriFor, c.getInt(9) == 1).let { put(it.id, it) } } }
        return ids.mapNotNull { byId[it] }
    }

    override fun uriFor(id: Long): Uri = Uri.parse("content://media/external/images/media/$id")

    override suspend fun queryDates(selection: MediaSelection): List<Long> =
        db.query("images", DATE_PROJECTION, "($implicit) AND (${selection.sql})", selection.args, null, null, null)
            .use { c -> buildList { while (c.moveToNext()) add(c.effectiveDateMillis()) } }
}

/** Album writer on the fake store; it behaves like MediaStoreAlbumWriter (unique names, no partial files). */
class FakeAlbumWriter(private val store: FakeMediaStore, private val ownPackage: String) : AlbumWriter {
    var copies = 0
    var failNext: Exception? = null

    override suspend fun exists(uri: String): Boolean =
        store.loadItems(listOf(Uri.parse(uri).lastPathSegment!!.toLong())).isNotEmpty()

    override suspend fun copyToAlbum(item: MediaItem): AlbumCopy {
        failNext?.let { failNext = null; throw it }
        val name = BackupNames.unique(item.displayName!!, store.namesIn(MediaQueries.BACKUP_RELATIVE_PATH))
        val id = store.add(name, MediaQueries.BACKUP_RELATIVE_PATH, item.dateAdded + 1, item.dateTaken, owner = ownPackage, size = item.size, video = item.isVideo)
        copies++
        return AlbumCopy(store.uriFor(id).toString(), name)
    }
}

fun ioFailure() = IOException("write failed")
