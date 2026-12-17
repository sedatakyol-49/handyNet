package app.phototriage.ui

import app.phototriage.ui.reminder.ReminderSheet
import app.phototriage.ui.reminder.formatTime
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.launch
import android.app.Activity
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import androidx.paging.compose.collectAsLazyPagingItems
import app.phototriage.PhotoTriageApp
import app.phototriage.R
import app.phototriage.access.PhotoAccess
import app.phototriage.media.SourceKind
import app.phototriage.review.Period
import app.phototriage.ui.guide.GuideScreen
import app.phototriage.ui.onboarding.OnboardingScreen
import app.phototriage.ui.review.ReviewActions
import app.phototriage.ui.review.ReviewContent
import app.phototriage.ui.review.ReviewViewModel
import app.phototriage.ui.review.UiMessage
import app.phototriage.ui.settings.SettingsScreen
import app.phototriage.ui.viewer.ViewerScreen

@Composable
fun AppRoot(app: PhotoTriageApp) {
    val settings by app.settings.state.collectAsStateWithLifecycle()
    val nav = rememberNavController()
    val start = remember { if (app.settings.current.onboarded) "review" else "onboarding" }
    val snackbar = remember { SnackbarHostState() }
    val activity = LocalContext.current as ComponentActivity

    // Created only after onboarding, so nothing is read before the user agreed.
    val vm: ReviewViewModel? = if (settings.onboarded) viewModel(activity, initializer = { ReviewViewModel(app) }) else null
    val requestAccess: () -> Unit = if (vm != null) reviewEffects(vm, snackbar) else ({})

    // A single NavHost call site: its back stack survives the end of onboarding.
    NavHostContent(app, nav, start, vm, snackbar, requestAccess)
}

/** Trash dialog, permission requests, messages and lifecycle hooks of the review. Returns "request access". */
@Composable
private fun reviewEffects(vm: ReviewViewModel, snackbar: SnackbarHostState): () -> Unit {
    val activity = LocalContext.current as ComponentActivity
    val trashLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { result ->
        vm.onTrashResult(result.resultCode == Activity.RESULT_OK)
    }
    val accessLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        vm.refreshAccess()
        vm.openGroup()
    }
    LaunchedEffect(vm) {
        vm.trashRequests.collect { trashLauncher.launch(IntentSenderRequest.Builder(it).build()) }
    }
    val res = activity.resources
    LaunchedEffect(vm) {
        vm.messages.collect { msg ->
            when (msg) {
                is UiMessage.Trashed -> snackbar.showSnackbar(res.getQuantityString(R.plurals.msg_trashed, msg.count, msg.count))
                UiMessage.TrashCancelled -> snackbar.showSnackbar(res.getString(R.string.msg_trash_cancelled))
                UiMessage.TrashUnavailable -> snackbar.showSnackbar(res.getString(R.string.error_trash_unavailable))
                UiMessage.LoadError -> snackbar.showSnackbar(res.getString(R.string.error_load))
                is UiMessage.Kept -> snackbar.showSnackbar(res.getQuantityString(R.plurals.msg_kept, msg.count, msg.count))
                is UiMessage.Backup -> {
                    val o = msg.outcome
                    val parts = buildList {
                        if (o.added.isNotEmpty()) add(
                            res.getQuantityString(R.plurals.msg_backup_added, o.added.size, o.added.size, res.getString(R.string.backup_album_name))
                        )
                        if (o.alreadyInAlbum.isNotEmpty()) add(
                            res.getQuantityString(R.plurals.msg_backup_already, o.alreadyInAlbum.size, o.alreadyInAlbum.size)
                        )
                        if (o.failed.isNotEmpty()) {
                            add(res.getQuantityString(R.plurals.msg_backup_failed, o.failed.size, o.failed.size))
                            if (o.storageFull) add(res.getString(R.string.error_storage_full))
                        }
                    }
                    val result = snackbar.showSnackbar(
                        message = parts.joinToString("\n"),
                        actionLabel = if (o.failed.isNotEmpty()) res.getString(R.string.action_retry) else null,
                        duration = if (o.failed.isNotEmpty()) SnackbarDuration.Long else SnackbarDuration.Short,
                    )
                    if (result == SnackbarResult.ActionPerformed) vm.backup(o.failed)
                }
            }
        }
    }
    LifecycleEventEffect(Lifecycle.Event.ON_START) { vm.onAppForeground() }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { vm.refreshAccess() }
    return remember(accessLauncher) { { accessLauncher.launch(PhotoAccess.permissionsToRequest()) } }
}

