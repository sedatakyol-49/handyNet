package app.phototriage.ui.guide

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.phototriage.R
import app.phototriage.media.MediaQueries

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GuideScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val album = stringResource(R.string.backup_album_name)
    val folder = MediaQueries.BACKUP_FOLDER_NAME
    Scaffold(topBar = {
        TopAppBar(
            title = { Text(stringResource(R.string.guide_title)) },
            navigationIcon = {
                IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, stringResource(R.string.action_back)) }
            },
        )
    }) { padding ->
        Column(
            Modifier.padding(padding).fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(stringResource(R.string.guide_intro, album, folder), style = MaterialTheme.typography.bodyLarge)
            Section(stringResource(R.string.guide_copy_title), stringResource(R.string.guide_copy_body))
            Section(stringResource(R.string.guide_step1_title), stringResource(R.string.guide_step1_body))
            Section(stringResource(R.string.guide_step2_title), stringResource(R.string.guide_step2_body))
            Section(stringResource(R.string.guide_step3_title), stringResource(R.string.guide_step3_body, folder))
            Section(stringResource(R.string.guide_gphotos_title), stringResource(R.string.guide_gphotos_body, folder))
            Section(stringResource(R.string.guide_samsung_title), stringResource(R.string.guide_samsung_body))
            Section(stringResource(R.string.guide_whatsapp_title), stringResource(R.string.guide_whatsapp_body))
            Section(stringResource(R.string.guide_limits_title), stringResource(R.string.guide_limits_body))
            Text(stringResource(R.string.guide_no_album_option), style = MaterialTheme.typography.bodyMedium)

            val pm = context.packageManager
            pm.getLaunchIntentForPackage("com.google.android.apps.photos")?.let { intent ->
                OutlinedButton(onClick = { context.startActivity(intent) }) { Text(stringResource(R.string.guide_open_gphotos)) }
            }
            pm.getLaunchIntentForPackage("com.sec.android.gallery3d")?.let { intent ->
                OutlinedButton(onClick = { context.startActivity(intent) }) { Text(stringResource(R.string.guide_open_gallery)) }
            }

            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(stringResource(R.string.guide_check_title), style = MaterialTheme.typography.titleMedium)
                    val steps = listOf(
                        stringResource(R.string.guide_check_step1),
                        stringResource(R.string.guide_check_step2, stringResource(R.string.action_keep), stringResource(R.string.action_backup)),
                        stringResource(R.string.guide_check_step3),
                        stringResource(R.string.guide_check_step4),
                        stringResource(R.string.guide_check_step5),
                        stringResource(R.string.guide_check_step6),
                    )
                    steps.forEachIndexed { i, s ->
                        Row {
                            Text("${i + 1}.", style = MaterialTheme.typography.bodyMedium)
                            Spacer(Modifier.width(8.dp))
                            Text(s, style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
private fun Section(title: String, body: String) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.fillMaxWidth()) {
        Text(title, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
        Text(body, style = MaterialTheme.typography.bodyMedium)
    }
}

