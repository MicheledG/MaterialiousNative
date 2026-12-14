package it.micheledg.materialious.playlists

import it.micheledg.materialious.data.WATCH_LATER_TITLE
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.paging.Pager
import androidx.paging.PagingData
import androidx.paging.cachedIn
import it.micheledg.materialious.data.DataServices
import it.micheledg.materialious.data.DefaultPaging
import it.micheledg.materialious.data.KeyedPagingSource
import it.micheledg.materialious.data.PlaylistDetails
import it.micheledg.materialious.data.PlaylistPrivacy
import it.micheledg.materialious.data.PlaylistProvider
import it.micheledg.materialious.data.PlaylistSummary
import it.micheledg.materialious.data.PlaylistVideo
import it.micheledg.materialious.data.VideoRef
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

sealed interface Load<out T> {
    data object Loading : Load<Nothing>
    data class Loaded<T>(val value: T) : Load<T>
    data class Failed(val error: Throwable) : Load<Nothing>
}

private inline fun <T> ViewModel.launchCatching(crossinline onError: (Exception) -> Unit = {}, crossinline block: suspend () -> T) {
    viewModelScope.launch {
        try { block() } catch (e: kotlin.coroutines.cancellation.CancellationException) { throw e } catch (e: Exception) { onError(e) }
    }
}

/** The user's playlists, from the Materialious account and the linked Invidious account. */
class PlaylistsViewModel(private val services: DataServices) : ViewModel() {
    private val repo = services.playlists

    private val _state = MutableStateFlow<Load<List<PlaylistSummary>>>(Load.Loading)
    val state: StateFlow<Load<List<PlaylistSummary>>> = _state.asStateFlow()

    /** The places a new playlist can go; one entry means no choice to show. */
    val providers: List<PlaylistProvider> get() = repo.providers

    init {
        load()
        // A playlist changed elsewhere (its own page, the save sheet): read the list again.
        viewModelScope.launch {
            var seen = repo.changes.value
            repo.changes.collect { v -> if (v != seen) { seen = v; load() } }
        }
    }

    fun load(force: Boolean = false) {
        if (_state.value !is Load.Loaded) _state.value = Load.Loading
        launchCatching({ _state.value = Load.Failed(it) }) { _state.value = Load.Loaded(repo.summaries(force)) }
    }

    fun create(title: String, provider: PlaylistProvider, privacy: PlaylistPrivacy = PlaylistPrivacy.Private, onCreated: (String) -> Unit = {}) {
        val name = title.trim()
        if (name.isEmpty()) return
        launchCatching({ _state.update { s -> s } }) {
            val id = repo.create(name, provider, privacy)
            _state.value = Load.Loaded(repo.summaries(force = true))
            onCreated(id)
        }
    }

    fun delete(playlistId: String) {
        launchCatching { repo.delete(playlistId); _state.value = Load.Loaded(repo.summaries(force = true)) }
    }

    companion object {
        fun factory(services: DataServices): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T = PlaylistsViewModel(services) as T
        }
    }
}

/** One playlist: its head and a paged list of videos; the owner can rename, delete and remove entries. */
@OptIn(ExperimentalCoroutinesApi::class)
class PlaylistViewModel(private val services: DataServices, private val playlistId: String) : ViewModel() {
    private val repo = services.playlists

    private val _head = MutableStateFlow<Load<PlaylistHead>>(Load.Loading)
    val head: StateFlow<Load<PlaylistHead>> = _head.asStateFlow()

    private val reload = MutableStateFlow(0)
    private var firstPage: Deferred<PlaylistDetails>? = null

    /** The playlist is one of the user's own: the Materialious list or the linked Invidious account's. */
    data class PlaylistHead(val details: PlaylistDetails, val owned: Boolean) {
        val renamable: Boolean get() = owned && !details.isBackend
    }

    val videos: Flow<PagingData<PlaylistVideo>> = reload.flatMapLatest {
        val first = viewModelScope.async { repo.page(playlistId, 1) }
        firstPage = first
        launchCatching({ _head.value = Load.Failed(it) }) {
            val details = first.await()
            val owned = runCatching { repo.all().any { it.playlistId == playlistId } }.getOrDefault(false)
            _head.value = Load.Loaded(PlaylistHead(details, owned))
        }
        Pager(DefaultPaging) {
            KeyedPagingSource(1) { page ->
                val items = (if (page == 1) first.await() else repo.page(playlistId, page)).videos
                // Invidious and the backend both cut at 100; a shorter page is the last.
                items to if (items.size < PAGE_SIZE) null else page + 1
            }
        }.flow
    }.cachedIn(viewModelScope)

