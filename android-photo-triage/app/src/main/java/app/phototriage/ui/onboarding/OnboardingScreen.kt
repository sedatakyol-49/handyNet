package app.phototriage.ui.onboarding

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.phototriage.PhotoTriageApp
import app.phototriage.R
import app.phototriage.access.AccessLevel
import app.phototriage.access.PhotoAccess
import app.phototriage.ui.AppIcons
import app.phototriage.ui.openAppSettings
import app.phototriage.ui.startOfTodaySec

/** One short page: what the three buttons do, then the photo permission. Review starts from today. */
@Composable
fun OnboardingScreen(app: PhotoTriageApp, onDone: () -> Unit) {
    val context = LocalContext.current
    var denied by rememberSaveable { mutableStateOf(false) }

    fun finish() {
        app.settings.update { it.copy(onboarded = true, baselineStartSec = startOfTodaySec()) }
        onDone()
    }

    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        if (PhotoAccess.level(context) != AccessLevel.NONE) finish() else denied = true
    }

    Column(Modifier.fillMaxSize().safeDrawingPadding().padding(24.dp)) {
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            Spacer(Modifier.height(16.dp))
            Text(stringResource(R.string.onb_welcome_title), style = MaterialTheme.typography.headlineMedium)
            Line(Icons.Outlined.Delete, stringResource(R.string.action_trash), stringResource(R.string.onb_decision_trash))
            Line(AppIcons.Phone, stringResource(R.string.action_keep), stringResource(R.string.onb_decision_keep))
            Line(AppIcons.Backup, stringResource(R.string.action_backup), stringResource(R.string.onb_decision_backup, stringResource(R.string.backup_album_name)))
            if (denied) Text(stringResource(R.string.onb_permission_denied), color = MaterialTheme.colorScheme.error)
        }
        Button(
            onClick = {
                if (PhotoAccess.level(context) == AccessLevel.FULL) finish()
                else permissionLauncher.launch(PhotoAccess.permissionsToRequest())
            },
            modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
        ) { Text(stringResource(R.string.onb_permission_button)) }
        if (denied) {
            TextButton(onClick = { openAppSettings(context) }, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.action_open_settings))
            }
            TextButton(onClick = { finish() }, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.action_continue)) }
        }
    }
}

@Composable
private fun Line(icon: ImageVector, title: String, text: String) {
    Row(verticalAlignment = Alignment.Top) {
        Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(28.dp))
        Spacer(Modifier.size(16.dp))
        Column {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
