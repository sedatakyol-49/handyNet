package app.phototriage.ui.reminder

import android.Manifest
import android.annotation.SuppressLint
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.core.content.ContextCompat
import app.phototriage.PhotoTriageApp
import app.phototriage.R
import app.phototriage.reminder.Notifications
import app.phototriage.reminder.ReminderCheck
import app.phototriage.reminder.ReminderScheduler
import app.phototriage.ui.currentLocale
import app.phototriage.ui.openAppSettings
import kotlinx.coroutines.launch
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

/** Times offered with one tap. */
private val QUICK_TIMES = listOf(8 to 0, 12 to 0, 18 to 0, 20 to 0, 21 to 0, 22 to 0)

@Composable
fun formatTime(hour: Int, minute: Int): String =
    DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT).withLocale(currentLocale()).format(LocalTime.of(hour, minute))

/**
 * Daily reminder in one place: pick a time (one tap for 20:00), turn it on, try it.
 * The notification permission is asked only when the reminder is turned on.
 */
@SuppressLint("InlinedApi") // POST_NOTIFICATIONS is only asked on Android 13+.
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReminderSheet(app: PhotoTriageApp, onDismiss: () -> Unit, onMessage: (String) -> Unit) {
    val context = LocalContext.current
    val saved = app.settings.current
    var hour by rememberSaveable { mutableIntStateOf(saved.reminderHour) }
    var minute by rememberSaveable { mutableIntStateOf(saved.reminderMinute) }
    var showPicker by rememberSaveable { mutableStateOf(false) }
    var notifDenied by rememberSaveable { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val time = formatTime(hour, minute)
    val setMessage = stringResource(R.string.reminder_set_message, time)
    val offMessage = stringResource(R.string.reminder_off_message)

    fun turnOn() {
        app.settings.update { it.copy(reminderEnabled = true, reminderHour = hour, reminderMinute = minute) }
        ReminderScheduler.schedule(context, hour, minute)
        onMessage(setMessage)
        onDismiss()
    }

    fun needsPermission() = Build.VERSION.SDK_INT >= 33 &&
        ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED

    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted && Notifications.canPost(context)) turnOn() else notifDenied = true
    }

    fun tryNow() {
        if (needsPermission()) {
            permission.launch(Manifest.permission.POST_NOTIFICATIONS)
            return
        }
        if (!Notifications.canPost(context)) {
            notifDenied = true
            return
        }
        scope.launch { Notifications.showReminder(context, ReminderCheck.pendingCount(app)) }
    }

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(
            // Scrolls on short or landscape screens, so the buttons are always reachable.
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).navigationBarsPadding()
                .padding(start = 24.dp, end = 24.dp, bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.Notifications, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.size(10.dp))
                Text(stringResource(R.string.reminder_title), style = MaterialTheme.typography.headlineSmall)
            }
            Text(stringResource(R.string.reminder_sheet_desc), style = MaterialTheme.typography.bodyMedium)

            // The chosen time, big; tap to pick any other time.
            Surface(
                onClick = { showPicker = true },
                shape = RoundedCornerShape(20.dp),
                color = MaterialTheme.colorScheme.primaryContainer,
                contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(Modifier.padding(vertical = 14.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(time, style = MaterialTheme.typography.displayMedium, fontWeight = FontWeight.SemiBold)
                    Text(stringResource(R.string.reminder_change_time), style = MaterialTheme.typography.labelLarge)
                }
            }
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                QUICK_TIMES.forEach { (h, m) ->
                    FilterChip(
                        selected = h == hour && m == minute,
                        onClick = { hour = h; minute = m },
                        label = { Text(formatTime(h, m), maxLines = 1) },
                    )
                }
            }
            if (notifDenied) {
                Text(
                    stringResource(R.string.settings_notif_denied),
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodyMedium,
                )
                TextButton(onClick = { openAppSettings(context) }) { Text(stringResource(R.string.action_open_settings)) }
            }
            Button(
                onClick = {
                    when {
                        needsPermission() -> permission.launch(Manifest.permission.POST_NOTIFICATIONS)
                        !Notifications.canPost(context) -> notifDenied = true
                        else -> turnOn()
                    }
                },
                modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
            ) {
                Text(
                    if (saved.reminderEnabled) stringResource(R.string.reminder_save, time) else stringResource(R.string.reminder_enable, time),
                    textAlign = TextAlign.Center,
                )
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                if (saved.reminderEnabled) {
                    TextButton(onClick = {
                        app.settings.update { it.copy(reminderEnabled = false) }
                        ReminderScheduler.cancel(context)
                        onMessage(offMessage)
                        onDismiss()
                    }) { Text(stringResource(R.string.reminder_disable)) }
                }
                Spacer(Modifier.weight(1f))
                TextButton(onClick = ::tryNow) { Text(stringResource(R.string.reminder_try)) }
            }
        }
    }

    if (showPicker) {
        val tp = rememberTimePickerState(hour, minute)
        Dialog(onDismissRequest = { showPicker = false }) {
            Surface(shape = MaterialTheme.shapes.extraLarge, tonalElevation = 6.dp) {
                Column(Modifier.padding(20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        stringResource(R.string.time_picker_title), style = MaterialTheme.typography.labelLarge,
                        modifier = Modifier.fillMaxWidth().padding(bottom = 16.dp),
                    )
                    TimePicker(state = tp)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                        TextButton(onClick = { showPicker = false }) { Text(stringResource(R.string.action_cancel)) }
                        TextButton(onClick = {
                            hour = tp.hour
                            minute = tp.minute
                            showPicker = false
                        }) { Text(stringResource(R.string.action_ok)) }
                    }
                }
            }
        }
    }
}
