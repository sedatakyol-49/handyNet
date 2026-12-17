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
import app.phototriage.media.MediaEntry
import app.phototriage.media.MediaItem
import app.phototriage.media.SourceKind
import app.phototriage.media.MediaSource
import app.phototriage.review.BackupOutcome
import app.phototriage.review.LibraryStats
import app.phototriage.review.Period
import app.phototriage.review.ReviewGroup
import app.phototriage.review.windowFor
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import app.phototriage.media.MediaDiagnostics
import java.time.LocalDate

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
    /** Which date button is active. */
    val period: Period = Period.New,
    /** Local epoch day of "today", for labelling the date buttons. */
    val todayEpochDay: Long = LocalDate.now().toEpochDay(),
    /** All undecided photos of the current group, every source. */
    val entries: List<MediaEntry> = emptyList(),
    /** null = all sources. */
    val sourceFilter: SourceKind? = null,
    /** Only videos are shown (any source). */
    val videosOnly: Boolean = false,
    /** All photos are visible but videos are not allowed yet. */
    val videosMissing: Boolean = false,
    /** Ids shown right now (entries narrowed by [sourceFilter]), in display order. */
    val remaining: List<Long> = emptyList(),
    val newCount: Int = 0,
    val selection: Set<Long> = emptySet(),
    val busy: Boolean = false,
    /** Shown when a date has no photos: how many photos the app can see in total, and of which dates. */
    val library: LibraryStats? = null,
    /** Why loading failed, shown instead of "no photos". */
    val loadError: String? = null,
    /** Technical line shown when the app sees no photos at all. */
    val diagnostics: String? = null,
) {
    val selecting: Boolean get() = selection.isNotEmpty()
    /** Photo count per source, only sources that have photos, in a fixed order. */
    val sourceCounts: List<Pair<SourceKind, Int>>
        get() = SourceKind.entries.mapNotNull { k -> entries.count { it.source == k }.takeIf { it > 0 }?.let { k to it } }
    val videoCount: Int get() = entries.count { it.isVideo }
    val photoCount: Int get() = entries.size - videoCount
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

@OptIn(FlowPreview::class)
class ReviewViewModel(private val app: PhotoTriageApp) : ViewModel() {
    private val repo = app.repository
    private val settings = app.settings
    private val source = app.mediaSource

    private val _state = MutableStateFlow(ReviewUiState(access = PhotoAccess.level(app), videosMissing = PhotoAccess.videosMissing(app)))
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

    private fun window() = windowFor(_state.value.period, settings.current, _state.value.access)

    init {
        app.contentResolver.registerContentObserver(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, true, observer)
        viewModelScope.launch {
            mediaChanged.debounce(500).collect { refreshNewCount() }
        }
        openGroup()
    }

    /** A date button was tapped: list that day's photos. */
    fun setPeriod(period: Period) {
        if (period == _state.value.period && !_state.value.loading) return
        _state.update { it.copy(period = period, sourceFilter = null, videosOnly = false) }
        openGroup()
    }

    /** A source button was tapped (null = all). */
    fun setSourceFilter(source: SourceKind?) {
        _state.update { it.copy(videosOnly = false) }
        setEntries(_state.value.entries, source)
    }

    /** The "Videos" button was tapped. */
    fun setVideosOnly() {
        _state.update { it.copy(videosOnly = true) }
        setEntries(_state.value.entries, null)
    }

    /** Re-reads permissions (after the permission dialog or returning from settings). */
    fun refreshAccess() {
        val level = PhotoAccess.level(app)
        val videosMissing = PhotoAccess.videosMissing(app)
        if (level != _state.value.access || videosMissing != _state.value.videosMissing) {
            _state.update { it.copy(access = level, videosMissing = videosMissing) }
            openGroup()
        }
    }

    /** App came back to the foreground: if the group is finished, start the next one. */
    fun onAppForeground() {
        _state.update { it.copy(todayEpochDay = LocalDate.now().toEpochDay()) }
        refreshAccess()
        if (_state.value.remaining.isEmpty() && !_state.value.busy) openGroup() else refreshNewCount()
    }

    fun openGroup() {
        openJob?.cancel()
        openJob = viewModelScope.launch {
            if (_state.value.access == AccessLevel.NONE) {
                group = null
                setEntries(emptyList())
                _state.update { it.copy(loading = false, newCount = 0, selection = emptySet()) }
                return@launch
            }
            _state.update { it.copy(loading = true, loadError = null) }
            try {
                val g = repo.openGroup(window())
                group = g
                setEntries(g.entries)
                val library = if (g.entries.isEmpty()) runCatching { repo.libraryStats() }.getOrNull() else null
                val diagnostics = if (library?.count == 0) {
                    withContext(Dispatchers.IO) { runCatching { MediaDiagnostics.collect(app) }.getOrElse { it.toString() } }
                } else {
                    null
                }
                _state.update { it.copy(loading = false, newCount = 0, selection = emptySet(), library = library, diagnostics = diagnostics) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                group = null
                setEntries(emptyList())
                _state.update { it.copy(loading = false, loadError = e.message ?: e.javaClass.simpleName, diagnostics = null) }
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

    private fun setEntries(entries: List<MediaEntry>, wanted: SourceKind? = _state.value.sourceFilter) {
        // A source (or "videos") that ran empty falls back to "all".
        val filter = wanted?.takeIf { k -> entries.any { it.source == k } }
        val videosOnly = _state.value.videosOnly && filter == null && entries.any { it.isVideo }
        val shown = when {
            videosOnly -> entries.filter { it.isVideo }
            filter != null -> entries.filter { it.source == filter }
            else -> entries
        }
        val ids = shown.map { it.id }
        val idSet = ids.toHashSet()
        _state.update { s ->
            s.copy(
                entries = entries, sourceFilter = filter, videosOnly = videosOnly, remaining = ids,
                selection = s.selection.filterTo(HashSet()) { it in idSet },
            )
        }
        currentPagingSource?.invalidate()
    }

    private fun removeDecided(done: Collection<Long>) {
        if (done.isEmpty()) return
        val set = done.toHashSet()
        setEntries(_state.value.entries.filterNot { it.id in set })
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

    /** Keeps the rest of what is shown (current group and source), not photos that arrived later. */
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

    override fun onCleared() {
        app.contentResolver.unregisterContentObserver(observer)
    }
}
