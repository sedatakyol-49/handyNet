package app.phototriage

import android.content.res.Configuration
import android.net.Uri
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.paging.PagingData
import androidx.paging.compose.collectAsLazyPagingItems
import app.phototriage.access.AccessLevel
import app.phototriage.media.MediaEntry
import app.phototriage.media.MediaItem
import app.phototriage.review.Period
import app.phototriage.media.SourceKind
import app.phototriage.ui.PhotoTriageTheme
import app.phototriage.ui.guide.GuideScreen
import app.phototriage.ui.onboarding.OnboardingScreen
import app.phototriage.ui.review.ReviewActions
import app.phototriage.ui.review.ReviewContent
import app.phototriage.ui.review.ReviewUiState
import app.phototriage.ui.review.isCutOff
import app.phototriage.ui.review.splitsWord
import app.phototriage.ui.viewer.ViewerScreen
import com.github.takahirom.roborazzi.captureRoboImage
import kotlinx.coroutines.flow.flowOf
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.util.Locale

/**
 * Renders the review screen and the viewer in tr/de/en on small phone widths and checks
 * that no text is cut off (ellipsis) or broken in the middle of a word.
 * Images land in app/build/outputs/roborazzi.
 */
private object ApplicationProviderHolder {
    val app get() = androidx.test.core.app.ApplicationProvider.getApplicationContext<PhotoTriageApp>()
}

