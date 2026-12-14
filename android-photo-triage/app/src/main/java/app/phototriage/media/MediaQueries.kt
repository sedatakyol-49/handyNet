package app.phototriage.media

import android.provider.MediaStore.MediaColumns

object MediaQueries {
    /**
     * Physical folder of the backup album. It never changes with the UI language,
     * only its displayed name is translated.
     */
    const val BACKUP_FOLDER_NAME = "Yedeklenecekler"
    const val BACKUP_RELATIVE_PATH = "Pictures/$BACKUP_FOLDER_NAME/"

    const val SORT = "${MediaColumns.DATE_ADDED} DESC, ${MediaColumns._ID} DESC"

    /**
     * Images to review: inside the window (by DATE_ADDED, not the capture date),
     * outside the backup album, not created by this app, and optionally bounded by id.
     */
    fun reviewSelection(
        window: ReviewWindow,
        ownPackage: String,
        maxIdInclusive: Long? = null,
        minIdExclusive: Long? = null,
    ): MediaSelection {
        val parts = mutableListOf<String>()
        val args = mutableListOf<String>()
        if (!window.ignoreDates) {
            if (window.ranges.isEmpty()) {
                parts += "0"
            } else {
                parts += window.ranges.joinToString(" OR ", "(", ")") { r ->
                    args += r.startSec.toString()
                    if (r.endSecExclusive == Long.MAX_VALUE) {
                        "(${MediaColumns.DATE_ADDED} >= ?)"
                    } else {
                        args += r.endSecExclusive.toString()
                        val added = "(${MediaColumns.DATE_ADDED} >= ? AND ${MediaColumns.DATE_ADDED} < ?)"
                        if (window.matchCaptureDate) {
                            // DATE_TAKEN is in milliseconds.
                            args += (r.startSec * 1000).toString()
                            args += (r.endSecExclusive * 1000).toString()
                            "($added OR (${MediaColumns.DATE_TAKEN} >= ? AND ${MediaColumns.DATE_TAKEN} < ?))"
                        } else {
                            added
                        }
                    }
                }
            }
        }
        parts += "(${MediaColumns.RELATIVE_PATH} IS NULL OR ${MediaColumns.RELATIVE_PATH} NOT LIKE ?)"
        args += "$BACKUP_RELATIVE_PATH%"
        parts += "(${MediaColumns.OWNER_PACKAGE_NAME} IS NULL OR ${MediaColumns.OWNER_PACKAGE_NAME} != ?)"
        args += ownPackage
        if (maxIdInclusive != null) {
            parts += "${MediaColumns._ID} <= ?"
            args += maxIdInclusive.toString()
        }
        if (minIdExclusive != null) {
            parts += "${MediaColumns._ID} > ?"
            args += minIdExclusive.toString()
        }
        return MediaSelection(parts.joinToString(" AND "), args.toTypedArray()) { row ->
            matches(row, window, ownPackage, maxIdInclusive, minIdExclusive)
        }
    }

    /** The same rule as the SQL of [reviewSelection], in Kotlin. */
    fun matches(row: MediaRow, window: ReviewWindow, ownPackage: String, maxIdInclusive: Long? = null, minIdExclusive: Long? = null): Boolean {
        if (!window.ignoreDates) {
            val inWindow = window.ranges.any { r ->
                if (r.endSecExclusive == Long.MAX_VALUE) {
                    row.dateAdded >= r.startSec
                } else {
                    (row.dateAdded >= r.startSec && row.dateAdded < r.endSecExclusive) ||
                        (window.matchCaptureDate && row.dateTaken >= r.startSec * 1000 && row.dateTaken < r.endSecExclusive * 1000)
                }
            }
            if (!inWindow) return false
        }
        // SQL LIKE is case-insensitive for ASCII.
        if (row.relativePath != null && row.relativePath.lowercase().startsWith(BACKUP_RELATIVE_PATH.lowercase())) return false
        if (row.owner != null && row.owner == ownPackage) return false
        if (maxIdInclusive != null && row.id > maxIdInclusive) return false
        if (minIdExclusive != null && row.id <= minIdExclusive) return false
        return true
    }
}

object BackupNames {
    /**
     * A display name not yet used in the album. Two different photos called IMG_1.jpg
     * become IMG_1.jpg and IMG_1 (2).jpg — nothing is overwritten.
     */
    fun unique(desired: String, existing: Set<String>): String {
        val taken = existing.mapTo(HashSet()) { it.lowercase() }
        if (desired.lowercase() !in taken) return desired
        val dot = desired.lastIndexOf('.')
        val base = if (dot > 0) desired.substring(0, dot) else desired
        val ext = if (dot > 0) desired.substring(dot) else ""
        var n = 2
        while (true) {
            val candidate = "$base ($n)$ext"
            if (candidate.lowercase() !in taken) return candidate
            n++
        }
    }
}