@Composable
private fun NavHostContent(
    app: PhotoTriageApp,
    nav: androidx.navigation.NavHostController,
    start: String,
    vm: ReviewViewModel?,
    snackbar: SnackbarHostState,
    requestAccess: () -> Unit,
) {
    val context = LocalContext.current
    NavHost(nav, startDestination = start) {
        composable("onboarding") {
            OnboardingScreen(app) {
                nav.navigate("review") { popUpTo("onboarding") { inclusive = true } }
            }
        }
        composable("review") {
            val model = vm ?: return@composable
            var showReminder by rememberSaveable { mutableStateOf(false) }
            val state by model.state.collectAsStateWithLifecycle()
            val items = model.pages.collectAsLazyPagingItems()
            val actions = remember(model) {
                object : ReviewActions() {
                    override fun open(id: Long) = nav.navigate("viewer/$id")
                    override fun toggle(id: Long) = model.toggle(id)
                    override fun selectAll() = model.selectAll()
                    override fun clearSelection() = model.clearSelection()
                    override fun trash(ids: Set<Long>) = model.requestTrash(ids)
                    override fun keep(ids: Set<Long>) = model.keep(ids)
                    override fun backup(ids: Set<Long>) = model.backup(ids)
                    override fun keepRest() = model.keepRest()
                    override fun showNew() = model.openGroup()
                    override fun requestAccess() = requestAccess()
                    override fun openAppSettings() = openAppSettings(context)
                    override fun openSettings() = nav.navigate("settings")
                    override fun openGuide() = nav.navigate("guide")
                    override fun setPeriod(period: Period) = model.setPeriod(period)
                    override fun setSource(source: SourceKind?) = model.setSourceFilter(source)
                    override fun setVideosOnly() = model.setVideosOnly()
                    override fun openReminder() { showReminder = true }
                }
            }
            val settings by app.settings.state.collectAsStateWithLifecycle()
            val reminderTime = if (settings.reminderEnabled) formatTime(settings.reminderHour, settings.reminderMinute) else null
            ReviewContent(state, items, actions, snackbar, reminderTime = reminderTime)
            if (showReminder) {
                val scope = rememberCoroutineScope()
                ReminderSheet(app, onDismiss = { showReminder = false }, onMessage = { msg -> scope.launch { snackbar.showSnackbar(msg) } })
            }
        }
        composable("viewer/{id}", arguments = listOf(navArgument("id") { type = NavType.LongType })) { entry ->
            val model = vm ?: return@composable
            val state by model.state.collectAsStateWithLifecycle()
            ViewerScreen(
                state = state,
                startId = entry.arguments?.getLong("id") ?: 0L,
                uriFor = app.mediaSource::uriFor,
                loadMeta = { id -> app.mediaSource.loadItems(listOf(id)).firstOrNull() },
                snackbarHostState = snackbar,
                onBack = { nav.popBackStack() },
                onTrash = { model.requestTrash(setOf(it)) },
                onKeep = { model.keep(setOf(it)) },
                onBackup = { model.backup(setOf(it)) },
            )
        }
        composable("settings") {
            SettingsScreen(app, onBack = { nav.popBackStack() }, onOpenGuide = { nav.navigate("guide") })
        }
        composable("guide") { GuideScreen(onBack = { nav.popBackStack() }) }
    }
}
