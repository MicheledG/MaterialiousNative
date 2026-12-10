package it.micheledg.materialious.history

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.paging.Pager
import androidx.paging.PagingData
import androidx.paging.cachedIn
import it.micheledg.materialious.data.DataServices
import it.micheledg.materialious.data.DefaultPaging
import it.micheledg.materialious.data.HistoryEntry
import it.micheledg.materialious.data.KeyedPagingSource
import it.micheledg.materialious.data.donePagingData
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** The watch history of the profile: newest first, paged, with delete one and clear all. */
@OptIn(ExperimentalCoroutinesApi::class)
class HistoryViewModel(private val services: DataServices) : ViewModel() {
    private val repo = services.history

    /** False when the profile has no account to keep a history or switched it off. */
    val available: Boolean get() = repo.available

    private val reload = MutableStateFlow(0)

    val entries: Flow<PagingData<HistoryEntry>> = reload.flatMapLatest {
        if (!repo.available) flowOf(donePagingData()) else {
            val seen = HashSet<String>()
            Pager(DefaultPaging) {
                KeyedPagingSource(0) { page ->
                    val items = repo.page(page)
                    // The backend cuts a page at 100 entries; a shorter page is the last.
                    items.filter { seen.add(it.videoId) } to if (items.size < PAGE_SIZE) null else page + 1
                }
            }.flow
        }
    }.cachedIn(viewModelScope)

    fun delete(videoId: String) {
        viewModelScope.launch {
            try { repo.delete(videoId); reload.update { it + 1 } } catch (e: kotlin.coroutines.cancellation.CancellationException) { throw e } catch (_: Exception) { reload.update { it + 1 } }
        }
    }

    fun clear() {
        viewModelScope.launch {
            try { repo.clear(); reload.update { it + 1 } } catch (e: kotlin.coroutines.cancellation.CancellationException) { throw e } catch (_: Exception) { reload.update { it + 1 } }
        }
    }

    companion object {
        const val PAGE_SIZE = 100

        fun factory(services: DataServices): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T = HistoryViewModel(services) as T
        }
    }
}
