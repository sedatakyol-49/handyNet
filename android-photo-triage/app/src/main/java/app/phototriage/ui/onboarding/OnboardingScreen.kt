package app.phototriage.ui.onboarding

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import app.phototriage.ui.AppIcons
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import app.phototriage.PhotoTriageApp
import app.phototriage.R
import app.phototriage.access.AccessLevel
import app.phototriage.access.PhotoAccess
import app.phototriage.media.MediaQueries
import app.phototriage.ui.DayRangePickerDialog
import app.phototriage.ui.formatDaySec
import app.phototriage.ui.openAppSettings
import app.phototriage.ui.startOfTodaySec

@Composable
fun OnboardingScreen(app: PhotoTriageApp, onDone: () -> Unit) {
    val context = LocalContext.current
    var step by rememberSaveable { mutableIntStateOf(0) }
    var archive by rememberSaveable { mutableStateOf(false) } // default: "Start from today"
    var archiveStart by rememberSaveable { mutableStateOf<Long?>(null) }
    var archiveEnd by rememberSaveable { mutableStateOf<Long?>(null) }
    var showPicker by rememberSaveable { mutableStateOf(false) }
    var denied by rememberSaveable { mutableStateOf(false) }

    fun finish() {
        val useArchive = archive && archiveStart != null && archiveEnd != null
        app.settings.update {
            it.copy(
                onboarded = true,
                baselineStartSec = startOfTodaySec(),
                archiveStartSec = if (useArchive) archiveStart else null,
                archiveEndSec = if (useArchive) archiveEnd else null,
                onboardedAtMillis = System.currentTimeMillis(),
            )
        }
        onDone()
    }

    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        if (PhotoAccess.level(context) != AccessLevel.NONE) finish() else denied = true
    }

    Column(Modifier.fillMaxSize().safeDrawingPadding()) {
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            when (step) {
                0 -> {
                    Text(stringResource(R.string.onb_welcome_title), style = MaterialTheme.typography.headlineSmall)
                    Text(stringResource(R.string.onb_welcome_body))
                    val album = stringResource(R.string.backup_album_name)
                    Decision(Icons.Outlined.Delete, stringResource(R.string.onb_decision_trash))
                    Decision(AppIcons.Phone, stringResource(R.string.onb_decision_keep))
                    Decision(AppIcons.Backup, stringResource(R.string.onb_decision_backup, album))
                    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)) {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(stringResource(R.string.onb_copy_note_title), style = MaterialTheme.typography.titleSmall)
                            Text(stringResource(R.string.onb_copy_note, MediaQueries.BACKUP_FOLDER_NAME))
                        }
                    }
                }
                1 -> {
                    Text(stringResource(R.string.onb_start_title), style = MaterialTheme.typography.headlineSmall)
                    Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Choice(!archive, stringResource(R.string.onb_start_today), stringResource(R.string.onb_start_today_desc)) { archive = false }
                        Choice(archive, stringResource(R.string.onb_start_archive), stringResource(R.string.onb_start_archive_desc)) { archive = true }
                    }
                    if (archive) {
                        val s = archiveStart
                        val e = archiveEnd
                        if (s != null && e != null) {
                            Text(stringResource(R.string.range_value, formatDaySec(s), formatDaySec(e - 86_400)))
                        }
                        OutlinedButton(onClick = { showPicker = true }) { Text(stringResource(R.string.onb_pick_range)) }
                    }
                }
                else -> {
                    Text(stringResource(R.string.onb_permission_title), style = MaterialTheme.typography.headlineSmall)
                    Text(stringResource(R.string.onb_permission_body))
                    Text(stringResource(R.string.onb_permission_partial_hint), style = MaterialTheme.typography.bodyMedium)
                    if (denied) {
                        Text(stringResource(R.string.onb_permission_denied), color = MaterialTheme.colorScheme.error)
                        OutlinedButton(onClick = { openAppSettings(context) }) { Text(stringResource(R.string.action_open_settings)) }
                    }
                }
            }
        }
        Row(
            Modifier.fillMaxWidth().navigationBarsPadding().padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (step > 0) TextButton(onClick = { step-- }) { Text(stringResource(R.string.action_back)) }
            Spacer(Modifier.weight(1f))
            when (step) {
                0 -> Button(onClick = { step = 1 }, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.action_continue)) }
                1 -> Button(
                    onClick = { step = 2 },
                    enabled = !archive || (archiveStart != null && archiveEnd != null),
                    modifier = Modifier.heightIn(min = 48.dp),
                ) { Text(stringResource(R.string.action_continue)) }
                else -> if (denied) {
                    Button(onClick = { finish() }, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.onb_start)) }
                } else {
                    Button(
                        onClick = {
                            if (PhotoAccess.level(context) == AccessLevel.FULL) finish()
                            else permissionLauncher.launch(PhotoAccess.permissionsToRequest())
                        },
                        modifier = Modifier.heightIn(min = 48.dp),
                    ) { Text(stringResource(R.string.onb_permission_button)) }
                }
            }
        }
    }
    if (showPicker) {
        DayRangePickerDialog(onDismiss = { showPicker = false }) { s, e ->
            archiveStart = s; archiveEnd = e; showPicker = false
        }
    }
}

@Composable
private fun Decision(icon: ImageVector, text: String) {
    Row(verticalAlignment = Alignment.Top) {
        Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(24.dp))
        Spacer(Modifier.size(12.dp))
        Text(text)
    }
}

@Composable
private fun Choice(selected: Boolean, title: String, desc: String, onClick: () -> Unit) {
    Card(
        colors = CardDefaults.cardColors(
            containerColor = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainer,
        ),
        modifier = Modifier.fillMaxWidth().selectable(selected = selected, role = Role.RadioButton, onClick = onClick),
    ) {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.Top) {
            RadioButton(selected = selected, onClick = null)
            Column(Modifier.padding(start = 12.dp)) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                Text(desc, style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}
