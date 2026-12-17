package app.phototriage.ui.review

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.outlined.DateRange
import androidx.compose.material3.DateRangePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.rememberDateRangePickerState
import app.phototriage.media.SourceKind
import app.phototriage.review.Period
import app.phototriage.ui.formatEpochDay
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.outlined.Notifications
import app.phototriage.ui.formatDuration
import app.phototriage.ui.sourceIcon
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.ui.text.font.FontFamily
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
    open fun setPeriod(period: Period) {}
    open fun setSource(source: SourceKind?) {}
    open fun setVideosOnly() {}
    open fun openReminder() {}
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReviewContent(
    state: ReviewUiState,
    items: LazyPagingItems<MediaItem>,
    actions: ReviewActions,
    snackbarHostState: SnackbarHostState = remember { SnackbarHostState() },
    /** "20:00" when the daily reminder is on, null when off. */
    reminderTime: String? = null,
    thumbnail: @Composable (MediaItem, Modifier) -> Unit = { item, m ->
        AsyncImage(model = Thumb(item.uri), contentDescription = null, contentScale = ContentScale.Crop, modifier = m)
    },
) {
    var confirmKeepRest by rememberSaveable { mutableStateOf(false) }
    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        stringResource(R.string.app_name),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        fontWeight = FontWeight.SemiBold,
                    )
                },
                actions = {
                    // The backup guide is in the settings; the top bar keeps room for the title.
                    ReminderPill(reminderTime, actions::openReminder)
                    IconButton(onClick = actions::openSettings) {
                        Icon(Icons.Outlined.Settings, contentDescription = stringResource(R.string.action_settings))
                    }
                },
            )
        },
        bottomBar = {
            if (state.access != AccessLevel.NONE && !state.loading && (state.selecting || state.remaining.isNotEmpty())) {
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
        contentPadding = PaddingValues(horizontal = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        item(span = { GridItemSpan(maxLineSpan) }, key = "header") { Header(state, actions) }
        if (state.loading) {
            item(span = { GridItemSpan(maxLineSpan) }, key = "loading") {
                Box(Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            }
        } else if (state.remaining.isEmpty()) {
            item(span = { GridItemSpan(maxLineSpan) }, key = "empty") { AllDone(state, actions) }
        } else {
            items(count = items.itemCount, key = items.itemKey { it.id }) { index ->
                val item = items[index]
                if (item != null) {
                    PhotoCell(
                        item = item,
                        selected = item.id in state.selection,
                        onToggle = { actions.toggle(item.id) },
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Header(state: ReviewUiState, actions: ReviewActions) {
    var pickDate by rememberSaveable { mutableStateOf(false) }
    val today = state.todayEpochDay
    val period = state.period
    val custom: Pair<Long, Long>? = when (period) {
        is Period.Range -> period.fromEpochDay to period.toEpochDay
        is Period.Day -> period.epochDay.takeIf { it != today && it != today - 1 }?.let { it to it }
        Period.New -> null
    }
    Column(Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 8.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        // 1) Which day?
        ChipRow {
            Chip(stringResource(R.string.period_new), period == Period.New) { actions.setPeriod(Period.New) }
            Chip(stringResource(R.string.period_today), period == Period.Day(today)) { actions.setPeriod(Period.Day(today)) }
            Chip(stringResource(R.string.period_yesterday), period == Period.Day(today - 1)) { actions.setPeriod(Period.Day(today - 1)) }
            Chip(
                label = when {
                    custom == null -> stringResource(R.string.period_pick)
                    custom.first == custom.second -> formatEpochDay(custom.first)
                    else -> "${formatEpochDay(custom.first)} – ${formatEpochDay(custom.second)}"
                },
                selected = custom != null,
                icon = Icons.Outlined.DateRange,
            ) { pickDate = true }
        }
        if (!state.loading && state.entries.isNotEmpty()) {
            SummaryCard(state)
            // 2) From where?
            ChipRow {
                Chip("${stringResource(R.string.filter_all)} ${state.entries.size}", state.sourceFilter == null && !state.videosOnly) {
                    actions.setSource(null)
                }
                if (state.videoCount > 0) {
                    Chip("${stringResource(R.string.filter_videos)} ${state.videoCount}", state.videosOnly, AppIcons.Video) {
                        actions.setVideosOnly()
                    }
                }
                state.sourceCounts.forEach { (kind, count) ->
                    Chip("${sourceLabel(kind)} $count", state.sourceFilter == kind, sourceIcon(kind)) { actions.setSource(kind) }
                }
            }
        }
        Column(Modifier.padding(horizontal = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (state.access == AccessLevel.PARTIAL) {
                Banner(
                    text = stringResource(R.string.partial_banner),
                    action = stringResource(R.string.partial_expand),
                    onAction = actions::requestAccess,
                    container = MaterialTheme.colorScheme.tertiaryContainer,
                    stacked = true,
                )
            }
            if (state.videosMissing) {
                Banner(
                    text = stringResource(R.string.videos_missing_banner),
                    action = stringResource(R.string.videos_missing_action),
                    onAction = actions::requestAccess,
                    container = MaterialTheme.colorScheme.tertiaryContainer,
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
        }
    }
    if (pickDate) {
        val todayUtc = today * 86_400_000L
        val picker = rememberDateRangePickerState(
            initialSelectedStartDateMillis = (custom?.first ?: today) * 86_400_000L,
            initialSelectedEndDateMillis = (custom?.second ?: today) * 86_400_000L,
            selectableDates = object : SelectableDates {
                override fun isSelectableDate(utcTimeMillis: Long) = utcTimeMillis <= todayUtc
            },
        )
        DatePickerDialog(
            onDismissRequest = { pickDate = false },
            confirmButton = {
                TextButton(
                    enabled = picker.selectedStartDateMillis != null,
                    onClick = {
                        pickDate = false
                        val from = picker.selectedStartDateMillis?.div(86_400_000L) ?: return@TextButton
                        val to = picker.selectedEndDateMillis?.div(86_400_000L) ?: from
                        actions.setPeriod(if (from == to) Period.Day(from) else Period.Range(from, to))
                    },
                ) { Text(stringResource(R.string.action_ok)) }
            },
            dismissButton = { TextButton(onClick = { pickDate = false }) { Text(stringResource(R.string.action_cancel)) } },
        ) {
            // One tap = that day; a second tap on a later day = everything in between.
            DateRangePicker(
                state = picker,
                modifier = Modifier.height(480.dp),
                title = {
                    Text(stringResource(R.string.period_pick_hint), Modifier.padding(start = 24.dp, end = 12.dp, top = 16.dp))
                },
                showModeToggle = false,
            )
        }
    }
}

/** Big count of what is waiting, with the photo / video split. */
@Composable
private fun SummaryCard(state: ReviewUiState) {
    val n = state.entries.size
    Surface(
        color = MaterialTheme.colorScheme.primaryContainer,
        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
        shape = RoundedCornerShape(24.dp),
        modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp),
    ) {
        Row(Modifier.padding(horizontal = 20.dp, vertical = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                n.toString(),
                style = MaterialTheme.typography.displaySmall,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
            )
            Spacer(Modifier.size(16.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    stringResource(if (state.period == Period.New) R.string.summary_to_review else R.string.summary_on_date),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                val parts = buildList {
                    if (state.photoCount > 0) add(pluralStringResource(R.plurals.photos_count, state.photoCount, state.photoCount))
                    if (state.videoCount > 0) add(pluralStringResource(R.plurals.videos_count, state.videoCount, state.videoCount))
                }
                Text(parts.joinToString(" · "), style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

/** Bell in the top bar; shows the time when the daily reminder is on. */
@Composable
private fun ReminderPill(time: String?, onClick: () -> Unit) {
    val cd = stringResource(R.string.reminder_title)
    if (time == null) {
        IconButton(onClick = onClick) { Icon(Icons.Outlined.Notifications, contentDescription = cd) }
    } else {
        Surface(
            onClick = onClick,
            shape = CircleShape,
            color = MaterialTheme.colorScheme.secondaryContainer,
            contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
            modifier = Modifier.padding(end = 4.dp).semantics { contentDescription = "$cd $time" },
        ) {
            Row(Modifier.padding(horizontal = 10.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.Notifications, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.size(4.dp))
                Text(time, style = MaterialTheme.typography.labelLarge, maxLines = 1)
            }
        }
    }
}

@Composable
private fun ChipRow(content: @Composable () -> Unit) {
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) { content() }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Chip(label: String, selected: Boolean, icon: ImageVector? = null, onClick: () -> Unit) {
    FilterChip(
        selected = selected,
        onClick = onClick,
        label = { Text(label, maxLines = 1) },
        leadingIcon = icon?.let { { Icon(it, contentDescription = null, modifier = Modifier.size(18.dp)) } },
    )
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
private fun AllDone(state: ReviewUiState, actions: ReviewActions) {
    val day = state.period != Period.New
    Column(
        Modifier.fillMaxWidth().padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (!day && state.loadError == null) {
            Icon(AppIcons.DoneAll, contentDescription = null, modifier = Modifier.size(48.dp), tint = MaterialTheme.colorScheme.primary)
        }
        when {
            state.loadError != null -> {
                Text(stringResource(R.string.error_load), style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
                Text(state.loadError, style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center)
            }
            day -> Text(stringResource(R.string.empty_day), style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
            else -> {
                Text(stringResource(R.string.home_all_done_title), style = MaterialTheme.typography.titleLarge)
                Text(stringResource(R.string.home_all_done_body), textAlign = TextAlign.Center)
            }
        }
        // Explain what the app can see, so an empty date is not a mystery.
        val lib = state.library
        if (lib != null && state.loadError == null) {
            val text = if (lib.count == 0) {
                stringResource(R.string.library_none)
            } else {
                pluralStringResource(
                    R.plurals.library_summary, lib.count, lib.count,
                    formatEpochDay(lib.oldestMillis.toLocalEpochDay()), formatEpochDay(lib.newestMillis.toLocalEpochDay()),
                )
            }
            Text(text, style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        state.diagnostics?.let { diag ->
            Spacer(Modifier.height(8.dp))
            Text(stringResource(R.string.diagnostics_title), style = MaterialTheme.typography.labelLarge, textAlign = TextAlign.Center)
            SelectionContainer {
                Text(
                    diag,
                    style = MaterialTheme.typography.bodySmall,
                    fontFamily = FontFamily.Monospace,
                    textAlign = TextAlign.Center,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        if (state.access == AccessLevel.PARTIAL) {
            Text(stringResource(R.string.empty_partial), textAlign = TextAlign.Center, style = MaterialTheme.typography.bodyMedium)
            Button(onClick = actions::requestAccess) { Text(stringResource(R.string.partial_expand)) }
        }
    }
}

private fun Long.toLocalEpochDay(): Long =
    java.time.Instant.ofEpochMilli(this).atZone(java.time.ZoneId.systemDefault()).toLocalDate().toEpochDay()

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun PhotoCell(
    item: MediaItem,
    selected: Boolean,
    onToggle: () -> Unit,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    thumbnail: @Composable (MediaItem, Modifier) -> Unit,
) {
    val haptics = LocalHapticFeedback.current
    val label = sourceLabel(item.source)
    val cd = stringResource(if (item.isVideo) R.string.cd_video else R.string.cd_photo, label)
    val selectedCd = stringResource(R.string.cd_selected)
    val inset by animateDpAsState(if (selected) 6.dp else 0.dp, label = "inset")
    val primary = MaterialTheme.colorScheme.primary
    Box(
        Modifier
            .aspectRatio(1f)
            .clip(RoundedCornerShape(12.dp))
            .background(if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant)
            .semantics {
                contentDescription = if (selected) "$cd, $selectedCd" else cd
                this.selected = selected
            }
            .combinedClickable(
                onClick = onClick,
                onLongClick = { haptics.performHapticFeedback(HapticFeedbackType.LongPress); onLongClick() },
            ),
    ) {
        thumbnail(
            item,
            Modifier.fillMaxSize().padding(inset).clip(RoundedCornerShape(if (selected) 8.dp else 12.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant),
        )
        if (selected) Box(Modifier.fillMaxSize().border(3.dp, primary, RoundedCornerShape(12.dp)))
        // Source, bottom left.
        Row(
            Modifier
                .align(Alignment.BottomStart)
                .padding(start = 4.dp + inset, bottom = 4.dp + inset, end = 4.dp + inset)
                .background(Color.Black.copy(alpha = 0.55f), CircleShape)
                .padding(horizontal = 6.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(sourceIcon(item.source), contentDescription = null, tint = Color.White, modifier = Modifier.size(12.dp))
            Spacer(Modifier.size(3.dp))
            Text(
                label,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                color = Color.White,
                style = MaterialTheme.typography.labelSmall,
            )
        }
        // Video: play mark and length, top left (the selection circle is top right).
        if (item.isVideo) {
            Row(
                Modifier
                    .align(Alignment.TopStart)
                    .padding(start = 6.dp + inset, top = 6.dp + inset)
                    .background(Color.Black.copy(alpha = 0.55f), CircleShape)
                    .padding(start = 2.dp, end = 6.dp, top = 1.dp, bottom = 1.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Filled.PlayArrow, contentDescription = null, tint = Color.White, modifier = Modifier.size(14.dp))
                if (item.durationMs > 0) {
                    Text(formatDuration(item.durationMs), color = Color.White, style = MaterialTheme.typography.labelSmall, maxLines = 1)
                }
            }
        }
        // The circle is always there: tap it to select, no long-press needed.
        Box(
            Modifier.align(Alignment.TopEnd).size(44.dp).clip(CircleShape).clickable(onClick = onToggle),
            contentAlignment = Alignment.Center,
        ) {
            if (selected) {
                Icon(
                    Icons.Filled.CheckCircle, contentDescription = null,
                    tint = primary,
                    modifier = Modifier.size(26.dp).background(Color.White, CircleShape),
                )
            } else {
                Box(
                    Modifier.size(24.dp).clip(CircleShape)
                        .background(Color.Black.copy(alpha = 0.25f)).border(2.dp, Color.White, CircleShape),
                )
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
