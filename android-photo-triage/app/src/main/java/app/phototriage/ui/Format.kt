package app.phototriage.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import app.phototriage.R
import app.phototriage.media.SourceKind
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale

@Composable
@ReadOnlyComposable
fun currentLocale(): Locale = LocalConfiguration.current.locales[0] ?: Locale.getDefault()

@Composable
@ReadOnlyComposable
fun formatDaySec(epochSec: Long): String =
    DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(currentLocale())
        .format(Instant.ofEpochSecond(epochSec).atZone(ZoneId.systemDefault()))

@Composable
@ReadOnlyComposable
fun sourceLabel(kind: SourceKind): String = stringResource(
    when (kind) {
        SourceKind.CAMERA -> R.string.source_camera
        SourceKind.WHATSAPP -> R.string.source_whatsapp
        SourceKind.SCREENSHOTS -> R.string.source_screenshots
        SourceKind.DOWNLOADS -> R.string.source_downloads
        SourceKind.OTHER -> R.string.source_other
    }
)

@Composable
@ReadOnlyComposable
fun formatEpochDay(epochDay: Long): String =
    DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(currentLocale()).format(java.time.LocalDate.ofEpochDay(epochDay))

/** Icon for a source folder kind. */
fun sourceIcon(kind: SourceKind): androidx.compose.ui.graphics.vector.ImageVector = when (kind) {
    SourceKind.CAMERA -> AppIcons.Camera
    SourceKind.WHATSAPP -> AppIcons.Chat
    SourceKind.SCREENSHOTS -> AppIcons.Screenshot
    SourceKind.DOWNLOADS -> AppIcons.Download
    SourceKind.OTHER -> AppIcons.Folder
}

/** 0:07, 1:05, 1:02:03 */
fun formatDuration(ms: Long): String {
    val total = (ms / 1000).coerceAtLeast(0)
    val h = total / 3600
    val m = (total % 3600) / 60
    val s = total % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
}
