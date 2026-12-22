package it.micheledg.materialious.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.paging.compose.LazyPagingItems

/** [ids] made unique: a lazy list refuses a key twice, and a server's pages can repeat an item. */
fun uniqueKeys(ids: List<Any?>): List<String> {
    val seen = HashMap<Any?, Int>()
    return ids.map { id ->
        val n = seen.merge(id, 1, Int::plus)!!
        if (n == 1) "$id" else "$id#$n"
    }
}

/** A stable key for every loaded item, by what [id] says it is. */
@Composable
fun <T : Any> LazyPagingItems<T>.stableKeys(id: (T) -> Any): (Int) -> Any {
    val snapshot = itemSnapshotList
    val keys = remember(snapshot) { uniqueKeys(snapshot.map { it?.let(id) }) }
    return { i -> keys.getOrNull(i) ?: "at$i" }
}
