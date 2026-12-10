package app.phototriage.ui.review

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import app.phototriage.ui.AppIcons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.times
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.paging.compose.LazyPagingItems
import androidx.paging.compose.itemKey
import app.phototriage.R
import app.phototriage.access.AccessLevel
import app.phototriage.media.MediaItem
import app.phototriage.media.Thumb
import app.phototriage.ui.formatDaySec
import app.phototriage.ui.sourceLabel
import coil.compose.AsyncImage

/** Everything the review screen can ask for. Defaults are no-ops (used by previews/tests). */
open class ReviewActions {
    open fun open(id: Long) {}
    open fun toggle(id: Long) {}
    open fun selectAll() {}
    open fun clearSelection() {}
    open fun trash(ids: Set<Long>) {}
    open fun keep(ids: Set<Long>) {}
    open fun backup(ids: Set<Long>) {}
    open fun keepRest() {}
    open fun showNew() {}
    open fun requestAccess() {}
    open fun openAppSettings() {}
    open fun openSettings() {}
    open fun openGuide() {}
    open fun hideFirstCheck() {}
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReviewContent(
    state: ReviewUiState,
    items: LazyPagingItems<MediaItem>,
    actions: ReviewActions,
    snackbarHostState: SnackbarHostState = remember { SnackbarHostState() },
    thumbnail: @Composable (MediaItem, Modifier) -> Unit = { item, m ->
        AsyncImage(model = Thumb(item.uri), contentDescription = null, contentScale = ContentScale.Crop, modifier = m)
    },
) {
    var confirmKeepRest by rememberSaveable { mutableStateOf(false) }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.home_title), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                actions = {
                    IconButton(onClick = actions::openGuide) {
                        Icon(AppIcons.Backup, contentDescription = stringResource(R.string.settings_backup_guide))
                    }
                    IconButton(onClick = actions::openSettings) {
                        Icon(Icons.Outlined.Settings, contentDescription = stringResource(R.string.action_settings))
                    }
                },
            )
        },
        bottomBar = {
            if (state.access != AccessLevel.NONE && (state.selecting || state.remaining.isNotEmpty())) {
                ReviewBottomBar(state, actions, onKeepRest = { confirmKeepRest = true })
            }
        },
        snackbarHost = { SnackbarHost(snackbarHostState) },
    ) { padding ->
        Box(Modifier.padding(padding).fillMaxSize()) {
            when {
                state.access == AccessLevel.NONE -> NoAccess(actions)
                else -> ReviewGrid(state, items, actions, thumbnail)
            }
        }
    }
    if (confirmKeepRest) {
        val n = state.remaining.size
        AlertDialog(
            onDismissRequest = { confirmKeepRest = false },
            title = { Text(stringResource(R.string.keep_rest_confirm_title)) },
            text = { Text(pluralStringResource(R.plurals.keep_rest_confirm_body, n, n)) },
            confirmButton = {
                TextButton(onClick = { confirmKeepRest = false; actions.keepRest() }) { Text(stringResource(R.string.action_ok)) }
            },
            dismissButton = {
                TextButton(onClick = { confirmKeepRest = false }) { Text(stringResource(R.string.action_cancel)) }
            },
        )
    }
}

