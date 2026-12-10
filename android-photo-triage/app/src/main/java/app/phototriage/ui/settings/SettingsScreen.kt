package app.phototriage.ui.settings

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.phototriage.PhotoTriageApp
import app.phototriage.R
import app.phototriage.access.AccessLevel
import app.phototriage.access.PhotoAccess
import app.phototriage.locale.AppLanguage
import app.phototriage.locale.LanguageManager
import app.phototriage.media.MediaQueries
import app.phototriage.reminder.Notifications
import app.phototriage.reminder.ReminderScheduler
import app.phototriage.ui.DayRangePickerDialog
import app.phototriage.ui.currentLocale
import app.phototriage.ui.formatDaySec
import app.phototriage.ui.openAppSettings
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(app: PhotoTriageApp, onBack: () -> Unit, onOpenGuide: () -> Unit) {
    val context = LocalContext.current
    val settings by app.settings.state.collectAsStateWithLifecycle()
    var access by remember { mutableStateOf(PhotoAccess.level(context)) }
    var notifDenied by remember { mutableStateOf(false) }
    var showTimePicker by remember { mutableStateOf(false) }
    var showRangePicker by remember { mutableStateOf(false) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        access = PhotoAccess.level(context)
        if (settings.reminderEnabled && !Notifications.canPost(context)) notifDenied = true
    }

    fun enableReminder() {
        app.settings.update { it.copy(reminderEnabled = true) }
        ReminderScheduler.schedule(context, settings.reminderHour, settings.reminderMinute)
        notifDenied = !Notifications.canPost(context)
    }
    val notifPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) enableReminder() else notifDenied = true
    }

    Scaffold(topBar = {
        TopAppBar(
            title = { Text(stringResource(R.string.settings_title)) },
            navigationIcon = {
                IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, stringResource(R.string.action_back)) }
            },
        )
    }) { padding ->
        Column(
            Modifier.padding(padding).fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // Language
            SectionTitle(stringResource(R.string.settings_language))
            val current = LanguageManager.current()
            Column(Modifier.selectableGroup()) {
                listOf(
                    AppLanguage.SYSTEM to R.string.lang_system,
                    AppLanguage.TURKISH to R.string.lang_tr,
                    AppLanguage.GERMAN to R.string.lang_de,
                    AppLanguage.ENGLISH to R.string.lang_en,
                ).forEach { (lang, label) ->
                    Row(
                        Modifier.fillMaxWidth()
                            .selectable(selected = current == lang, role = Role.RadioButton) {
                                if (current != lang) LanguageManager.apply(context, lang, app.settings)
                            }
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = current == lang, onClick = null)
                        Text(stringResource(label), Modifier.padding(start = 12.dp))
                    }
                }
            }
            HorizontalDivider()

            // Reminder
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    SectionTitle(stringResource(R.string.settings_reminder))
                    Text(stringResource(R.string.settings_reminder_desc), style = MaterialTheme.typography.bodyMedium)
                }
                Switch(checked = settings.reminderEnabled, onCheckedChange = { on ->
                    if (on) {
                        // The notification permission is only asked when the reminder is turned on.
                        if (Build.VERSION.SDK_INT >= 33 && !Notifications.canPost(context)) {
                            notifPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
                        } else enableReminder()
                    } else {
                        app.settings.update { it.copy(reminderEnabled = false) }
                        ReminderScheduler.cancel(context)
                        notifDenied = false
                    }
                })
            }
            val time = DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT).withLocale(currentLocale())
                .format(LocalTime.of(settings.reminderHour, settings.reminderMinute))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.settings_reminder_time, time), Modifier.weight(1f))
                TextButton(onClick = { showTimePicker = true }) { Text(stringResource(R.string.settings_reminder_change_time)) }
            }
            if (notifDenied) {
                Text(stringResource(R.string.settings_notif_denied), color = MaterialTheme.colorScheme.error)
                OutlinedButton(onClick = { openAppSettings(context) }) { Text(stringResource(R.string.action_open_settings)) }
            }
            HorizontalDivider()

            // Review period
            SectionTitle(stringResource(R.string.settings_review_range))
            if (settings.baselineStartSec > 0) Text(stringResource(R.string.settings_start_date, formatDaySec(settings.baselineStartSec)))
            val aStart = settings.archiveStartSec
            val aEnd = settings.archiveEndSec
            if (aStart != null && aEnd != null) {
                val range = stringResource(R.string.range_value, formatDaySec(aStart), formatDaySec(aEnd - 86_400))
                Text(stringResource(R.string.settings_archive, range))
                OutlinedButton(onClick = { app.settings.update { it.copy(archiveStartSec = null, archiveEndSec = null) } }) {
                    Text(stringResource(R.string.settings_archive_remove))
                }
            } else {
                Text(stringResource(R.string.settings_archive_none), color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            OutlinedButton(onClick = { showRangePicker = true }) { Text(stringResource(R.string.settings_archive_pick)) }
            HorizontalDivider()

            // Album
            SectionTitle(stringResource(R.string.settings_album))
            Text(stringResource(R.string.settings_album_desc, stringResource(R.string.backup_album_name), MediaQueries.BACKUP_FOLDER_NAME))
            Button(onClick = onOpenGuide) { Text(stringResource(R.string.settings_backup_guide)) }
            HorizontalDivider()

            // Access
            SectionTitle(stringResource(R.string.settings_access))
            Text(
                stringResource(
                    when (access) {
                        AccessLevel.FULL -> R.string.access_full
                        AccessLevel.PARTIAL -> R.string.access_partial
                        AccessLevel.NONE -> R.string.access_none
                    }
                )
            )
            OutlinedButton(onClick = { openAppSettings(context) }) { Text(stringResource(R.string.action_open_settings)) }
            Spacer(Modifier.height(24.dp))
        }
    }

    if (showTimePicker) {
        val tp = rememberTimePickerState(settings.reminderHour, settings.reminderMinute)
        Dialog(onDismissRequest = { showTimePicker = false }) {
            Surface(shape = MaterialTheme.shapes.extraLarge, tonalElevation = 6.dp) {
                Column(Modifier.padding(20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(stringResource(R.string.time_picker_title), style = MaterialTheme.typography.labelLarge,
                        modifier = Modifier.fillMaxWidth().padding(bottom = 16.dp))
                    TimePicker(state = tp)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                        TextButton(onClick = { showTimePicker = false }) { Text(stringResource(R.string.action_cancel)) }
                        TextButton(onClick = {
                            showTimePicker = false
                            app.settings.update { it.copy(reminderHour = tp.hour, reminderMinute = tp.minute) }
                            if (settings.reminderEnabled) ReminderScheduler.schedule(context, tp.hour, tp.minute)
                        }) { Text(stringResource(R.string.action_ok)) }
                    }
                }
            }
        }
    }
    if (showRangePicker) {
        DayRangePickerDialog(onDismiss = { showRangePicker = false }) { s, e ->
            showRangePicker = false
            app.settings.update { it.copy(archiveStartSec = s, archiveEndSec = e) }
        }
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(text, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
}
