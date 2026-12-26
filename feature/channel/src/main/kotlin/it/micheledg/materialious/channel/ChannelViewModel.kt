package it.micheledg.materialious.channel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.paging.Pager
import androidx.paging.PagingData
import androidx.paging.cachedIn
import it.micheledg.materialious.data.ChannelDetails
import it.micheledg.materialious.data.ChannelSort
import it.micheledg.materialious.data.ChannelTab
import it.micheledg.materialious.data.DataServices
import it.micheledg.materialious.data.DefaultPaging
import it.micheledg.materialious.data.donePagingData
import it.micheledg.materialious.data.Paged
import it.micheledg.materialious.data.PlaylistItem
import it.micheledg.materialious.data.VideoItem
import it.micheledg.materialious.data.continuationSource
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

sealed interface ChannelHeader {
    data object Loading : ChannelHeader
    data class Loaded(
        val details: ChannelDetails,
        /** Null while unknown or when no profile store can hold subscriptions (the button is hidden). */
        val subscribed: Boolean?,
        val busy: Boolean = false,
    ) : ChannelHeader
    data class Failed(val error: Throwable) : ChannelHeader
}

/** The tabs a channel offers: Invidious lists what the channel has; an unknown list shows them all. */
fun tabsOf(details: ChannelDetails): List<ChannelTab> {
    val known = details.tabs
    fun has(vararg names: String) = known.isEmpty() || names.any { it in known }
    return buildList {
        add(ChannelTab.Videos)
        if (has("shorts")) add(ChannelTab.Shorts)
        if (has("streams", "live")) add(ChannelTab.Live)
        if (has("playlists")) add(ChannelTab.Playlists)
        add(ChannelTab.About)
    }
}

/** The channel page: header and subscription, and the paged videos, shorts, streams and playlists. */
@OptIn(ExperimentalCoroutinesApi::class)
class ChannelViewModel(private val services: DataServices, private val channelId: String) : ViewModel() {
    private val _header = MutableStateFlow<ChannelHeader>(ChannelHeader.Loading)
    val header: StateFlow<ChannelHeader> = _header.asStateFlow()

    private val _tab = MutableStateFlow(ChannelTab.Videos)
    val tab: StateFlow<ChannelTab> = _tab.asStateFlow()

    private val _sort = MutableStateFlow(ChannelSort.Newest)
    val sort: StateFlow<ChannelSort> = _sort.asStateFlow()

    /** True while the page shows what was saved on the last visit because the network did not answer. */
    private val _offline = MutableStateFlow(false)
    val offline: StateFlow<Boolean> = _offline.asStateFlow()

    // What the network gave this time, kept together for the next visit: the header and the first page of uploads.
    private var liveDetails: ChannelDetails? = null
    private var livePage: List<VideoItem>? = null

    private suspend fun keep() {
        val d = liveDetails ?: return
        val v = livePage ?: return
        services.channelSnapshots?.save(channelId, d, v)
    }

    init {
        load()
        // Followed or left from another screen, as from a video opened over this page.
        viewModelScope.launch { services.subscriptions.changes.drop(1).collectLatest { learnSubscription() } }
    }

    /** Whether the channel is followed; a tap here that is still on its way knows better, and no answer leaves the button as it is. */
    private suspend fun learnSubscription() {
        val page = _header.value as? ChannelHeader.Loaded ?: return
        if (!services.subscriptions.available || page.busy) return
        val subscribed = try {
            services.subscriptions.isSubscribed(channelId)
        } catch (e: kotlin.coroutines.cancellation.CancellationException) {
            throw e
        } catch (_: Exception) {
            return
        }
        _header.update { if (it is ChannelHeader.Loaded && !it.busy) it.copy(subscribed = subscribed) else it }
    }

