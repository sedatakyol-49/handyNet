package app.phototriage.media

import android.content.ContentResolver
import android.content.ContentUris
import android.content.ContentValues
import android.content.IntentSender
import android.database.Cursor
import android.net.Uri
import android.os.Bundle
import android.provider.MediaStore
import android.provider.MediaStore.MediaColumns
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException

/** Read access to the images the app may see (all, or only the user-selected ones). */
interface MediaSource {
    suspend fun maxId(): Long
    /** Ids matching [selection], newest DATE_ADDED first. */
    suspend fun queryIds(selection: MediaSelection): List<Long> = queryEntries(selection).map { it.id }
    /** Like [queryIds], with the source folder kind of each image. */
    suspend fun queryEntries(selection: MediaSelection): List<MediaEntry>
    /** Items for [ids] that are still visible (not deleted/trashed), in the order of [ids]. */
    suspend fun loadItems(ids: List<Long>): List<MediaItem>
    /** Which of [ids] are still in the library, i.e. not in the trash and not deleted. */
    suspend fun visibleIds(ids: Collection<Long>): Set<Long> = loadItems(ids.toList()).mapTo(HashSet()) { it.id }
    fun uriFor(id: Long): Uri
    /** For each matching image: capture time in millis, or the time it was added when there is none. */
    suspend fun queryDates(selection: MediaSelection): List<Long>
}

internal val ROW_PROJECTION = arrayOf(
    MediaColumns._ID,
    MediaColumns.RELATIVE_PATH,
    MediaColumns.BUCKET_DISPLAY_NAME,
    MediaColumns.DATE_ADDED,
    MediaColumns.DATE_TAKEN,
    MediaColumns.OWNER_PACKAGE_NAME,
)

internal val DATE_PROJECTION = arrayOf(MediaColumns.DATE_TAKEN, MediaColumns.DATE_ADDED)

internal fun Cursor.effectiveDateMillis(): Long {
    val taken = if (isNull(0)) 0L else getLong(0)
    return if (taken > 0) taken else (if (isNull(1)) 0L else getLong(1)) * 1000
}

/** Copies into the backup album. */
interface AlbumWriter {
    suspend fun exists(uri: String): Boolean
    /** Copies the original bytes. Throws on failure and leaves no partial file behind. */
    suspend fun copyToAlbum(item: MediaItem): AlbumCopy
}

data class AlbumCopy(val uri: String, val displayName: String)

fun interface TrashRequester {
    /** The system confirmation for moving [uris] to the trash (MediaStore.createTrashRequest). */
    fun create(uris: List<Uri>): IntentSender
}

internal val ENTRY_PROJECTION = arrayOf(MediaColumns._ID, MediaColumns.RELATIVE_PATH, MediaColumns.BUCKET_DISPLAY_NAME)

internal val ITEM_PROJECTION = arrayOf(
    MediaColumns._ID,
    MediaColumns.DISPLAY_NAME,
    MediaColumns.RELATIVE_PATH,
    MediaColumns.MIME_TYPE,
    MediaColumns.SIZE,
    MediaColumns.DATE_ADDED,
    MediaColumns.DATE_TAKEN,
    MediaColumns.BUCKET_DISPLAY_NAME,
)

/** Videos also have a length. */
internal val VIDEO_ITEM_PROJECTION = ITEM_PROJECTION + MediaColumns.DURATION

internal fun Cursor.toItem(uriFor: (Long) -> Uri, isVideo: Boolean = false): MediaItem {
    val id = getLong(0)
    val path = getString(2)
    return MediaItem(
        id = id,
        uri = uriFor(id),
        displayName = getString(1),
        relativePath = path,
        mimeType = getString(3),
        size = if (isNull(4)) 0L else getLong(4),
        dateAdded = if (isNull(5)) 0L else getLong(5),
        dateTaken = if (isNull(6)) 0L else getLong(6),
        source = SourceKind.classify(path, getString(7)),
        isVideo = isVideo,
        durationMs = if (isVideo && columnCount > 8 && !isNull(8)) getLong(8) else 0L,
    )
}

