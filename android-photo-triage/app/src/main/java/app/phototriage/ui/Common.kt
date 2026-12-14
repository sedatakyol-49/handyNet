package app.phototriage.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import java.time.LocalDate
import java.time.ZoneId

fun openAppSettings(context: Context) {
    context.startActivity(
        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    )
}

fun startOfTodaySec(zone: ZoneId = ZoneId.systemDefault()): Long =
    LocalDate.now(zone).atStartOfDay(zone).toEpochSecond()