@Composable
private fun NoAccess(actions: ReviewActions) {
    Column(
        Modifier.fillMaxSize().padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(stringResource(R.string.no_access_title), style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
        Spacer(Modifier.height(8.dp))
        Text(stringResource(R.string.no_access_body), textAlign = TextAlign.Center)
        Spacer(Modifier.height(16.dp))
        Button(onClick = actions::requestAccess) { Text(stringResource(R.string.onb_permission_button)) }
        TextButton(onClick = actions::openAppSettings) { Text(stringResource(R.string.action_open_settings)) }
    }
}

@Composable
private fun ReviewGrid(
    state: ReviewUiState,
    items: LazyPagingItems<MediaItem>,
    actions: ReviewActions,
    thumbnail: @Composable (MediaItem, Modifier) -> Unit,
) {
    val gridState = rememberLazyGridState()
    LazyVerticalGrid(
        columns = GridCells.Adaptive(104.dp),
        state = gridState,
        modifier = Modifier.fillMaxSize(),
        horizontalArrangement = Arrangement.spacedBy(3.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        item(span = { GridItemSpan(maxLineSpan) }, key = "header") { Header(state, actions) }
        if (state.loading) {
            item(span = { GridItemSpan(maxLineSpan) }, key = "loading") {
                Box(Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            }
        } else if (state.remaining.isEmpty()) {
            item(span = { GridItemSpan(maxLineSpan) }, key = "empty") { AllDone() }
        } else {
            items(count = items.itemCount, key = items.itemKey { it.id }) { index ->
                val item = items[index]
                if (item != null) {
                    PhotoCell(
                        item = item,
                        selected = item.id in state.selection,
                        selecting = state.selecting,
                        onClick = { if (state.selecting) actions.toggle(item.id) else actions.open(item.id) },
                        onLongClick = { actions.toggle(item.id) },
                        thumbnail = thumbnail,
                    )
                } else {
                    Box(Modifier.aspectRatio(1f).background(MaterialTheme.colorScheme.surfaceVariant))
                }
            }
        }
        item(span = { GridItemSpan(maxLineSpan) }, key = "bottom-space") { Spacer(Modifier.height(16.dp)) }
    }
}

@Composable
private fun Header(state: ReviewUiState, actions: ReviewActions) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (!state.loading) {
            val n = state.remaining.size
            Text(
                pluralStringResource(R.plurals.photos_to_review, n, n),
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.SemiBold,
            )
            if (state.access == AccessLevel.FULL && state.periodStartSec > 0) {
                Text(
                    stringResource(R.string.home_period_since, formatDaySec(state.periodStartSec)),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        if (state.access == AccessLevel.PARTIAL) {
            Banner(
                text = stringResource(R.string.partial_banner),
                action = stringResource(R.string.partial_expand),
                onAction = actions::requestAccess,
                container = MaterialTheme.colorScheme.tertiaryContainer,
                stacked = true,
            )
        }
        if (state.newCount > 0) {
            Banner(
                text = pluralStringResource(R.plurals.new_photos_arrived, state.newCount, state.newCount),
                action = stringResource(R.string.home_show_new),
                onAction = actions::showNew,
                container = MaterialTheme.colorScheme.secondaryContainer,
            )
        }
        if (state.showFirstCheck) FirstCheckCard(state, actions)
    }
}

@Composable
private fun Banner(text: String, action: String, onAction: () -> Unit, container: Color, stacked: Boolean = false) {
    Surface(color = container, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
        if (stacked) {
            // Longer notice: text over the full width, action below on the right.
            Column(Modifier.padding(start = 16.dp, end = 4.dp, top = 10.dp, bottom = 2.dp)) {
                Text(text, Modifier.padding(end = 12.dp), style = MaterialTheme.typography.bodyMedium)
                TextButton(onClick = onAction, modifier = Modifier.align(Alignment.End)) { Text(action) }
            }
        } else {
            Row(Modifier.padding(start = 16.dp, end = 4.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(text, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                TextButton(onClick = onAction, modifier = Modifier.widthIn(max = 132.dp)) {
                    Text(action, textAlign = TextAlign.Center)
                }
            }
        }
    }
}

@Composable
private fun FirstCheckCard(state: ReviewUiState, actions: ReviewActions) {
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(stringResource(R.string.first_check_title), style = MaterialTheme.typography.titleMedium)
            Text(stringResource(R.string.first_check_body), style = MaterialTheme.typography.bodyMedium)
            CheckLine(state.firstCheckKeepDone, stringResource(R.string.first_check_step_keep))
            CheckLine(state.firstCheckBackupDone, stringResource(R.string.first_check_step_backup))
            Row(horizontalArrangement = Arrangement.End, modifier = Modifier.fillMaxWidth()) {
                TextButton(onClick = actions::hideFirstCheck) { Text(stringResource(R.string.first_check_dismiss)) }
                TextButton(onClick = actions::openGuide) { Text(stringResource(R.string.first_check_how)) }
            }
        }
    }
}

@Composable
private fun CheckLine(done: Boolean, text: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(
            if (done) Icons.Filled.CheckCircle else AppIcons.RadioUnchecked,
            contentDescription = null,
            tint = if (done) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
            modifier = Modifier.size(20.dp),
        )
        Spacer(Modifier.size(8.dp))
        Text(text, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun AllDone() {
    Column(Modifier.fillMaxWidth().padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Icon(AppIcons.DoneAll, contentDescription = null, modifier = Modifier.size(48.dp), tint = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.height(8.dp))
        Text(stringResource(R.string.home_all_done_title), style = MaterialTheme.typography.titleLarge)
        Text(stringResource(R.string.home_all_done_body), textAlign = TextAlign.Center)
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun PhotoCell(
    item: MediaItem,
    selected: Boolean,
    selecting: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    thumbnail: @Composable (MediaItem, Modifier) -> Unit,
) {
    val haptics = LocalHapticFeedback.current
    val label = sourceLabel(item.source)
    val cd = stringResource(R.string.cd_photo, label)
    val selectedCd = stringResource(R.string.cd_selected)
    Box(
        Modifier
            .aspectRatio(1f)
            .semantics {
                contentDescription = if (selected) "$cd, $selectedCd" else cd
                this.selected = selected
            }
            .combinedClickable(
                onClick = onClick,
                onLongClick = { haptics.performHapticFeedback(HapticFeedbackType.LongPress); onLongClick() },
            ),
    ) {
        thumbnail(item, Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceVariant))
        if (selected) Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.35f)))
        Text(
            label,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            color = Color.White,
            style = MaterialTheme.typography.labelSmall,
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(4.dp)
                .background(Color.Black.copy(alpha = 0.55f), RoundedCornerShape(4.dp))
                .padding(horizontal = 4.dp, vertical = 1.dp),
        )
        if (selecting) {
            Box(Modifier.align(Alignment.TopEnd).padding(6.dp)) {
                if (selected) {
                    Icon(
                        Icons.Filled.CheckCircle, contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(26.dp).background(Color.White, CircleShape),
                    )
                } else {
                    Box(Modifier.size(24.dp).clip(CircleShape).border(2.dp, Color.White, CircleShape))
                }
            }
        }
    }
}

@Composable
private fun ReviewBottomBar(state: ReviewUiState, actions: ReviewActions, onKeepRest: () -> Unit) {
    Surface(tonalElevation = 3.dp, shadowElevation = 6.dp) {
        Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 12.dp, vertical = 8.dp)) {
            if (state.busy) LinearProgressIndicator(Modifier.fillMaxWidth().padding(bottom = 8.dp))
            if (state.selecting) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = actions::clearSelection) {
                        Icon(Icons.Outlined.Close, contentDescription = stringResource(R.string.clear_selection))
                    }
                    Text(
                        pluralStringResource(R.plurals.selected_count, state.selection.size, state.selection.size),
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.weight(1f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    TextButton(onClick = actions::selectAll) { Text(stringResource(R.string.select_all), maxLines = 1) }
                }
                Spacer(Modifier.height(6.dp))
                val fit = rememberLabelFit()
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    val sel = state.selection
                    DecisionButton(
                        Icons.Outlined.Delete, stringResource(R.string.action_trash),
                        MaterialTheme.colorScheme.errorContainer, MaterialTheme.colorScheme.onErrorContainer,
                        enabled = !state.busy, modifier = Modifier.weight(1f), fit = fit,
                    ) { actions.trash(sel) }
                    DecisionButton(
                        AppIcons.Phone, stringResource(R.string.action_keep),
                        MaterialTheme.colorScheme.secondaryContainer, MaterialTheme.colorScheme.onSecondaryContainer,
                        enabled = !state.busy, modifier = Modifier.weight(1f), fit = fit,
                    ) { actions.keep(sel) }
                    DecisionButton(
                        AppIcons.Backup, stringResource(R.string.action_backup),
                        MaterialTheme.colorScheme.primaryContainer, MaterialTheme.colorScheme.onPrimaryContainer,
                        enabled = !state.busy, modifier = Modifier.weight(1f), fit = fit,
                    ) { actions.backup(sel) }
                }
            } else {
                Text(
                    stringResource(R.string.home_hint_long_press),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.fillMaxWidth().padding(bottom = 6.dp),
                    textAlign = TextAlign.Center,
                )
                val n = state.remaining.size
                Button(
                    onClick = onKeepRest,
                    enabled = !state.busy && n > 0,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
                ) {
                    Icon(AppIcons.Phone, contentDescription = null, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.size(8.dp))
                    Text(pluralStringResource(R.plurals.keep_rest_button, n, n), textAlign = TextAlign.Center)
                }
            }
        }
    }
}