/** Photos and videos from the phone's media library. Both live in one table, so ids never collide. */
class MediaStoreSource(private val resolver: ContentResolver) : MediaSource {
    private val images: Uri = MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL)
    private val videos: Uri = MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL)
    /** Ids seen as videos in the last listing; everything else is addressed as a photo. */
    private val videoIds: MutableSet<Long> = java.util.Collections.newSetFromMap(java.util.concurrent.ConcurrentHashMap())

    override fun uriFor(id: Long): Uri = ContentUris.withAppendedId(if (id in videoIds) videos else images, id)

    private fun scanCollection(collection: Uri, isVideo: Boolean, out: MutableList<MediaRow>) {
        val cursor = try {
            resolver.query(collection, ROW_PROJECTION, null, null, null)
        } catch (e: IllegalArgumentException) {
            // Some providers may refuse a column; owner is optional.
            resolver.query(collection, ROW_PROJECTION.copyOf(5).requireNoNulls(), null, null, null)
        } ?: throw IllegalStateException("MediaStore returned no cursor")
        cursor.use { c ->
            val hasOwner = c.columnCount > 5
            while (c.moveToNext()) {
                out += MediaRow(
                    id = c.getLong(0),
                    relativePath = c.getString(1),
                    bucket = c.getString(2),
                    dateAdded = if (c.isNull(3)) 0L else c.getLong(3),
                    dateTaken = if (c.isNull(4)) 0L else c.getLong(4),
                    owner = if (hasOwner) c.getString(5) else null,
                    isVideo = isVideo,
                )
            }
        }
    }

    /**
     * Every photo and video row the app may read, without any SQL filter. A null cursor for
     * photos means the media provider did not answer, which is an error, not "no photos".
     * Videos are optional: without video access the photo list still works.
     */
    private fun scan(): List<MediaRow> {
        val out = ArrayList<MediaRow>()
        scanCollection(images, isVideo = false, out)
        val videoRows = ArrayList<MediaRow>()
        runCatching { scanCollection(videos, isVideo = true, videoRows) }
        videoRows.forEach { videoIds += it.id }
        out += videoRows
        return out
    }

    private fun filtered(selection: MediaSelection): List<MediaRow> =
        scan().filter(selection.matches).sortedWith(compareByDescending<MediaRow> { it.dateAdded }.thenByDescending { it.id })

    override suspend fun maxId(): Long = withContext(Dispatchers.IO) { scan().maxOfOrNull { it.id } ?: 0L }

    override suspend fun visibleIds(ids: Collection<Long>): Set<Long> = withContext(Dispatchers.IO) {
        val wanted = ids.toHashSet()
        scan().mapNotNullTo(HashSet()) { row -> row.id.takeIf { it in wanted } }
    }

    override suspend fun queryEntries(selection: MediaSelection): List<MediaEntry> = withContext(Dispatchers.IO) {
        filtered(selection).map { MediaEntry(it.id, SourceKind.classify(it.relativePath, it.bucket), it.isVideo) }
    }

    override suspend fun queryDates(selection: MediaSelection): List<Long> = withContext(Dispatchers.IO) {
        scan().filter(selection.matches).map { if (it.dateTaken > 0) it.dateTaken else it.dateAdded * 1000 }
    }

    override suspend fun loadItems(ids: List<Long>): List<MediaItem> = withContext(Dispatchers.IO) {
        if (ids.isEmpty()) return@withContext emptyList()
        val byId = HashMap<Long, MediaItem>(ids.size)
        for ((collection, isVideo) in listOf(images to false, videos to true)) {
            for (chunk in ids.chunked(400)) {
                val sel = "${MediaColumns._ID} IN (${chunk.joinToString(",") { "?" }})"
                runCatching {
                    resolver.query(collection, if (isVideo) VIDEO_ITEM_PROJECTION else ITEM_PROJECTION, sel, chunk.map { it.toString() }.toTypedArray(), null)?.use { c ->
                        while (c.moveToNext()) {
                            val item = c.toItem({ ContentUris.withAppendedId(collection, it) }, isVideo)
                            byId[item.id] = item
                            if (isVideo) videoIds += item.id
                        }
                    }
                }.onFailure { if (!isVideo) throw it }
            }
        }
        ids.mapNotNull { byId[it] }
    }
}

