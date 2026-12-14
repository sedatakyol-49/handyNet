package app.phototriage

import android.Manifest
import android.app.Application
import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.provider.MediaStore
import org.robolectric.Robolectric
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** Runs the real activity: onboarding (Turkish phone) → review screen → settings. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], qualifiers = "tr")
class AppFlowTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    @Before
    fun grant() {
        shadowOf(ApplicationProvider.getApplicationContext<Application>())
            .grantPermissions(Manifest.permission.READ_MEDIA_IMAGES, Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED)
        // An empty media library (Robolectric has no media provider of its own).
        Robolectric.setupContentProvider(EmptyMediaProvider::class.java, MediaStore.AUTHORITY)
    }

    class EmptyMediaProvider : ContentProvider() {
        override fun onCreate() = true
        override fun query(uri: Uri, projection: Array<out String>?, selection: String?, args: Array<out String>?, sort: String?): Cursor =
            MatrixCursor(projection ?: arrayOf(MediaStore.MediaColumns._ID))
        override fun getType(uri: Uri): String? = null
        override fun insert(uri: Uri, values: ContentValues?): Uri? = null
        override fun delete(uri: Uri, selection: String?, args: Array<out String>?) = 0
        override fun update(uri: Uri, values: ContentValues?, selection: String?, args: Array<out String>?) = 0
    }

    @Test
    fun firstStart_inPhoneLanguage_thenReviewAndSettings() {
        val app = ApplicationProvider.getApplicationContext<PhotoTriageApp>()
        // One page only: title, three lines, one button.
        compose.onNodeWithText("Fotoğraflarını ayıkla").assertExists()
        compose.onNodeWithText("Fotoğraf erişimine izin ver").performClick()
        compose.waitForIdle()

        // Review screen stays (no bounce back to onboarding).
        compose.waitUntil(5_000) {
            compose.onAllNodes(hasText("İncelenecek 0 fotoğraf")).fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithText("İncelenecek 0 fotoğraf").assertExists()
        compose.onNodeWithText("Hepsi tamam").assertExists()
        assertTrue(app.settings.current.onboarded)
        // Date buttons: "Yeni" is the default; picking "Bugün" still lists (nothing here).
        compose.onNodeWithText("Yeni").assertIsSelected()
        compose.onNodeWithText("Dün").performClick()
        compose.waitUntil(5_000) {
            compose.onAllNodes(hasText("Bu tarihte fotoğraf yok.")).fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithText("Dün").assertIsSelected()

        compose.onNodeWithContentDescription("Ayarlar").performClick()
        compose.onNodeWithText("Sistem dili").assertExists()
        compose.onNodeWithText("Deutsch").assertExists()
        compose.onNodeWithText("Yedekleme albümü").assertExists()
        compose.onNodeWithText("Kopyalar “Yedeklenecekler” albümüne gider (klasör Pictures/Yedeklenecekler). Klasör her dilde aynı kalır.").assertExists()

    }
}
