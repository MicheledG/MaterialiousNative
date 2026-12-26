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
import it.micheledg.materialious.data.PlaylistWalk
import it.micheledg.materialious.data.VideoRef
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.receiveAsFlow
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

    private val _failures = Channel<Unit>(Channel.CONFLATED)

    /** One event for each change the server did not take. */
    val failures: Flow<Unit> = _failures.receiveAsFlow()

    init {
        load()
        // A playlist changed elsewhere (its own page, the save sheet): read the list again.
        viewModelScope.launch {
            var seen = repo.changes.value
            repo.changes.collect { v -> if (v != seen) { seen = v; reread() } }
        }
    }

    /** Reads again after a change. The list on screen no longer tells the truth: if this fails, the page says so and offers a retry. */
    private suspend fun reread(force: Boolean = false) {
        try { _state.value = Load.Loaded(repo.summaries(force)) }
        catch (e: kotlin.coroutines.cancellation.CancellationException) { throw e }
        catch (e: Exception) { _state.value = Load.Failed(e) }
    }

    fun load(force: Boolean = false) {
        if (_state.value !is Load.Loaded) _state.value = Load.Loading
        launchCatching({ _state.value = Load.Failed(it) }) { _state.value = Load.Loaded(repo.summaries(force)) }
    }

    fun create(title: String, provider: PlaylistProvider, privacy: PlaylistPrivacy = PlaylistPrivacy.Private, onCreated: (String) -> Unit = {}) {
        val name = title.trim()
        if (name.isEmpty()) return
        launchCatching({ _failures.trySend(Unit) }) {
            val id = repo.create(name, provider, privacy)
            reread(force = true)
            onCreated(id)
        }
    }

    fun delete(playlistId: String) {
        launchCatching({ _failures.trySend(Unit) }) {
            repo.delete(playlistId)
            _state.update { s -> if (s is Load.Loaded) Load.Loaded(s.value.filterNot { it.playlistId == playlistId }) else s }
            reread(force = true)
        }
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

    private val _failures = Channel<Unit>(Channel.CONFLATED)

    /** One event for each change the server did not take. */
    val failures: Flow<Unit> = _failures.receiveAsFlow()

    /** The playlist is one of the user's own: the Materialious list or the linked Invidious account's. */
    data class PlaylistHead(val details: PlaylistDetails, val owned: Boolean) {
        val renamable: Boolean get() = owned && !details.isBackend
    }

    val videos: Flow<PagingData<PlaylistVideo>> = reload.flatMapLatest {
        val walk = PlaylistWalk(repo, playlistId)
        var first = readFirst(walk)
        Pager(DefaultPaging) {
            KeyedPagingSource(1) { page ->
                // A retry after a failed first page reads it again, head included.
                if (page == 1 && first.isCancelled) first = readFirst(walk)
                val step = if (page == 1) first.await() else walk.read(page)
                step.details.videos to step.next
            }
        }.flow
    }.cachedIn(viewModelScope)

    /** Reads the first page, which also gives the head. */
    private fun readFirst(walk: PlaylistWalk): Deferred<PlaylistWalk.Step> {
        val first = viewModelScope.async { walk.read(1) }
        launchCatching({ _head.value = Load.Failed(it) }) {
            val details = first.await().details
            val owned = runCatching { repo.all().any { it.playlistId == playlistId } }.getOrDefault(false)
            _head.value = Load.Loaded(PlaylistHead(details, owned))
        }
        return first
    }

    fun rename(title: String, description: String = "") {
        val name = title.trim()
        val head = (_head.value as? Load.Loaded)?.value ?: return
        if (name.isEmpty() || !head.renamable) return
        launchCatching({ _failures.trySend(Unit) }) {
            repo.rename(playlistId, name, description.trim())
            _head.value = Load.Loaded(head.copy(details = head.details.copy(title = name, description = description.trim())))
        }
    }

    fun delete(onDeleted: () -> Unit) {
        launchCatching({ _failures.trySend(Unit) }) { repo.delete(playlistId); onDeleted() }
    }

    fun remove(indexId: String) {
        launchCatching({ _failures.trySend(Unit); android.util.Log.w("MatPlaylists", "remove failed: ${it.javaClass.simpleName}: ${it.message?.take(120)}") }) { repo.remove(playlistId, indexId); reload.update { it + 1 } }
    }

    companion object {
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

    private val _failed = MutableStateFlow(false)

    /** The last tick or new playlist did not reach the server. */
    val failed: StateFlow<Boolean> = _failed.asStateFlow()

    fun clearFailure() { _failed.value = false }

    /** Reads the rows anew: the sheet asks each time it opens. While a tick is being saved they stay, and are read again after it. */
    fun load() {
        if ((_state.value as? Load.Loaded)?.value.orEmpty().any { it.busy }) return
        _state.value = Load.Loading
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

    /** Reads the rows again after a saved change; when that fails, [saved] applies the change to what is shown. */
    private suspend fun reread(saved: () -> Unit) {
        try { _state.value = Load.Loaded(rows(force = true)) }
        catch (e: kotlin.coroutines.cancellation.CancellationException) { throw e }
        catch (e: Exception) { saved() }
    }

    /** Adds the video to the playlist, or takes it out when it is already there. */
    fun toggle(row: SaveRow) {
        val id = row.playlist.playlistId
        if (row.busy) return
        update(id) { it.copy(busy = true) }
        clearFailure()
        launchCatching({ _failed.value = true; update(id) { r -> r.copy(busy = false) } }) {
            val target = if (id == PENDING_WATCH_LATER) repo.watchLaterId() ?: error("No place for playlists") else id
            if (row.contains) repo.remove(target, row.indexId ?: entryId(target) ?: error("No entry id to remove")) else repo.add(target, video)
            reread { update(id) { r -> r.copy(playlist = r.playlist.copy(playlistId = target), contains = !row.contains, busy = false, indexId = null) } }
        }
    }

    /** For a row ticked while the list could not be read again, so its entry is not known yet. */
    private suspend fun entryId(playlistId: String): String? =
        repo.all().firstOrNull { it.playlistId == playlistId }?.let { repo.entriesOf(it, video.videoId).firstOrNull()?.indexId }

    /** Creates a playlist and puts the video in it. */
    fun createAndAdd(title: String, provider: PlaylistProvider, privacy: PlaylistPrivacy = PlaylistPrivacy.Private) {
        val name = title.trim()
        if (name.isEmpty()) return
        clearFailure()
        launchCatching({ _failed.value = true }) {
            val id = repo.create(name, provider, privacy)
            repo.add(id, video)
            reread {
                val added = SaveRow(PlaylistSummary(id, name, 1, "", provider == PlaylistProvider.Materialious), contains = true)
                _state.update { s -> if (s is Load.Loaded) Load.Loaded(s.value + added) else s }
            }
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
