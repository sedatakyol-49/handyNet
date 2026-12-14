package app.phototriage.media

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Process
import android.provider.MediaStore
import androidx.core.content.ContextCompat
import app.phototriage.access.PhotoAccess

/**
 * A short technical line shown when the app sees no photos at all, so the cause can be
 * found without a debugger: Android version, which photo permissions are granted, the
 * Android user (0 = main user; Secure Folder or a work profile have other numbers) and
 * how many images the media library reports on each storage volume.
 */
object MediaDiagnostics {
    fun collect(context: Context): String = buildString {
        append("Android ${Build.VERSION.RELEASE} / API ${Build.VERSION.SDK_INT}")
        for (p in PhotoAccess.permissionsToRequest()) {
            val granted = ContextCompat.checkSelfPermission(context, p) == PackageManager.PERMISSION_GRANTED
            append(" · ").append(p.substringAfterLast('.')).append(if (granted) "=yes" else "=no")
        }
        append(" · user=").append(Process.myUid() / 100_000)
        val volumes = runCatching { MediaStore.getExternalVolumeNames(context) }.getOrElse { emptySet() }
        if (volumes.isEmpty()) append(" · volumes=none")
        for (v in volumes) {
            val n = runCatching {
                context.contentResolver.query(MediaStore.Images.Media.getContentUri(v), arrayOf(MediaStore.MediaColumns._ID), null, null, null)
                    ?.use { it.count }?.toString() ?: "null"
            }.getOrElse { it.javaClass.simpleName }
            append(" · ").append(v).append('=').append(n)
        }
    }
}