    fun load() {
        _header.value = ChannelHeader.Loading
        viewModelScope.launch {
            try {
                val details = services.invidious.channel(channelId)
                _offline.value = false
                liveDetails = details
                keep()
                _header.value = ChannelHeader.Loaded(details, subscribed = null)
                learnSubscription()
            } catch (e: kotlin.coroutines.cancellation.CancellationException) {
                throw e
            } catch (e: Exception) {
                val saved = runCatching { services.channelSnapshots?.read(channelId) }.getOrNull()
                if (saved == null) _header.value = ChannelHeader.Failed(e)
                else {
                    _offline.value = true
                    _header.value = ChannelHeader.Loaded(saved.details, subscribed = null)
                }
            }
        }
    }

    val videos: Flow<PagingData<VideoItem>> = combine(_tab, _sort) { t, s -> t to s }
        .flatMapLatest { (tab, sort) ->
            if (tab != ChannelTab.Videos && tab != ChannelTab.Shorts && tab != ChannelTab.Live) flowOf(donePagingData()) else {
                Pager(DefaultPaging) {
                    val seen = HashSet<String>()
                    continuationSource { token ->
                        val first = token == null && tab == ChannelTab.Videos && sort == ChannelSort.Newest
                        var page = try {
                            services.invidious.channelVideos(channelId, tab, sort, token)
                        } catch (e: kotlin.coroutines.cancellation.CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            // No network on the first page of the newest uploads: the last page seen, with no more after it. With
                            // the header read, the network is there and only this list failed: it says so and can be tried again.
                            if (!first || _header.first { it !is ChannelHeader.Loading } is ChannelHeader.Loaded && !_offline.value) throw e
                            val saved = runCatching { services.channelSnapshots?.read(channelId) }.getOrNull() ?: throw e
                            _offline.value = true
                            return@continuationSource Paged(saved.videos.filter { seen.add(it.videoId) }.filter { !(services.settings.hideShorts && it.hiddenByHideShorts) }, null)
                        }
                        // Invidious sends a page of unreadable items now and then; follow the token a few times past them.
                        var guard = 0
                        while (page.items.isEmpty() && page.next != null && guard++ < 3) page = services.invidious.channelVideos(channelId, tab, sort, page.next)
                        val shown = page.items.filter { seen.add(it.videoId) }.filter { !(services.settings.hideShorts && tab == ChannelTab.Videos && it.hiddenByHideShorts) }
                        if (first) { livePage = shown; keep() }
                        Paged(shown, page.next)
                    }
                }.flow
            }
        }
        .cachedIn(viewModelScope)

    val playlists: Flow<PagingData<PlaylistItem>> = _tab
        .flatMapLatest { tab ->
            if (tab != ChannelTab.Playlists) flowOf(donePagingData()) else Pager(DefaultPaging) {
                continuationSource { token -> services.invidious.channelPlaylists(channelId, token) }
            }.flow
        }
        .cachedIn(viewModelScope)

    fun selectTab(tab: ChannelTab) { _tab.value = tab }
    fun setSort(sort: ChannelSort) { _sort.value = sort }

    private val _failures = kotlinx.coroutines.flow.MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    /** A change the server did not take; the host says so. */
    val failures: Flow<Unit> = _failures

    /** Subscribes or unsubscribes at once on screen and puts the button back if the server refuses. */
    fun toggleSubscribe() {
        val current = _header.value as? ChannelHeader.Loaded ?: return
        val was = current.subscribed ?: return
        if (current.busy) return
        _header.value = current.copy(subscribed = !was, busy = true)
        viewModelScope.launch {
            try {
                if (was) services.subscriptions.unsubscribe(channelId) else services.subscriptions.subscribe(channelId, current.details.author)
                _header.update { if (it is ChannelHeader.Loaded) it.copy(busy = false) else it }
            } catch (e: kotlin.coroutines.cancellation.CancellationException) {
                throw e
            } catch (e: Exception) {
                _header.update { if (it is ChannelHeader.Loaded) it.copy(subscribed = was, busy = false) else it }
                _failures.tryEmit(Unit)
            }
        }
    }

    companion object {
        fun factory(services: DataServices, channelId: String): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T = ChannelViewModel(services, channelId) as T
        }
    }
}
