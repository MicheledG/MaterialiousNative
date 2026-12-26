package it.micheledg.materialious.search

import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.listSaver
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.paging.Pager
import androidx.paging.PagingData
import androidx.paging.cachedIn
import it.micheledg.materialious.data.DataServices
import it.micheledg.materialious.data.DefaultPaging
import it.micheledg.materialious.data.SearchDate
import it.micheledg.materialious.data.SearchDuration
import it.micheledg.materialious.data.SearchSort
import it.micheledg.materialious.data.donePagingData
import it.micheledg.materialious.data.SearchFilters
import it.micheledg.materialious.data.SearchItem
import it.micheledg.materialious.data.SearchType
import it.micheledg.materialious.data.numberedSource
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** A result's identity, so a video repeated across pages shows once. */
internal fun SearchItem.key(): String = when (this) {
    is SearchItem.Video -> "v:" + video.videoId
    is SearchItem.Channel -> "c:" + channel.authorId
    is SearchItem.Playlist -> "p:" + playlist.playlistId
}

/** Where a search screen starts, and what of it is saved for a process killed in the background. */
data class SearchStart(val text: String = "", val submitted: String? = null, val filters: SearchFilters = SearchFilters()) {
    companion object {
        /** A link's or a hashtag's [query] runs on entry. */
        fun of(query: String, type: SearchType) = SearchStart(query, query.trim().takeIf { it.isNotEmpty() }, SearchFilters(type = type))

        val Saver: Saver<SearchStart, Any> = listSaver(
            save = { listOf(it.text, it.submitted, it.filters.type.name, it.filters.date.name, it.filters.duration.name, it.filters.sort.name) },
            restore = {
                SearchStart(
                    it[0]!!, it[1],
                    SearchFilters(type = SearchType.valueOf(it[2]!!), date = SearchDate.valueOf(it[3]!!), duration = SearchDuration.valueOf(it[4]!!), sort = SearchSort.valueOf(it[5]!!)),
                )
            },
        )
    }
}

/**
 * The search screen's state: the text in the field, the query that was submitted, the filters, the
 * suggestions for the text, and the paged results of the submitted query.
 */
@OptIn(FlowPreview::class, ExperimentalCoroutinesApi::class)
class SearchViewModel(private val services: DataServices, initial: SearchStart = SearchStart()) : ViewModel() {
    private val _text = MutableStateFlow(initial.text)
    val text: StateFlow<String> = _text.asStateFlow()

    private val _submitted = MutableStateFlow(initial.submitted)
    val submitted: StateFlow<String?> = _submitted.asStateFlow()

    private val _filters = MutableStateFlow(initial.filters)
    val filters: StateFlow<SearchFilters> = _filters.asStateFlow()

    /** Suggestions follow the text 250 ms after the last key and are empty once a search is submitted. */
    val suggestions: StateFlow<List<String>> = combine(_text, _submitted) { t, s -> t to s }
        .debounce(250)
        .mapLatest { (t, s) ->
            if (t.isBlank() || t.trim() == s) emptyList()
            else runCatching { services.invidious.suggestions(t.trim()) }.getOrDefault(emptyList())
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** Earlier searches on this device, newest first; empty when the profile keeps none. */
    val history: StateFlow<List<String>> = (services.searchHistory?.items ?: flowOf(emptyList()))
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val results: Flow<PagingData<SearchItem>> = combine(_submitted, _filters) { q, f -> q to f }
        .flatMapLatest { (q, f) ->
            if (q == null) flowOf(donePagingData()) else {
                Pager(DefaultPaging) {
                    val seen = HashSet<String>()
                    numberedSource(shown = { page ->
                        page.filter { !(services.settings.hideShorts && it is SearchItem.Video && it.video.hiddenByHideShorts) }
                            .filter { seen.add(it.key()) }
                    }) { page -> services.invidious.search(q, f, page) }
                }.flow
            }
        }
        .cachedIn(viewModelScope)

    fun onTextChange(value: String) { _text.value = value }

    fun submit(query: String = _text.value) {
        val q = query.trim()
        if (q.isEmpty()) return
        _text.value = q
        _submitted.value = q
        services.searchHistory?.let { store -> viewModelScope.launch { store.add(q) } }
    }

    fun forget(query: String) { services.searchHistory?.let { viewModelScope.launch { it.remove(query) } } }

    /** Puts a search in the field to edit it, without running it (the arrow on a suggestion). */
    fun edit(query: String) { _text.value = query }

    fun clear() {
        _text.value = ""
        _submitted.value = null
    }

    fun setFilters(update: (SearchFilters) -> SearchFilters) = _filters.update(update)

    companion object {
        fun factory(services: DataServices, initial: SearchStart = SearchStart()): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T = SearchViewModel(services, initial) as T
        }
    }
}