class MediaStoreAlbumWriter(private val resolver: ContentResolver) : AlbumWriter {
    private val imageInsert: Uri = MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
    private val videoInsert: Uri = MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
    private val readCollections = listOf(
        MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL),
        MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL),
    )

    override suspend fun exists(uri: String): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            resolver.query(Uri.parse(uri), arrayOf(MediaColumns._ID), null, null)?.use { it.count > 0 } ?: false
        }.getOrDefault(false)
    }

    private fun namesInAlbum(): Set<String> {
        val args = Bundle().apply {
            putString(ContentResolver.QUERY_ARG_SQL_SELECTION, "${MediaColumns.RELATIVE_PATH} = ?")
            putStringArray(ContentResolver.QUERY_ARG_SQL_SELECTION_ARGS, arrayOf(MediaQueries.BACKUP_RELATIVE_PATH))
            // Include unfinished and trashed copies: their names are still taken on disk.
            putInt(MediaStore.QUERY_ARG_MATCH_PENDING, MediaStore.MATCH_INCLUDE)
            putInt(MediaStore.QUERY_ARG_MATCH_TRASHED, MediaStore.MATCH_INCLUDE)
        }
        val names = HashSet<String>()
        for (collection in readCollections) {
            runCatching {
                resolver.query(collection, arrayOf(MediaColumns.DISPLAY_NAME), args, null)?.use { c ->
                    while (c.moveToNext()) c.getString(0)?.let(names::add)
                }
            }
        }
        return names
    }

    override suspend fun copyToAlbum(item: MediaItem): AlbumCopy = withContext(Dispatchers.IO) {
        val fallbackExt = when (item.mimeType) {
            "image/png" -> ".png"; "image/webp" -> ".webp"; "image/heic", "image/heif" -> ".heic"; "image/gif" -> ".gif"
            "video/3gpp" -> ".3gp"; "video/webm" -> ".webm"
            else -> if (item.isVideo) ".mp4" else ".jpg"
        }
        val prefix = if (item.isVideo) "VID" else "IMG"
        val desired = item.displayName?.takeIf { it.isNotBlank() } ?: "${prefix}_${item.id}$fallbackExt"
        val name = BackupNames.unique(desired, namesInAlbum())
        val values = ContentValues().apply {
            put(MediaColumns.DISPLAY_NAME, name)
            put(MediaColumns.MIME_TYPE, item.mimeType ?: if (item.isVideo) "video/mp4" else "image/jpeg")
            put(MediaColumns.RELATIVE_PATH, MediaQueries.BACKUP_RELATIVE_PATH)
            // Hidden from other apps until the copy is complete.
            put(MediaColumns.IS_PENDING, 1)
        }
        val target = resolver.insert(if (item.isVideo) videoInsert else imageInsert, values) ?: throw IOException("insert failed")
        try {
            // Byte-for-byte copy: no re-compression, EXIF stays intact.
            val copied = (resolver.openInputStream(item.uri) ?: throw IOException("cannot read source")).use { input ->
                (resolver.openOutputStream(target, "w") ?: throw IOException("cannot write target")).use { out ->
                    input.copyTo(out, 64 * 1024)
                }
            }
            if (item.size > 0 && copied != item.size) throw IOException("incomplete copy $copied/${item.size}")
            resolver.update(target, ContentValues().apply { put(MediaColumns.IS_PENDING, 0) }, null, null)
            val finalName = resolver.query(target, arrayOf(MediaColumns.DISPLAY_NAME), null, null)
                ?.use { if (it.moveToFirst()) it.getString(0) else null } ?: name
            AlbumCopy(target.toString(), finalName)
        } catch (t: Throwable) {
            // Never leave a broken or half-written file in the album.
            runCatching { resolver.delete(target, null, null) }
            throw t
        }
    }
}

class MediaStoreTrashRequester(private val resolver: ContentResolver) : TrashRequester {
    override fun create(uris: List<Uri>): IntentSender =
        MediaStore.createTrashRequest(resolver, uris, true).intentSender
}
