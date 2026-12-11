package it.micheledg.materialious.data

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update

/** The searches this device remembers for one profile, newest first. */
interface SearchHistoryStore {
    val items: Flow<List<String>>
    suspend fun add(query: String)
    suspend fun remove(query: String)
    suspend fun clear()
}

/** The list rules shared by every store: newest first, no repeats (ignoring case), at most [MAX]. */
object SearchHistoryRules {
    const val MAX = 20

    fun added(old: List<String>, query: String): List<String> {
        val q = query.trim()
        if (q.isEmpty()) return old
        return (listOf(q) + old.filterNot { it.equals(q, ignoreCase = true) }).take(MAX)
    }
}

/** A store that lives as long as the process; for tests and profiles without a device store. */
class MemorySearchHistory(initial: List<String> = emptyList()) : SearchHistoryStore {
    private val state = MutableStateFlow(initial)
    override val items: Flow<List<String>> = state
    override suspend fun add(query: String) = state.update { SearchHistoryRules.added(it, query) }
    override suspend fun remove(query: String) = state.update { list -> list.filterNot { it == query } }
    override suspend fun clear() { state.value = emptyList() }
}
