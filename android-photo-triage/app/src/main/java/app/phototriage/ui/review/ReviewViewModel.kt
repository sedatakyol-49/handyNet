package app.phototriage.ui.review

import android.content.IntentSender
import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.paging.Pager
import androidx.paging.PagingConfig
import androidx.paging.PagingData
import androidx.paging.PagingSource
import androidx.paging.PagingState
import androidx.paging.cachedIn
import app.phototriage.PhotoTriageApp
import app.phototriage.access.AccessLevel
import app.phototriage.access.PhotoAccess
import app.phototriage.data.Decision
import app.phototriage.media.MediaItem
import app.phototriage.media.MediaSource
import app.phototriage.review.BackupOutcome
import app.phototriage.review.ReviewGroup
import app.phototriage.review.windowFor
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

sealed interface UiMessage {
    data class Trashed(val count: Int) : UiMessage
    data object TrashCancelled : UiMessage
    data object TrashUnavailable : UiMessage
    data class Kept(val count: Int) : UiMessage
    data class Backup(val outcome: BackupOutcome) : UiMessage
    data object LoadError : UiMessage
}

data class ReviewUiState(
    val access: AccessLevel = AccessLevel.NONE,
    val loading: Boolean = true,
    /** Ids of the current review group that are still undecided, in display order. */
    val remaining: List<Long> = emptyList(),
    val newCount: Int = 0,
    val selection: Set<Long> = emptySet(),
    val busy: Boolean = false,
    val periodStartSec: Long = 0L,
    val showFirstCheck: Boolean = false,
    val firstCheckKeepDone: Boolean = false,
    val firstCheckBackupDone: Boolean = false,
) {
    val selecting: Boolean get() = selection.isNotEmpty()
}

/** Pages the metadata of the group's ids from MediaStore, 60 at a time. */
class GroupPagingSource(private val ids: List<Long>, private val source: MediaSource) : PagingSource<Int, MediaItem>() {
    override suspend fun load(params: LoadParams<Int>): LoadResult<Int, MediaItem> {
        val page = params.key ?: 0
        val from = page * PAGE_SIZE
        if (from >= ids.size) return LoadResult.Page(emptyList(), if (page > 0) page - 1 else null, null)
        val to = minOf(from + PAGE_SIZE, ids.size)
        return try {
            LoadResult.Page(
                data = source.loadItems(ids.subList(from, to)),
                prevKey = if (page > 0) page - 1 else null,
                nextKey = if (to < ids.size) page + 1 else null,
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            LoadResult.Error(e)
        }
    }

    override fun getRefreshKey(state: PagingState<Int, MediaItem>): Int? =
        state.anchorPosition?.let { (it / PAGE_SIZE).coerceAtMost(maxOf(0, (ids.size - 1) / PAGE_SIZE)) }

    companion object { const val PAGE_SIZE = 60 }
}

@OptIn(ExperimentalCoroutinesApi::class, FlowPreview::class)
class ReviewViewModel(private val app: PhotoTriageApp) : ViewModel() {
    private val repo = app.repository
    private val settings = app.settings
    private val source = app.mediaSource

    private val _state = MutableStateFlow(ReviewUiState(access = PhotoAccess.level(app)))
    val state: StateFlow<ReviewUiState> = _state.asStateFlow()

    private val _messages = Channel<UiMessage>(Channel.BUFFERED)
    val messages: Flow<UiMessage> = _messages.receiveAsFlow()

    private val _trashRequests = Channel<IntentSender>(Channel.BUFFERED)
    val trashRequests: Flow<IntentSender> = _trashRequests.receiveAsFlow()

    private var group: ReviewGroup? = null
    private var pendingTrash: List<Long> = emptyList()
    private var currentPagingSource: GroupPagingSource? = null
    private var openJob: Job? = null
    private val mediaChanged = MutableSharedFlow<Unit>(extraBufferCapacity = 1)

    val pages: Flow<PagingData<MediaItem>> = Pager(
        PagingConfig(pageSize = GroupPagingSource.PAGE_SIZE, initialLoadSize = GroupPagingSource.PAGE_SIZE, enablePlaceholders = false),
    ) {
        GroupPagingSource(_state.value.remaining, source).also { currentPagingSource = it }
    }.flow.cachedIn(viewModelScope)

    private val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
        override fun onChange(selfChange: Boolean) { mediaChanged.tryEmit(Unit) }
    }

    private fun window() = windowFor(settings.current, _state.value.access)

