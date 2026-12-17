package app.phototriage.media

import android.net.Uri

enum class SourceKind { CAMERA, WHATSAPP, SCREENSHOTS, DOWNLOADS, OTHER;

    companion object {
        /** Best-effort guess from the folder. Unknown folders are still listed, as OTHER. */
        fun classify(relativePath: String?, bucket: String?): SourceKind {
            val p = (relativePath ?: "").lowercase()
            val b = (bucket ?: "").lowercase()
            return when {
                "whatsapp" in p || "whatsapp" in b -> WHATSAPP
                "screenshot" in p || "screenshot" in b -> SCREENSHOTS
                p.startsWith("dcim/camera") || b == "camera" -> CAMERA
                p.startsWith("download") -> DOWNLOADS
                else -> OTHER
            }
        }
    }
}

data class MediaItem(
    val id: Long,
    val uri: Uri,
    val displayName: String?,
    val relativePath: String?,
    val mimeType: String?,
    val size: Long,
    /** Seconds; when the file entered the phone's media library. */
    val dateAdded: Long,
    /** Millis; capture time from EXIF, may be 0. Not used for filtering. */
    val dateTaken: Long,
    val source: SourceKind,
    val isVideo: Boolean = false,
    /** Video length in millis; 0 for photos. */
    val durationMs: Long = 0,
)

/** Id and source of one image; enough to count and filter without loading details. */
data class MediaEntry(val id: Long, val source: SourceKind, val isVideo: Boolean = false)

/** The columns the review filter looks at. dateAdded in seconds, dateTaken in millis (0 = unknown). */
data class MediaRow(
    val id: Long,
    val relativePath: String?,
    val bucket: String?,
    val dateAdded: Long,
    val dateTaken: Long,
    val owner: String?,
    val isVideo: Boolean = false,
)

/**
 * A selection for the images collection: as SQL, and as the same rule in Kotlin.
 * The app filters in Kotlin so that the result does not depend on how a phone's
 * media provider handles SQL; tests check that both always agree.
 */
class MediaSelection(val sql: String, val args: Array<String>, val matches: (MediaRow) -> Boolean = { true }) {
    override fun equals(other: Any?) = other is MediaSelection && sql == other.sql && args.contentEquals(other.args)
    override fun hashCode() = sql.hashCode() * 31 + args.contentHashCode()
}

/** [startSec, endSecExclusive) on DATE_ADDED. */
data class SecRange(val startSec: Long, val endSecExclusive: Long = Long.MAX_VALUE)

data class ReviewWindow(
    val ranges: List<SecRange>,
    /** With partial access the user picked the photos, so the date window is not applied. */
    val ignoreDates: Boolean = false,
    /** Date browsing: a photo also matches when its capture date (as the gallery shows it) is in the range. */
    val matchCaptureDate: Boolean = false,
    /** Date browsing lists every photo of the range, also ones decided before. */
    val includeDecided: Boolean = false,
)
