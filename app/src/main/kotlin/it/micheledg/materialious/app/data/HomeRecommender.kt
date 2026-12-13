package it.micheledg.materialious.app.data

import it.micheledg.materialious.data.HistoryEntry
import it.micheledg.materialious.data.VideoItem
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** What the Home feed learns from the history besides the subscriptions: videos to suggest, and what is already done. */
data class HomeSignals(
    val recommendations: List<VideoItem> = emptyList(),
    /** Watched to 90% or more. */
    val watched: Set<String> = emptySet(),
    /** Anywhere in the history. */
    val seen: Set<String> = emptySet(),
)

/**
 * Recommendations for Home: the related videos of the last few videos watched, fetched side by side and kept in
 * memory for [ttlMillis] so a tab switch or a refresh does not ask the server again. With no history (or none of
 * its videos answering) the instance's popular list stands in, and trending after it. Every source may fail;
 * a failure is an empty list, never an error, because Home does not wait for it.
 */
class HomeRecommender(
    private val history: suspend () -> List<HistoryEntry>,
    private val related: suspend (videoId: String) -> List<VideoItem>,
    private val popular: suspend () -> List<VideoItem>,
    private val trending: suspend () -> List<VideoItem>,
    private val clock: () -> Long = System::currentTimeMillis,
    private val ttlMillis: Long = 30 * 60 * 1000L,
    private val seeds: Int = SEEDS,
    private val perSeed: Int = PER_SEED,
) {
    private class Entry(val at: Long, val items: List<VideoItem>)

    private val cache = HashMap<String, Entry>()
    private val lock = Mutex()
    private var signalsAt = 0L
    private var signals: HomeSignals? = null

    /** The cached answer while it is fresh; [force] (a pull to refresh) asks again. */
    suspend fun load(force: Boolean = false): HomeSignals {
        lock.withLock {
            val known = signals
            if (!force && known != null && clock() - signalsAt < ttlMillis) return known
            if (force) cache.clear()
        }
        val entries = guarded { history() }.sortedByDescending { it.watched }
        val watched = entries.filter { it.lengthSeconds > 0 && it.progress >= it.lengthSeconds * WATCHED }.mapTo(HashSet()) { it.videoId }
        val seen = entries.mapTo(HashSet()) { it.videoId }
        val lists = coroutineScope {
            entries.map { it.videoId }.distinct().take(seeds).map { id -> async { fromCache("seed:$id") { related(id) } } }.awaitAll()
        }
        var recommendations = interleave(lists.map { it.take(perSeed) })
        if (recommendations.isEmpty()) recommendations = fromCache("popular") { popular() }
        if (recommendations.isEmpty()) recommendations = fromCache("trending") { trending() }
        val result = HomeSignals(recommendations, watched, seen)
        lock.withLock { signals = result; signalsAt = clock() }
        return result
    }

    private suspend fun fromCache(key: String, fetch: suspend () -> List<VideoItem>): List<VideoItem> {
        lock.withLock { cache[key]?.takeIf { clock() - it.at < ttlMillis }?.let { return it.items } }
        val items = guarded { fetch() }
        // A failed or empty answer is not kept: the next load tries again.
        if (items.isNotEmpty()) lock.withLock { cache[key] = Entry(clock(), items) }
        return items
    }

    private suspend fun <T> guarded(block: suspend () -> List<T>): List<T> =
        try { block() } catch (e: CancellationException) { throw e } catch (e: Exception) { emptyList() }

    /** One from each list in turn, so no single seed owns the front; repeats dropped. */
    private fun interleave(lists: List<List<VideoItem>>): List<VideoItem> {
        val out = ArrayList<VideoItem>()
        val seen = HashSet<String>()
        for (i in 0 until (lists.maxOfOrNull { it.size } ?: 0)) {
            for (l in lists) l.getOrNull(i)?.let { if (seen.add(it.videoId)) out += it }
        }
        return out
    }

    companion object {
        const val SEEDS = 5
        const val PER_SEED = 10
        private const val WATCHED = 0.9
    }
}
