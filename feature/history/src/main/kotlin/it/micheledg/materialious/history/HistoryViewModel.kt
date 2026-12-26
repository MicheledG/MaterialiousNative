package it.micheledg.materialious.history

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.paging.Pager
import androidx.paging.PagingData
import androidx.paging.insertSeparators
import androidx.paging.filter
import androidx.paging.map
import androidx.paging.cachedIn
import it.micheledg.materialious.data.DataServices
import it.micheledg.materialious.data.DefaultPaging
import it.micheledg.materialious.data.HistoryEntry
import it.micheledg.materialious.data.KeyedPagingSource
import it.micheledg.materialious.data.donePagingData
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** A line of the history list: a day heading, or a video watched that day. */
sealed interface HistoryRow {
    data class Day(val day: java.time.LocalDate) : HistoryRow
    data class Entry(val entry: HistoryEntry) : HistoryRow
}

/** The words are in the title or the channel name, whatever the case. */
fun HistoryEntry.matches(words: String) = title.contains(words, ignoreCase = true) || author.contains(words, ignoreCase = true)

private fun HistoryEntry.day(zone: java.time.ZoneId) = java.time.Instant.ofEpochMilli(watched).atZone(zone).toLocalDate()

/** Puts a heading before the first video of each day; the list is newest first. */
fun groupByDay(data: PagingData<HistoryEntry>, zone: java.time.ZoneId = java.time.ZoneId.systemDefault()): PagingData<HistoryRow> =
    data.map<HistoryEntry, HistoryRow> { HistoryRow.Entry(it) }.insertSeparators { before, after ->
        val next = (after as? HistoryRow.Entry)?.entry?.day(zone)
        if (next != null && next != (before as? HistoryRow.Entry)?.entry?.day(zone)) HistoryRow.Day(next) else null
    }

/** The watch history of the profile: newest first, paged, with delete one and clear all. */
@OptIn(ExperimentalCoroutinesApi::class)
class HistoryViewModel(private val services: DataServices) : ViewModel() {
    private val repo = services.history

    /** False when the profile has no account to keep a history or switched it off. */
    val available: Boolean get() = repo.available

    private val reload = MutableStateFlow(0)

    private val _failures = Channel<Unit>(Channel.CONFLATED)

    /** One event for each change the server did not take. */
    val failures: Flow<Unit> = _failures.receiveAsFlow()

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

    /** The words the list is narrowed to; the server has no search of its own, so the pages loaded are filtered. */
    val query = MutableStateFlow("")

    /** [entries] with a heading per day, narrowed by [query]. */
    val rows: Flow<PagingData<HistoryRow>> = entries.combine(query) { data, q ->
        val words = q.trim()
        groupByDay(if (words.isEmpty()) data else data.filter { it.matches(words) })
    }.cachedIn(viewModelScope)

    fun delete(videoId: String) {
        viewModelScope.launch {
            try { repo.delete(videoId); reload.update { it + 1 } } catch (e: kotlin.coroutines.cancellation.CancellationException) { throw e } catch (_: Exception) { _failures.trySend(Unit) }
        }
    }

    fun clear() {
        viewModelScope.launch {
            try { repo.clear(); reload.update { it + 1 } } catch (e: kotlin.coroutines.cancellation.CancellationException) { throw e } catch (_: Exception) { _failures.trySend(Unit) }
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
