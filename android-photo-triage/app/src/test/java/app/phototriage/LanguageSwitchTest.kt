package app.phototriage

import android.Manifest
import android.app.Application
import androidx.appcompat.app.AppCompatDelegate
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.core.os.LocaleListCompat
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * Language choice on a Turkish phone. Runs on Android 11 and 12L, where AppCompat itself
 * applies the app language and recreates the screen (Android 13+ does this in the system,
 * which Robolectric does not simulate).
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [30, 32], qualifiers = "tr")
class LanguageSwitchTest {
    @get:Rule
    val compose = createEmptyComposeRule()
    private lateinit var app: PhotoTriageApp

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        shadowOf(app as Application).grantPermissions(Manifest.permission.READ_EXTERNAL_STORAGE)
        AppCompatDelegate.setApplicationLocales(LocaleListCompat.getEmptyLocaleList())
        app.settings.update { it.copy(onboarded = true, baselineStartSec = 1_796_860_800L, reminderEnabled = false) }
    }

    @After
    fun tearDown() = AppCompatDelegate.setApplicationLocales(LocaleListCompat.getEmptyLocaleList())

    private fun waitFor(text: String) = compose.waitUntil(5_000) {
        compose.onAllNodes(hasText(text)).fetchSemanticsNodes().isNotEmpty()
    }

    @Test
    fun switchLanguage_updatesAtOnce_keepsSettings_andSurvivesRestart() {
        val baselineBefore = app.settings.current.baselineStartSec
        ActivityScenario.launch(MainActivity::class.java).use {
            waitFor("İncelenecek 0 fotoğraf") // phone language (Turkish)
            compose.onNodeWithContentDescription("Ayarlar").performClick()
            compose.onNodeWithText("Deutsch").performClick()
            waitFor("Sprache") // same screen, now German
            compose.onNodeWithText("Kopien kommen ins Album „Zu sichern“ (Ordner Pictures/Yedeklenecekler). Der Ordner bleibt in jeder Sprache gleich.")
                .assertExists()
            compose.onNodeWithText("English").performClick()
            waitFor("Language")
        }
        assertEquals("en", app.settings.current.languageTag)
        assertEquals(baselineBefore, app.settings.current.baselineStartSec)

        // Next start: still English.
        ActivityScenario.launch(MainActivity::class.java).use {
            waitFor("0 photos to review")
            compose.onNodeWithContentDescription("Settings").performClick()
            compose.onNodeWithText("System language").performClick()
            waitFor("Dil") // back to the phone language
        }
        assertEquals("", app.settings.current.languageTag)
    }
}