    init {
        app.contentResolver.registerContentObserver(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, true, observer)
        viewModelScope.launch {
            settings.state.collect { s ->
                _state.update { it.copy(periodStartSec = s.baselineStartSec, showFirstCheck = !s.firstCheckHidden) }
            }
        }
        viewModelScope.launch {
            settings.state.map { it.onboardedAtMillis }.distinctUntilChanged().flatMapLatest { since ->
                combine(repo.countSince(Decision.KEEP, since), repo.countSince(Decision.BACKUP, since)) { k, b -> Pair(k > 0, b > 0) }
            }.collect { (k, b) -> _state.update { it.copy(firstCheckKeepDone = k, firstCheckBackupDone = b) } }
        }
        // The review window changed in settings: open a fresh group.
        viewModelScope.launch {
            settings.state.map { Triple(it.baselineStartSec, it.archiveStartSec, it.archiveEndSec) }
                .distinctUntilChanged().drop(1).collect { openGroup() }
        }
        viewModelScope.launch {
            mediaChanged.debounce(500).collect { refreshNewCount() }
        }
        openGroup()
    }

    /** Re-reads permissions (after the permission dialog or returning from settings). */
    fun refreshAccess() {
        val level = PhotoAccess.level(app)
        if (level != _state.value.access) {
            _state.update { it.copy(access = level) }
            openGroup()
        }
    }

    /** App came back to the foreground: if the group is finished, start the next one. */
    fun onAppForeground() {
        refreshAccess()
        if (_state.value.remaining.isEmpty() && !_state.value.busy) openGroup() else refreshNewCount()
    }

    fun openGroup() {
        openJob?.cancel()
        openJob = viewModelScope.launch {
            if (_state.value.access == AccessLevel.NONE) {
                group = null
                setRemaining(emptyList())
                _state.update { it.copy(loading = false, newCount = 0, selection = emptySet()) }
                return@launch
            }
            _state.update { it.copy(loading = true) }
            try {
                val g = repo.openGroup(window())
                group = g
                setRemaining(g.ids)
                _state.update { it.copy(loading = false, newCount = 0, selection = emptySet()) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(loading = false) }
                _messages.send(UiMessage.LoadError)
            }
        }
    }

    private fun refreshNewCount() {
        val g = group ?: return
        if (_state.value.access == AccessLevel.NONE) return
        viewModelScope.launch {
            val n = runCatching { repo.countNewSince(window(), g) }.getOrNull() ?: return@launch
            _state.update { it.copy(newCount = n) }
        }
    }

    private fun setRemaining(ids: List<Long>) {
        val idSet = ids.toHashSet()
        _state.update { s -> s.copy(remaining = ids, selection = s.selection.filterTo(HashSet()) { it in idSet }) }
        currentPagingSource?.invalidate()
    }

    private fun removeDecided(done: Collection<Long>) {
        if (done.isEmpty()) return
        val set = done.toHashSet()
        setRemaining(_state.value.remaining.filterNot { it in set })
    }

    // --- selection ---
    fun toggle(id: Long) = _state.update {
        it.copy(selection = if (id in it.selection) it.selection - id else it.selection + id)
    }
    fun selectAll() = _state.update { it.copy(selection = it.remaining.toSet()) }
    fun clearSelection() = _state.update { it.copy(selection = emptySet()) }

    // --- decisions ---
    private fun runBusy(block: suspend () -> Unit) {
        if (_state.value.busy) return
        _state.update { it.copy(busy = true) }
        viewModelScope.launch {
            try { block() } finally { _state.update { it.copy(busy = false) } }
        }
    }

    fun keep(ids: Collection<Long>) = runBusy {
        val list = ids.toList()
        repo.keep(list)
        removeDecided(list)
        _messages.send(UiMessage.Kept(list.size))
    }

    /** Keeps only the rest of the current group, not photos that arrived after it was opened. */
    fun keepRest() = keep(_state.value.remaining)

    fun backup(ids: Collection<Long>) = runBusy {
        val outcome = repo.prepareBackup(ids.toList())
        removeDecided(outcome.done)
        _messages.send(UiMessage.Backup(outcome))
    }

    fun requestTrash(ids: Collection<Long>) {
        if (_state.value.busy || ids.isEmpty()) return
        pendingTrash = ids.toList()
        try {
            _trashRequests.trySend(app.trashRequester.create(pendingTrash.map(source::uriFor)))
        } catch (e: Exception) {
            pendingTrash = emptyList()
            _messages.trySend(UiMessage.TrashUnavailable)
        }
    }

    /** Result of the system trash dialog. Cancel = nothing counts as reviewed. */
    fun onTrashResult(confirmed: Boolean) {
        val ids = pendingTrash
        pendingTrash = emptyList()
        if (ids.isEmpty()) return
        if (!confirmed) {
            _messages.trySend(UiMessage.TrashCancelled)
            return
        }
        runBusy {
            val trashed = repo.completeTrash(ids, confirmed = true)
            removeDecided(trashed)
            _messages.send(UiMessage.Trashed(trashed.size))
        }
    }

    fun hideFirstCheck() = settings.update { it.copy(firstCheckHidden = true) }

    override fun onCleared() {
        app.contentResolver.unregisterContentObserver(observer)
    }
}