    fun rename(title: String, description: String = "") {
        val name = title.trim()
        val head = (_head.value as? Load.Loaded)?.value ?: return
        if (name.isEmpty() || !head.renamable) return
        launchCatching {
            repo.rename(playlistId, name, description.trim())
            _head.value = Load.Loaded(head.copy(details = head.details.copy(title = name, description = description.trim())))
        }
    }

    fun delete(onDeleted: () -> Unit) {
        launchCatching { repo.delete(playlistId); onDeleted() }
    }

    fun remove(indexId: String) {
        launchCatching({ android.util.Log.w("MatPlaylists", "remove failed: ${it.javaClass.simpleName}: ${it.message?.take(120)}") }) { repo.remove(playlistId, indexId); reload.update { it + 1 } }
    }

    companion object {
        const val PAGE_SIZE = 100

        fun factory(services: DataServices, playlistId: String): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T = PlaylistViewModel(services, playlistId) as T
        }
    }
}

/** A row of the "save to" sheet: a playlist, and whether the video is already in it. */
data class SaveRow(val playlist: PlaylistSummary, val contains: Boolean, val busy: Boolean = false, val indexId: String? = null)

/** Saves [video] into the playlists the user picks, and removes it again from those it is already in. */
class AddToPlaylistViewModel(private val services: DataServices, private val video: VideoRef) : ViewModel() {
    private val repo = services.playlists

    private val _state = MutableStateFlow<Load<List<SaveRow>>>(Load.Loading)
    val state: StateFlow<Load<List<SaveRow>>> = _state.asStateFlow()

    val providers: List<PlaylistProvider> get() = repo.providers

    init { load() }

    fun load() {
        launchCatching({ _state.value = Load.Failed(it) }) {
            _state.value = Load.Loaded(rows(force = true))
        }
    }

    /** Watch later leads; when it has not been made yet a row stands in for it and is made on the first tick. */
    private suspend fun rows(force: Boolean): List<SaveRow> {
        val all = repo.all(force).map { p ->
            val entry = repo.entriesOf(p, video.videoId).firstOrNull()
            SaveRow(
                PlaylistSummary(p.playlistId, p.title, if (p.videoCount > 0) p.videoCount else p.videos.size, p.playlistThumbnail, p.isBackend),
                contains = entry != null, indexId = entry?.indexId,
            )
        }.sortedByDescending { it.playlist.isWatchLater }
        val stand = SaveRow(PlaylistSummary(PENDING_WATCH_LATER, WATCH_LATER_TITLE, 0, "", false), contains = false)
        return if (all.any { it.playlist.isWatchLater } || providers.isEmpty()) all else listOf(stand) + all
    }

    private fun update(id: String, f: (SaveRow) -> SaveRow) = _state.update { s ->
        if (s is Load.Loaded) Load.Loaded(s.value.map { if (it.playlist.playlistId == id) f(it) else it }) else s
    }

    /** Adds the video to the playlist, or takes it out when it is already there. */
    fun toggle(row: SaveRow) {
        val id = row.playlist.playlistId
        if (row.busy) return
        update(id) { it.copy(busy = true) }
        launchCatching({ update(id) { r -> r.copy(busy = false) } }) {
            if (id == PENDING_WATCH_LATER) {
                repo.add(repo.watchLaterId() ?: error("No place for playlists"), video)
            } else if (row.contains) repo.remove(id, row.indexId ?: error("No entry id to remove")) else repo.add(id, video)
            _state.value = Load.Loaded(rows(force = true))
        }
    }

    /** Creates a playlist and puts the video in it. */
    fun createAndAdd(title: String, provider: PlaylistProvider, privacy: PlaylistPrivacy = PlaylistPrivacy.Private) {
        val name = title.trim()
        if (name.isEmpty()) return
        launchCatching {
            val id = repo.create(name, provider, privacy)
            repo.add(id, video)
            _state.value = Load.Loaded(rows(force = true))
        }
    }

    companion object {
        /** The id of the row that stands in for a Watch later that does not exist yet. */
        const val PENDING_WATCH_LATER = "watch-later-pending"

        fun factory(services: DataServices, video: VideoRef): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T = AddToPlaylistViewModel(services, video) as T
        }
    }
}
