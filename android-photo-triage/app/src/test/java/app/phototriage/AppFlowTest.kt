package app.phototriage

import android.Manifest
import android.app.Application
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelectable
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
    }

    @Test
    fun firstStart_inPhoneLanguage_thenReviewAndSettings() {
        val app = ApplicationProvider.getApplicationContext<PhotoTriageApp>()
        compose.onNodeWithText("Yeni fotoğrafları her gün ayıkla").assertExists()
        compose.onNodeWithText("Devam").performClick()
        // "Start from today" is preselected.
        compose.onNodeWithText("Bugünden başla").assertExists()
        compose.onNode(hasText("Bugünden başla", substring = true) and isSelectable()).assertIsSelected()
        compose.onNode(hasText("Eski bir dönemi de incele", substring = true) and isSelectable()).assertIsNotSelected()
        compose.onNodeWithText("Devam").performClick()
        compose.onNodeWithText("Fotoğraf erişimine izin ver").performClick()
        compose.waitForIdle()

        // Review screen stays (no bounce back to onboarding).
        compose.waitUntil(5_000) {
            compose.onAllNodes(hasText("İncelenecek 0 fotoğraf")).fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithText("İncelenecek 0 fotoğraf").assertExists()
        compose.onNodeWithText("Hepsi tamam").assertExists()
        assertTrue(app.settings.current.onboarded)
        assertTrue(app.settings.current.archiveStartSec == null)

        compose.onNodeWithContentDescription("Ayarlar").performClick()
        compose.onNodeWithText("Sistem dili").assertExists()
        compose.onNodeWithText("Deutsch").assertExists()
        compose.onNodeWithText("Yedekleme albümü").assertExists()
        compose.onNodeWithText("Kopyalar “Yedeklenecekler” albümüne gider (klasör Pictures/Yedeklenecekler). Klasör her dilde aynı kalır.").assertExists()

    }
}