@Composable
fun DecisionButton(
    icon: ImageVector,
    label: String,
    container: Color,
    content: Color,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    fit: LabelFit? = null,
    onClick: () -> Unit,
) {
    Surface(
        onClick = onClick,
        enabled = enabled,
        color = container,
        contentColor = content,
        shape = RoundedCornerShape(16.dp),
        modifier = modifier.heightIn(min = 72.dp),
    ) {
        Column(
            Modifier.padding(horizontal = 4.dp, vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(24.dp))
            Spacer(Modifier.height(4.dp))
            // Up to two lines; the row shrinks a little if a long (German) word would be cut or split.
            FittingLabel(label, fit ?: rememberLabelFit())
        }
    }
}

/** True if a line ends in the middle of a word (the next line continues the same word). */
fun TextLayoutResult.splitsWord(text: String): Boolean = (0 until lineCount - 1).any { line ->
    val end = getLineEnd(line, visibleEnd = true)
    end in 1 until text.length && text[end - 1].isLetterOrDigit() && text[end].isLetterOrDigit()
}

/** True if lines were dropped or a line ends in an ellipsis. */
fun TextLayoutResult.isCutOff(): Boolean =
    multiParagraph.didExceedMaxLines || (0 until lineCount).any { isLineEllipsized(it) }

/** Shared text size for a row of buttons, so all labels shrink together. */
class LabelFit(val base: TextStyle) {
    var size by mutableStateOf(base.fontSize)
}

@Composable
fun rememberLabelFit(base: TextStyle = MaterialTheme.typography.labelLarge): LabelFit = remember(base) { LabelFit(base) }

@Composable
private fun FittingLabel(text: String, fit: LabelFit, maxLines: Int = 2, minSize: TextUnit = 10.sp) {
    val base = fit.base
    val size = fit.size
    val style = base.copy(fontSize = size, lineHeight = base.lineHeight * (size.value / base.fontSize.value))
    var fits by remember(text, size) { mutableStateOf(false) }
    Text(
        text,
        style = style,
        textAlign = TextAlign.Center,
        maxLines = maxLines,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier.drawWithContent { if (fits || size <= minSize) drawContent() },
        onTextLayout = { layout ->
            val bad = layout.isCutOff() || layout.splitsWord(text)
            if (bad && layout.layoutInput.style.fontSize == fit.size && fit.size > minSize) {
                fit.size = fit.size * 0.92f
            } else if (!bad) {
                fits = true
            }
        },
    )
}
