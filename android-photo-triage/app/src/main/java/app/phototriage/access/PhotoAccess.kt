package app.phototriage.access

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat

enum class AccessLevel { FULL, PARTIAL, NONE }

/** Permission names are plain strings; they are only requested on the Android version that has them. */
@SuppressLint("InlinedApi")
object PhotoAccess {
    /** The permissions to request on this Android version. */
    fun permissionsToRequest(sdk: Int = Build.VERSION.SDK_INT): Array<String> = when {
        sdk >= 34 -> arrayOf(
            Manifest.permission.READ_MEDIA_IMAGES,
            Manifest.permission.READ_MEDIA_VIDEO,
            Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED,
        )
        sdk >= 33 -> arrayOf(Manifest.permission.READ_MEDIA_IMAGES, Manifest.permission.READ_MEDIA_VIDEO)
        else -> arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)
    }

    fun levelFor(sdk: Int, isGranted: (String) -> Boolean): AccessLevel = when {
        sdk >= 33 && isGranted(Manifest.permission.READ_MEDIA_IMAGES) -> AccessLevel.FULL
        sdk >= 34 && isGranted(Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED) -> AccessLevel.PARTIAL
        sdk < 33 && isGranted(Manifest.permission.READ_EXTERNAL_STORAGE) -> AccessLevel.FULL
        else -> AccessLevel.NONE
    }

    /**
     * True when all photos are visible but videos are not (Android 13+ asks for them separately,
     * e.g. after updating from a version that only asked for photos). With partial access the
     * videos the user picked are visible, so nothing is missing there.
     */
    fun videosMissing(sdk: Int, isGranted: (String) -> Boolean): Boolean =
        sdk >= 33 && levelFor(sdk, isGranted) == AccessLevel.FULL && !isGranted(Manifest.permission.READ_MEDIA_VIDEO)

    fun videosMissing(context: Context): Boolean = videosMissing(Build.VERSION.SDK_INT) {
        ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED
    }

    fun level(context: Context): AccessLevel = levelFor(Build.VERSION.SDK_INT) {
        ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED
    }
}
