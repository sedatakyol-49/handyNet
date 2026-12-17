package app.phototriage.ui.viewer

import android.content.Intent
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Surface
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import app.phototriage.media.Thumb
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material.icons.Icons
import app.phototriage.ui.AppIcons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.phototriage.R
import app.phototriage.media.MediaItem
import app.phototriage.ui.review.DecisionButton
import app.phototriage.ui.review.ReviewUiState
import app.phototriage.ui.review.rememberLabelFit
import app.phototriage.ui.sourceLabel
import coil.compose.AsyncImage

/** Full-screen view of the group's photos. Full resolution is only loaded here, sized to the screen. */
@Composable
fun ViewerScreen(
    state: ReviewUiState,
    startId: Long,
    uriFor: (Long) -> Uri,
    loadMeta: suspend (Long) -> MediaItem?,
    snackbarHostState: SnackbarHostState,
    onBack: () -> Unit,
    onTrash: (Long) -> Unit,
    onKeep: (Long) -> Unit,
    onBackup: (Long) -> Unit,
) {
    val ids = state.remaining
    LaunchedEffect(ids.isEmpty()) { if (ids.isEmpty()) onBack() }
    if (ids.isEmpty()) return
    val startIndex = remember { ids.indexOf(startId).coerceAtLeast(0) }
    val pager = rememberPagerState(initialPage = startIndex) { ids.size }
    val currentId = ids.getOrNull(pager.currentPage.coerceAtMost(ids.size - 1))

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        val videos = remember(state.entries) { state.entries.filter { it.isVideo }.mapTo(HashSet()) { it.id } }
        HorizontalPager(state = pager, key = { ids[it] }, modifier = Modifier.fillMaxSize()) { page ->
            val id = ids[page]
            if (id in videos) VideoPage(uriFor(id)) else ZoomableImage(uriFor(id))
        }
        var meta by remember { mutableStateOf<MediaItem?>(null) }
        LaunchedEffect(currentId) { meta = currentId?.let { loadMeta(it) } }
        Row(
            Modifier.fillMaxWidth().background(Color.Black.copy(alpha = 0.45f)).statusBarsPadding().padding(4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Outlined.ArrowBack, stringResource(R.string.action_back), tint = Color.White)
            }
            Text(
                stringResource(R.string.viewer_position, pager.currentPage + 1, ids.size),
                color = Color.White, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f),
            )
            meta?.let { Text(sourceLabel(it.source), color = Color.White, modifier = Modifier.padding(end = 12.dp)) }
        }
        Column(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                .background(Color.Black.copy(alpha = 0.55f)).navigationBarsPadding().padding(12.dp),
        ) {
            SnackbarHost(snackbarHostState)
            if (state.busy) LinearProgressIndicator(Modifier.fillMaxWidth().padding(bottom = 8.dp))
            val fit = rememberLabelFit()
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val id = currentId ?: return@Row
                DecisionButton(
                    Icons.Outlined.Delete, stringResource(R.string.action_trash),
                    MaterialTheme.colorScheme.errorContainer, MaterialTheme.colorScheme.onErrorContainer,
                    enabled = !state.busy, modifier = Modifier.weight(1f), fit = fit,
                ) { onTrash(id) }
                DecisionButton(
                    AppIcons.Phone, stringResource(R.string.action_keep),
                    MaterialTheme.colorScheme.secondaryContainer, MaterialTheme.colorScheme.onSecondaryContainer,
                    enabled = !state.busy, modifier = Modifier.weight(1f), fit = fit,
                ) { onKeep(id) }
                DecisionButton(
                    AppIcons.Backup, stringResource(R.string.action_backup),
                    MaterialTheme.colorScheme.primaryContainer, MaterialTheme.colorScheme.onPrimaryContainer,
                    enabled = !state.busy, modifier = Modifier.weight(1f), fit = fit,
                ) { onBackup(id) }
            }
        }
    }
}

/** A video: large preview; the play button opens the phone's own video player. */
@Composable
private fun VideoPage(uri: Uri) {
    val context = LocalContext.current
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        AsyncImage(model = Thumb(uri), contentDescription = null, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize())
        Surface(
            onClick = {
                val intent = Intent(Intent.ACTION_VIEW).setDataAndType(uri, "video/*").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                runCatching { context.startActivity(intent) }
            },
            shape = CircleShape,
            color = Color.Black.copy(alpha = 0.6f),
            contentColor = Color.White,
            modifier = Modifier.size(84.dp),
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(Icons.Filled.PlayArrow, contentDescription = stringResource(R.string.viewer_play), modifier = Modifier.size(52.dp))
            }
        }
    }
}

@Composable
private fun ZoomableImage(uri: Uri) {
    var scale by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }
    Box(
        Modifier
            .fillMaxSize()
            .pointerInput(Unit) {
                detectTapGestures(onDoubleTap = {
                    if (scale > 1f) { scale = 1f; offset = Offset.Zero } else scale = 2.5f
                })
            }
            .pointerInput(Unit) {
                // Pinch with two fingers, pan only while zoomed; single-finger swipes go to the pager.
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    do {
                        val event = awaitPointerEvent()
                        val fingers = event.changes.count { it.pressed }
                        if (fingers >= 2 || scale > 1f) {
                            scale = (scale * event.calculateZoom()).coerceIn(1f, 5f)
                            offset = if (scale == 1f) Offset.Zero else offset + event.calculatePan()
                            event.changes.forEach { if (it.positionChanged()) it.consume() }
                        }
                    } while (event.changes.any { it.pressed })
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        AsyncImage(
            model = uri,
            contentDescription = null,
            modifier = Modifier.fillMaxSize().graphicsLayer(
                scaleX = scale, scaleY = scale, translationX = offset.x, translationY = offset.y,
            ),
        )
    }
}
