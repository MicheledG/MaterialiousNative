package it.micheledg.materialious.watch

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.paging.Pager
import androidx.paging.PagingData
import androidx.paging.cachedIn
import it.micheledg.materialious.data.Comment
import it.micheledg.materialious.data.CommentSort
import it.micheledg.materialious.data.DataServices
import it.micheledg.materialious.data.DefaultPaging
import it.micheledg.materialious.data.KeyedPagingSource
import it.micheledg.materialious.data.VideoDetails
import it.micheledg.materialious.data.VideoItem
import it.micheledg.materialious.data.VideoRef
import it.micheledg.materialious.data.Thumbs
import it.micheledg.materialious.data.chunkedSource
import it.micheledg.materialious.data.donePagingData
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

sealed interface WatchState {
    data object Loading : WatchState
    data class Loaded(
        val details: VideoDetails,
        /** Null while unknown or when no profile store can hold subscriptions (the button is hidden). */
        val subscribed: Boolean?,
        val busy: Boolean = false,
    ) : WatchState
    data class Failed(val error: Throwable) : WatchState
}

/** The first comments page's total, shown in the title of the comments section. */
data class CommentsInfo(val count: Long? = null)

/** What sits under the player: details, the channel and subscription, comments, and related videos. */
@OptIn(ExperimentalCoroutinesApi::class)
class WatchViewModel(
    private val services: DataServices,
    private val videoId: String,
    /** The pauses before the second and third try of the details; a refused answer (not found, sign-in) is not asked again. */
    private val retryWaitsMs: List<Long> = listOf(1_500, 4_000),
    private val sleep: suspend (Long) -> Unit = { kotlinx.coroutines.delay(it) },
) : ViewModel() {
    private val _state = MutableStateFlow<WatchState>(WatchState.Loading)
    val state: StateFlow<WatchState> = _state.asStateFlow()

    private val _commentSort = MutableStateFlow(CommentSort.Top)
    val commentSort: StateFlow<CommentSort> = _commentSort.asStateFlow()

    private val _commentsInfo = MutableStateFlow(CommentsInfo())
    val commentsInfo: StateFlow<CommentsInfo> = _commentsInfo.asStateFlow()

    /** Called with the video's reference when its details arrive (the history needs it), and by [announce]. */
    var onLoaded: ((VideoRef) -> Unit)? = null

    /** Called with the related videos (this one left out, no repeats) once the details arrive: the end screen shows the first of them. */
    var onRelated: ((List<VideoItem>) -> Unit)? = null

    init {
        load()
        // The channel followed or left from another screen; a tap here that is still on its way knows better.
        viewModelScope.launch {
            services.subscriptions.changes.drop(1).collectLatest { learnSubscription() }
        }
    }

    /** Tells a page that opens on details already read what they are: the video was open before and closed since. */
    fun announce() {
        val details = (_state.value as? WatchState.Loaded)?.details ?: return
        onLoaded?.invoke(refOf(details))
        onRelated?.invoke(relatedOf(details))
        if ((_state.value as? WatchState.Loaded)?.subscribed == null) viewModelScope.launch { learnSubscription() }
    }

    /** Whether the channel is followed, asked again after the same pauses as the details; not known leaves the page as it is. */
    private suspend fun learnSubscription() {
        val page = _state.value as? WatchState.Loaded ?: return
        val channelId = page.details.authorId
        if (!services.subscriptions.available || page.busy || channelId.isBlank()) return
        var attempt = 0
        while (true) {
            val subscribed = try {
                services.subscriptions.isSubscribed(channelId)
            } catch (e: kotlin.coroutines.cancellation.CancellationException) {
                throw e
            } catch (e: Exception) {
                if (attempt >= retryWaitsMs.size) return
                sleep(retryWaitsMs[attempt++])
                continue
            }
            _state.update { if (it is WatchState.Loaded && !it.busy) it.copy(subscribed = subscribed) else it }
            return
        }
    }

    fun load() {
        _state.value = WatchState.Loading
        viewModelScope.launch {
            try {
                val details = detailsWithRetry()
                _state.value = WatchState.Loaded(details, subscribed = null)
                onLoaded?.invoke(refOf(details))
                onRelated?.invoke(relatedOf(details))
                // The page is up; its suggestions follow when the details came without any.
                if (details.recommendedVideos.isEmpty()) launch {
                    val found = services.relatedTo(details)
                    if (found.isEmpty()) return@launch
                    _state.update { if (it is WatchState.Loaded) it.copy(details = it.details.copy(recommendedVideos = found)) else it }
                    onRelated?.invoke(relatedOf(details.copy(recommendedVideos = found)))
                }
                learnSubscription()
            } catch (e: kotlin.coroutines.cancellation.CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.value = WatchState.Failed(e)
            }
        }
    }

    /**
     * The details, asked again after a short pause when the connection or the server failed on the way (a slow answer,
     * a 5xx while the instance asks YouTube): the viewer sees the spinner, not an error, unless every try fails.
     */
    private suspend fun detailsWithRetry(): VideoDetails {
        var attempt = 0
        while (true) {
            try {
                return services.invidious.video(videoId)
            } catch (e: kotlin.coroutines.cancellation.CancellationException) {
                throw e
            } catch (e: Exception) {
                val transient = if (e is it.micheledg.materialious.network.BackendException) e.code in 500..599 else e is java.io.IOException
                if (!transient || attempt >= retryWaitsMs.size) throw e
                sleep(retryWaitsMs[attempt++])
            }
        }
    }

    private fun refOf(d: VideoDetails) = VideoRef(d.videoId, d.title, d.author, d.authorId, Thumbs.best(d.videoThumbnails, services.instance).orEmpty(), d.lengthSeconds, d.viewCount)

    private fun relatedOf(d: VideoDetails): List<VideoItem> {
        val seen = HashSet<String>()
        return d.recommendedVideos.filter { it.videoId != videoId && seen.add(it.videoId) }
    }

    /** Related videos: the whole list is known, the screen takes it a chunk at a time. */
    val related: Flow<PagingData<VideoItem>> = _state
        .flatMapLatest { s ->
            if (s !is WatchState.Loaded) flowOf(donePagingData())
            else {
                val seen = HashSet<String>()
                val items = s.details.recommendedVideos.filter { it.videoId != videoId && seen.add(it.videoId) }
                Pager(DefaultPaging) { chunkedSource(items) }.flow
            }
        }
        .cachedIn(viewModelScope)

    val comments: Flow<PagingData<Comment>> = combine(_commentSort, _state.map { it is WatchState.Loaded }.distinctUntilChanged()) { sort, ready -> sort to ready }
        .flatMapLatest { (sort, ready) ->
            if (!ready) flowOf(donePagingData()) else Pager(DefaultPaging) {
                KeyedPagingSource<String, Comment>("") { token ->
                    val page = services.commentsOf(videoId, sort, token)
                    // Only the first page carries the count.
                    if (token.isEmpty()) _commentsInfo.value = CommentsInfo(page.commentCount)
                    page.comments to page.continuation
                }
            }.flow
        }
        .cachedIn(viewModelScope)

    /** The replies under [parent], paged by the continuation the comment came with. */
    fun repliesOf(parent: Comment): Flow<PagingData<Comment>> {
        val first = parent.replies?.continuation.orEmpty()
        if (first.isEmpty()) return flowOf(donePagingData())
        return Pager(DefaultPaging) {
            KeyedPagingSource<String, Comment>(first) { token ->
                val page = services.invidious.comments(videoId, _commentSort.value, token)
                page.comments to page.continuation
            }
        }.flow.cachedIn(viewModelScope)
    }

    fun setCommentSort(sort: CommentSort) { _commentSort.value = sort }

    private val _failures = kotlinx.coroutines.flow.MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    /** A change the server did not take; the screen says so. */
    val failures: Flow<Unit> = _failures

    /** Subscribes or unsubscribes at once on screen and puts the button back if the server refuses. */
    fun toggleSubscribe() {
        val current = _state.value as? WatchState.Loaded ?: return
        val was = current.subscribed ?: return
        if (current.busy) return
        val channelId = current.details.authorId
        _state.value = current.copy(subscribed = !was, busy = true)
        viewModelScope.launch {
            try {
                if (was) services.subscriptions.unsubscribe(channelId) else services.subscriptions.subscribe(channelId, current.details.author)
                _state.update { if (it is WatchState.Loaded) it.copy(busy = false) else it }
            } catch (e: kotlin.coroutines.cancellation.CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { if (it is WatchState.Loaded) it.copy(subscribed = was, busy = false) else it }
                _failures.tryEmit(Unit)
            }
        }
    }

    companion object {
        fun factory(services: DataServices, videoId: String): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T = WatchViewModel(services, videoId) as T
        }
    }
}

