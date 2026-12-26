package it.micheledg.materialious.data

import androidx.paging.LoadState
import androidx.paging.LoadStates
import androidx.paging.PagingConfig
import androidx.paging.PagingData
import androidx.paging.PagingSource
import androidx.paging.PagingState

/**
 * A paging source over a list that continues by a key (a page number or a continuation token): [load] reads
 * the page for a key and names the next key, null at the end. Errors become `LoadResult.Error`, so the list
 * shows a retry row instead of crashing.
 */
class KeyedPagingSource<K : Any, V : Any>(
    private val first: K,
    private val load: suspend (K) -> Pair<List<V>, K?>,
) : PagingSource<K, V>() {
    override suspend fun load(params: LoadParams<K>): LoadResult<K, V> = try {
        val (items, next) = load(params.key ?: first)
        LoadResult.Page(items, prevKey = null, nextKey = next)
    } catch (e: kotlin.coroutines.cancellation.CancellationException) {
        throw e
    } catch (e: Exception) {
        LoadResult.Error(e)
    }

    override fun getRefreshKey(state: PagingState<K, V>): K? = null
}

/**
 * Pages that end when one comes back empty (Invidious search has no total). [shown] is what of a page is listed: one with
 * nothing to list is not the end, unless [MAX_BARREN] in a row have nothing.
 */
fun <V : Any> numberedSource(firstPage: Int = 1, shown: (List<V>) -> List<V> = { it }, load: suspend (Int) -> List<V>): KeyedPagingSource<Int, V> =
    KeyedPagingSource(firstPage) { first ->
        var n = first
        var left = MAX_BARREN
        while (true) {
            val page = load(n++)
            val items = shown(page)
            if (page.isEmpty()) return@KeyedPagingSource items to null
            if (items.isNotEmpty()) return@KeyedPagingSource items to n
            if (--left == 0) return@KeyedPagingSource items to null
        }
        @Suppress("UNREACHABLE_CODE") error("unreachable")
    }

private const val MAX_BARREN = 5

/** Pages that end when the server stops naming a continuation. */
fun <V : Any> continuationSource(load: suspend (String?) -> Paged<V>): PagingSource<String, V> =
    KeyedPagingSource<String, V>(FIRST_CONTINUATION) { token ->
        val page = load(if (token == FIRST_CONTINUATION) null else token)
        page.items to page.next
    }

private const val FIRST_CONTINUATION = "\u0000first"

/**
 * A local list shown a chunk at a time ("related videos"): the whole list is known, the screen asks for more
 * as the reader scrolls, so a long list never becomes endless black space below the fold.
 */
fun <V : Any> chunkedSource(items: List<V>, chunk: Int = 12): PagingSource<Int, V> =
    KeyedPagingSource(0) { start ->
        val end = minOf(items.size, start + chunk)
        items.subList(start.coerceAtMost(items.size), end) to if (end >= items.size) null else end
    }

/** One setting for every list: 20 an item page, no placeholders, a little prefetch. */
val DefaultPaging = PagingConfig(pageSize = 20, prefetchDistance = 6, enablePlaceholders = false, initialLoadSize = 20)

/** Removes repeats while keeping the first: Invidious sometimes repeats a video across pages. */
fun <V : Any, K> List<V>.distinctBy(seen: MutableSet<K>, key: (V) -> K): List<V> = filter { seen.add(key(it)) }

/** An already-finished empty list: unlike `PagingData.empty()` it reports its load states, so a collector sees it as done. */
fun <V : Any> donePagingData(): PagingData<V> {
    val done = LoadState.NotLoading(endOfPaginationReached = true)
    return PagingData.from(emptyList(), sourceLoadStates = LoadStates(done, done, done))
}
