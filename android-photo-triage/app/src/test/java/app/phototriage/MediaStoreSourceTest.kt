package app.phototriage

import android.content.ContentProvider
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.provider.MediaStore
import android.provider.MediaStore.MediaColumns
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.phototriage.data.AppDatabase
import app.phototriage.media.AlbumCopy
import app.phototriage.media.AlbumWriter
import app.phototriage.media.MediaItem
import app.phototriage.media.MediaStoreSource
import app.phototriage.review.ReviewRepository
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.annotation.Config

/**
 * The real MediaStoreSource against a provider that behaves like the phone's media library:
 * lists hide photos in the trash, but asking for one photo by its own address still finds it.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class MediaStoreSourceTest {
    class Row(val id: Long, val path: String, val added: Long, var trashed: Boolean = false, val video: Boolean = false)

    class PhoneLikeMediaProvider : ContentProvider() {
        override fun onCreate() = true

        override fun query(uri: Uri, projection: Array<out String>?, selection: String?, args: Array<out String>?, sort: String?): Cursor {
            val cols = projection ?: arrayOf(MediaColumns._ID)
            val single = uri.lastPathSegment?.toLongOrNull()
            val videoTable = "video" in uri.pathSegments
            val visible = rows.filter { r ->
                r.video == videoTable && if (single != null) {
                    r.id == single // an item address also finds a trashed photo
                } else {
                    !r.trashed && (selection == null || r.id.toString() in args.orEmpty())
                }
            }
            return MatrixCursor(cols).apply {
                for (r in visible) addRow(cols.map { c -> value(r, c) })
            }
        }

        private fun value(r: Row, column: String): Any? = when (column) {
            MediaColumns._ID -> r.id
            MediaColumns.RELATIVE_PATH -> r.path
            MediaColumns.BUCKET_DISPLAY_NAME -> r.path.trimEnd('/').substringAfterLast('/')
            MediaColumns.DATE_ADDED -> r.added
            MediaColumns.DATE_TAKEN -> r.added * 1000
            MediaColumns.DISPLAY_NAME -> "IMG_${r.id}.jpg"
            MediaColumns.MIME_TYPE -> "image/jpeg"
            MediaColumns.SIZE -> 1000L
            MediaColumns.DURATION -> if (r.video) 7_000L else null
            else -> null
        }

        override fun getType(uri: Uri): String? = null
        override fun insert(uri: Uri, values: ContentValues?): Uri? = null
        override fun delete(uri: Uri, selection: String?, args: Array<out String>?) = 0
        override fun update(uri: Uri, values: ContentValues?, selection: String?, args: Array<out String>?) = 0

        companion object { val rows = mutableListOf<Row>() }
    }

    private object NoWriter : AlbumWriter {
        override suspend fun exists(uri: String) = false
        override suspend fun copyToAlbum(item: MediaItem): AlbumCopy = error("not used")
    }

    private lateinit var db: AppDatabase
    private lateinit var source: MediaStoreSource

    @Before
    fun setUp() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        PhoneLikeMediaProvider.rows.clear()
        Robolectric.setupContentProvider(PhoneLikeMediaProvider::class.java, MediaStore.AUTHORITY)
        db = Room.inMemoryDatabaseBuilder(ctx, AppDatabase::class.java).allowMainThreadQueries().build()
        source = MediaStoreSource(ctx.contentResolver)
    }

    @After
    fun tearDown() = db.close()

    @Test
    fun trashingAllSelectedPhotos_countsThemAll() = runBlocking {
        val rows = (1L..3L).map { Row(it, "DCIM/Camera/", 1_000 + it) }
        PhoneLikeMediaProvider.rows += rows
        rows.forEach { it.trashed = true } // the user allowed the system trash dialog

        val repo = ReviewRepository(source, db, NoWriter, "app.phototriage")
        val trashed = repo.completeTrash(listOf(1L, 2L, 3L), confirmed = true)

        assertEquals(listOf(1L, 2L, 3L), trashed)
        assertTrue(source.visibleIds(listOf(1L, 2L, 3L)).isEmpty())
        // And they no longer show up in the list or the grid.
        assertTrue(source.loadItems(listOf(1L, 2L, 3L)).isEmpty())
    }

    @Test
    fun trashingSomePhotos_countsOnlyThose() = runBlocking {
        PhoneLikeMediaProvider.rows += (1L..3L).map { Row(it, "Download/", 1_000 + it) }
        PhoneLikeMediaProvider.rows.first { it.id == 2L }.trashed = true

        val repo = ReviewRepository(source, db, NoWriter, "app.phototriage")
        assertEquals(listOf(2L), repo.completeTrash(listOf(1L, 2L, 3L), confirmed = true))
    }

    @Test
    fun photosAndVideos_comeFromTheirOwnTables_withTheirOwnAddresses() = runBlocking {
        PhoneLikeMediaProvider.rows += Row(1, "DCIM/Camera/", 1_001)
        PhoneLikeMediaProvider.rows += Row(2, "DCIM/Camera/", 1_002, video = true)
        val entries = source.queryEntries(app.phototriage.media.MediaQueries.reviewSelection(
            app.phototriage.media.ReviewWindow(emptyList(), ignoreDates = true), "app.phototriage",
        ))
        assertEquals(listOf(2L to true, 1L to false), entries.map { it.id to it.isVideo })
        assertEquals("content://media/external/video/media/2", source.uriFor(2).toString())
        assertEquals("content://media/external/images/media/1", source.uriFor(1).toString())
        val items = source.loadItems(listOf(1, 2))
        assertEquals(listOf(false, true), items.map { it.isVideo })
        assertEquals(7_000L, items[1].durationMs)
        assertEquals("content://media/external/video/media/2", items[1].uri.toString())
    }

    @Test
    fun itemAddress_isBuiltFromTheId() {
        assertEquals(5L, ContentUris.parseId(source.uriFor(5L)))
    }
}