@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w480dp-h1000dp-xhdpi")
class ScreenshotTest(private val lang: String, private val widthDp: Int, private val fontScale: Float) {
    companion object {
        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "{0}_{1}dp_x{2}")
        fun params() = listOf(
            arrayOf("tr", 320, 1.0f), arrayOf("tr", 360, 1.0f), arrayOf("tr", 360, 1.3f),
            arrayOf("de", 320, 1.0f), arrayOf("de", 360, 1.0f), arrayOf("de", 360, 1.3f), arrayOf("de", 320, 1.3f),
            arrayOf("en", 320, 1.0f), arrayOf("en", 360, 1.0f), arrayOf("en", 360, 1.3f),
        )
    }

    @get:Rule
    val compose = createComposeRule()

    private val items = listOf(
        SourceKind.CAMERA, SourceKind.WHATSAPP, SourceKind.SCREENSHOTS, SourceKind.DOWNLOADS, SourceKind.OTHER,
        SourceKind.WHATSAPP, SourceKind.CAMERA, SourceKind.CAMERA, SourceKind.WHATSAPP,
    ).mapIndexed { i, s ->
        // Two of them are videos (a WhatsApp clip and a long camera video).
        val video = i == 1 || i == 6
        MediaItem(
            i + 1L, Uri.parse("content://media/external/images/media/${i + 1}"), "IMG_$i.jpg", null, "image/jpeg", 1, 0, 0, s,
            isVideo = video, durationMs = if (i == 1) 14_000 else if (i == 6) 3_725_000 else 0,
        )
    }
    private val colors = listOf(0xFF8DB596, 0xFFE3B778, 0xFF7FA7C9, 0xFFC98A7F, 0xFFA28FC9, 0xFF9CC9B7, 0xFFC9C17F, 0xFF7FC9C4, 0xFFB5A08D)

    // 28 photos: 12 WhatsApp, 9 camera, 4 screenshots, 2 downloads, 1 other.
    private val sampleEntries = (List(12) { SourceKind.WHATSAPP } + List(9) { SourceKind.CAMERA } + List(4) { SourceKind.SCREENSHOTS } +
        List(2) { SourceKind.DOWNLOADS } + SourceKind.OTHER).mapIndexed { i, k -> MediaEntry(i + 1L, k, isVideo = i == 1 || i == 6 || i == 13) }

    private val baseState = ReviewUiState(
        access = AccessLevel.PARTIAL,
        loading = false,
        entries = sampleEntries,
        remaining = sampleEntries.map { it.id },
        newCount = 3,
        todayEpochDay = 20_797L,
    )

    @Composable
    private fun Localized(content: @Composable () -> Unit) {
        val base = LocalContext.current
        val config = Configuration(base.resources.configuration).apply {
            setLocale(Locale.forLanguageTag(lang))
            this.fontScale = this@ScreenshotTest.fontScale
        }
        val ctx = remember { base.createConfigurationContext(config) }
        val density = LocalDensity.current
        val registryOwner = checkNotNull(LocalActivityResultRegistryOwner.current)
        CompositionLocalProvider(
            LocalActivityResultRegistryOwner provides registryOwner,
            LocalContext provides ctx,
            LocalConfiguration provides config,
            LocalDensity provides Density(density.density, fontScale),
        ) {
            PhotoTriageTheme(dynamic = false) {
                Box(Modifier.size(widthDp.dp, 690.dp).testTag("screen")) { content() }
            }
        }
    }

    private fun review(state: ReviewUiState, reminderTime: String? = null) {
        compose.setContent {
            Localized {
                val paging = remember { flowOf(PagingData.from(items)) }.collectAsLazyPagingItems()
                ReviewContent(state, paging, ReviewActions(), remember { SnackbarHostState() }, reminderTime) { item, m ->
                    Box(m.background(Color(colors[(item.id - 1).toInt()])))
                }
            }
        }
        compose.waitForIdle()
    }

    private fun capture(name: String) {
        compose.onNodeWithTag("screen").captureRoboImage("build/outputs/roborazzi/${name}_${lang}_${widthDp}dp_x$fontScale.png")
    }

    /** Fails if a text needed for the actions is cut off or a word is split across lines. */
    private fun assertTextsFit(allowEllipsis: Set<String> = emptySet()) {
        val problems = mutableListOf<String>()
        for (node in compose.onAllNodesWithText()) {
            val text = node.config.getOrNull(SemanticsProperties.Text)?.joinToString("") ?: continue
            val action = node.config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action ?: continue
            val results = mutableListOf<TextLayoutResult>()
            if (action(results) != true || results.isEmpty()) continue
            val layout = results.first()
            if (layout.isCutOff() && text !in allowEllipsis) problems += "cut off: \"$text\""
            if (layout.splitsWord(text)) problems += "word split: \"$text\""
        }
        assertTrue(problems.joinToString("\n"), problems.isEmpty())
    }

    private fun androidx.compose.ui.test.junit4.ComposeContentTestRule.onAllNodesWithText() =
        onAllNodes(androidx.compose.ui.test.hasText("", substring = true), useUnmergedTree = true).fetchSemanticsNodes()

    private fun sourceLabels(): Set<String> {
        val ctx = LocalContextHolder.localized(lang)
        return listOf(R.string.source_camera, R.string.source_whatsapp, R.string.source_screenshots, R.string.source_downloads, R.string.source_other)
            .map(ctx::getString).toSet()
    }

    @Test
    fun homeScreen() {
        review(baseState)
        capture("home")
        // Badges on 104dp thumbnails may ellipsize; everything else must fit.
        assertTextsFit(allowEllipsis = sourceLabels())
    }

    @Test
    fun homeScreen_withReminderAndAllAccess() {
        review(baseState.copy(access = AccessLevel.FULL, newCount = 0), reminderTime = "20:00")
        capture("home_full")
        assertTextsFit(allowEllipsis = sourceLabels())
    }

    @Test
    fun reminderSheet() {
        // The sheet is its own window and takes the app's language and font size, as on the phone.
        org.robolectric.RuntimeEnvironment.setQualifiers("+$lang")
        org.robolectric.RuntimeEnvironment.setFontScale(fontScale)
        Locale.setDefault(Locale.forLanguageTag(lang))
        compose.setContent {
            Localized {
                app.phototriage.ui.reminder.ReminderSheet(
                    ApplicationProviderHolder.app, onDismiss = {}, onMessage = {},
                )
            }
        }
        compose.waitForIdle()
        com.github.takahirom.roborazzi.captureScreenRoboImage("build/outputs/roborazzi/reminder_${lang}_${widthDp}dp_x$fontScale.png")
    }

    @Test
    fun multiSelect() {
        review(baseState.copy(selection = setOf(1L, 2L, 3L), newCount = 0, access = AccessLevel.FULL, period = Period.Day(20_790L)))
        capture("multiselect")
        assertTextsFit(allowEllipsis = sourceLabels())
    }

    @Test
    fun emptyDate() {
        review(baseState.copy(period = Period.Range(20_544L, 20_787L), entries = emptyList(), remaining = emptyList(), selection = emptySet(), newCount = 0,
            library = app.phototriage.review.LibraryStats(1234, 1_700_000_000_000L, 1_765_000_000_000L)))
        capture("emptydate")
        assertTextsFit()
    }

    @Test
    fun viewer() {
        compose.setContent {
            Localized {
                ViewerScreen(
                    state = baseState, startId = 1L, uriFor = { Uri.EMPTY }, loadMeta = { items.first() },
                    snackbarHostState = remember { SnackbarHostState() }, onBack = {}, onTrash = {}, onKeep = {}, onBackup = {},
                )
            }
        }
        compose.waitForIdle()
        capture("viewer")
        assertTextsFit()
    }

    @Test
    fun onboarding() {
        val application = androidx.test.core.app.ApplicationProvider.getApplicationContext<PhotoTriageApp>()
        compose.setContent { Localized { OnboardingScreen(application) {} } }
        compose.waitForIdle()
        capture("onboarding")
        assertTextsFit()
    }

    @Test
    fun backupGuide() {
        compose.setContent { Localized { GuideScreen(onBack = {}) } }
        compose.waitForIdle()
        capture("guide")
        assertTextsFit()
    }
}

private object LocalContextHolder {
    fun localized(lang: String): android.content.Context {
        val base = androidx.test.core.app.ApplicationProvider.getApplicationContext<android.content.Context>()
        val config = Configuration(base.resources.configuration).apply { setLocale(Locale.forLanguageTag(lang)) }
        return base.createConfigurationContext(config)
    }
}
