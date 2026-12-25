package it.micheledg.materialious.app.data

import it.micheledg.materialious.network.BackendException
import it.micheledg.materialious.network.FeedVideo
import it.micheledg.materialious.network.SyncedSettings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withContext

enum class FeedError { NotLinked, Unauthorized, Network, Server }

data class FeedState(
    val videos: List<FeedVideo> = emptyList(),
    val loading: Boolean = false,
    val refreshing: Boolean = false,
    val endReached: Boolean = false,
    val error: FeedError? = null,
)

/** Videos in one page of the subscriptions feed, as the web asks. */
const val FEED_PAGE_SIZE = 100

/** The pages of the feed Home ranks: the first one alone spans little more than a day. */
const val FEED_PAGES_AHEAD = 3

/** A narrow chip stops asking for older pages at this many loaded videos. */
const val FEED_NARROW_MAX = 500

/**
 * The subscriptions feed of one profile: numbered pages from the linked Invidious account,
 * appended as the list nears its end, replaced on a pull to refresh.
 */
class FeedController(
    private val scope: CoroutineScope,
    private val settings: suspend () -> SyncedSettings,
    private val source: (SyncedSettings) -> FeedSource?,
    private val io: kotlinx.coroutines.CoroutineDispatcher = Dispatchers.IO,
    /** A first page is followed by the pages up to this one, which Home ranks with it; 1 loads the first alone. */
    private val pagesAhead: Int = 1,
) {
    private val _state = MutableStateFlow(FeedState())
    val state: StateFlow<FeedState> = _state.asStateFlow()
    private val lock = Mutex()
    private var nextPage = 1
    private var refreshAsked = false

    /** Shows [videos] (the last session's list) until the first page arrives; ignored once the list holds anything. */
    fun restore(videos: List<FeedVideo>) {
        _state.update { if (it.videos.isEmpty() && !it.endReached) it.copy(videos = videos) else it }
    }

    fun loadMore() {
        val s = _state.value
        if (s.loading || s.refreshing || s.endReached) return
        launchLoad(reset = false)
    }

    fun refresh() {
        if (_state.value.refreshing) return
        launchLoad(reset = true)
    }

    /** Asks again for what failed: a refresh from the first page, else the next page, which [endReached] does not have. */
    fun retry() {
        if (refreshAsked) refresh() else loadMore()
    }

    /**
     * Pages 2 to [pagesAhead], appended as they arrive. A failure is silent (the list is on screen and the scroll asks
     * again); a pull to refresh cuts it short.
     */
    private suspend fun loadAhead(src: FeedSource, cfg: SyncedSettings) {
        try {
            for (page in 2..pagesAhead) {
                if (_state.value.refreshing || _state.value.endReached) break
                val videos = withContext(io) { src.page(page) }
                val shown = if (cfg.hideShorts) videos.filterNot { it.isShort } else videos
                nextPage = page + 1
                _state.update { old ->
                    val seen = old.videos.mapTo(HashSet()) { it.videoId }
                    old.copy(videos = old.videos + shown.filter { seen.add(it.videoId) }, endReached = videos.isEmpty())
                }
            }
        } catch (e: kotlin.coroutines.cancellation.CancellationException) {
            throw e
        } catch (e: Exception) {
            HomeLog.d("feed ahead failed: ${e.javaClass.simpleName}")
        } finally {
            _state.update { it.copy(loading = false) }
        }
    }

    private fun launchLoad(reset: Boolean) {
        refreshAsked = reset
        _state.update { if (reset) it.copy(refreshing = true, error = null) else it.copy(loading = true, error = null) }
        scope.launch {
            lock.lock()
            try {
                val page = if (reset) 1 else nextPage
                val cfg = settings()
                val src = source(cfg)
                if (src == null) {
                    _state.update { it.copy(loading = false, refreshing = false, error = FeedError.NotLinked) }
                    return@launch
                }
                val videos = withContext(io) { src.page(page) }
                val shown = if (cfg.hideShorts) videos.filterNot { it.isShort } else videos
                nextPage = page + 1
                val ahead = page == 1 && pagesAhead > 1 && videos.isNotEmpty()
                _state.update { old ->
                    val base = if (reset) emptyList() else old.videos
                    val seen = base.mapTo(HashSet()) { it.videoId }
                    old.copy(
                        videos = base + shown.filter { seen.add(it.videoId) },
                        // Still loading while the next pages come, so the scroll does not ask for them too.
                        loading = ahead,
                        refreshing = false,
                        endReached = videos.isEmpty(),
                        error = null,
                    )
                }
                if (ahead) loadAhead(src, cfg)
            } catch (e: BackendException) {
                val error = when {
                    e.code == 401 || e.code == 403 -> FeedError.Unauthorized
                    e.code >= 500 -> FeedError.Server
                    else -> FeedError.Network
                }
                _state.update { it.copy(loading = false, refreshing = false, error = error) }
            } catch (e: java.io.IOException) {
                _state.update { it.copy(loading = false, refreshing = false, error = FeedError.Network) }
            } catch (e: kotlin.coroutines.cancellation.CancellationException) {
                throw e
            } catch (e: Exception) {
                // An unreadable answer is a server problem on screen, never a crash of the app.
                _state.update { it.copy(loading = false, refreshing = false, error = FeedError.Server) }
            } finally {
                lock.unlock()
            }
        }
    }
}
