package it.micheledg.materialious.app.data

import it.micheledg.materialious.data.HistoryEntry
import it.micheledg.materialious.data.VideoItem
import it.micheledg.materialious.feed.PartialWatch
import it.micheledg.materialious.feed.RecentWatch
import it.micheledg.materialious.feed.Source
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** A video suggested for Home and where the suggestion came from; [seedVideoId] is the watched video it is related to. */
data class Recommendation(val item: VideoItem, val source: Source, val seedVideoId: String? = null)

/** What the Home feed learns from the history besides the subscriptions: videos to suggest, and what is already done. */
data class HomeSignals(
    val recommendations: List<Recommendation> = emptyList(),
    /** Watched to 90% or more. */
    val watched: Set<String> = emptySet(),
    /** Anywhere in the history. */
    val seen: Set<String> = emptySet(),
    /** Fraction watched of each video in the history that has a length. */
    val progress: Map<String, Double> = emptyMap(),
    /** Started but not finished, for the Continue watching row. */
    val partial: List<PartialWatch> = emptyList(),
    /** The latest videos watched, for the "Because you watched" shelves. */
    val recentWatches: List<RecentWatch> = emptyList(),
    /** Title of every video in the history, to word a reason. */
    val titles: Map<String, String> = emptyMap(),
    /** The history's videos as list items, for the Continue watching row (they may be in no feed). */
    val historyItems: Map<String, VideoItem> = emptyMap(),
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
    /** Channels the Takeout says were watched but are not subscribed to, best first (see [TakeoutChannels]). */
    private val takeoutChannels: suspend () -> List<String> = { emptyList() },
    /** The latest uploads of one channel. */
    private val channelLatest: suspend (channelId: String) -> List<VideoItem> = { emptyList() },
    /** The videos the search finds for a topic phrase. */
    private val search: suspend (query: String) -> List<VideoItem> = { emptyList() },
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

    /** Forgets the combined answer (not the lists behind it), so the next [load] picks its sources again. */
    suspend fun invalidate() = lock.withLock { signals = null }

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
        val takeoutAll = guarded { takeoutChannels() }
        var recommendations = batch(entries, takeoutAll, 0)
        if (recommendations.isEmpty()) recommendations = fromCache("popular") { popular() }.map { Recommendation(it, Source.Popular) }
        if (recommendations.isEmpty()) recommendations = fromCache("trending") { trending() }.map { Recommendation(it, Source.Trending) }
        val progress = entries.filter { it.lengthSeconds > 0 }.associate { it.videoId to (it.progress.toDouble() / it.lengthSeconds).coerceIn(0.0, 1.0) }
        val partial = entries.filter { it.lengthSeconds > 0 && it.authorId != null && (progress[it.videoId] ?: 0.0).let { p -> p >= 0.05 && p < 0.9 } }
            .map { PartialWatch(it.videoId, it.title, it.authorId.orEmpty(), progress.getValue(it.videoId), it.watched) }
        val recent = entries.filter { it.lengthSeconds > 0 }.take(RECENT)
            .map { RecentWatch(it.videoId, it.title, it.authorId.orEmpty(), it.watched, progress.getValue(it.videoId)) }
        val result = HomeSignals(recommendations, watched, seen, progress, partial, recent, entries.associate { it.videoId to it.title }, entries.take(HISTORY_ITEMS).associate { it.videoId to it.toItem() })
        lock.withLock { signals = result; signalsAt = clock(); lastEntries = entries; lastTakeout = takeoutAll; page = 0; exhausted = false }
        return result
    }

    /** One round of suggestions: the related lists of [seeds] watched videos and the latest of [TakeoutChannels.COUNT] Takeout channels, [round] steps down the lists. */
    private suspend fun batch(entries: List<HistoryEntry>, takeoutAll: List<String>, round: Int): List<Recommendation> {
        val seedIds = entries.map { it.videoId }.distinct().drop(round * seeds).take(seeds)
        val lists = coroutineScope {
            seedIds.map { id -> async { fromCache("seed:$id") { related(id) }.map { Recommendation(it, Source.RelatedRecent, id) } } }.awaitAll()
        }
        val takeout = takeoutAll.drop(round * TakeoutChannels.COUNT).take(TakeoutChannels.COUNT)
        val takeoutLists = coroutineScope {
            takeout.map { id -> async { fromCache("channel:$id") { channelLatest(id) }.take(TakeoutChannels.PER_CHANNEL).map { Recommendation(it, Source.TakeoutChannel) } } }.awaitAll()
        }
        return interleave(takeoutLists + lists.map { it.take(perSeed) })
    }

    private val moreLock = Mutex()
    private var page = 0
    private var exhausted = false
    private var lastEntries: List<HistoryEntry> = emptyList()
    private var lastTakeout: List<String> = emptyList()

    /**
     * The next round of suggestions (older seeds, more Takeout channels), added to what [load] answered; false when
     * there was nothing new or one is already on its way. Home asks for it near the end of its list, because the
     * engine's list can now end early.
     */
    suspend fun more(): Boolean {
        val known = lock.withLock { if (exhausted) null else signals } ?: return false
        if (!moreLock.tryLock()) return false
        try {
            val round = lock.withLock { page + 1 }
            val have = known.recommendations.mapTo(HashSet()) { it.item.videoId }
            val fresh = batch(lastEntries, lastTakeout, round).filter { it.item.videoId !in have && it.item.videoId !in known.seen }
            return lock.withLock {
                if (signals !== known) return@withLock false
                page = round
                if (fresh.isEmpty()) { exhausted = true; return@withLock false }
                signals = known.copy(recommendations = known.recommendations + fresh)
                true
            }
        } finally {
            moreLock.unlock()
        }
    }

    private fun HistoryEntry.toItem() = VideoItem(
        videoId = videoId, title = title, author = author, authorId = authorId.orEmpty(),
        videoThumbnails = if (thumbnail.isBlank()) emptyList() else listOf(it.micheledg.materialious.data.Thumbnail(url = thumbnail)), lengthSeconds = lengthSeconds,
    )

    /** What the search finds for a topic chip, kept for [ttlMillis] like the other lists. */
    suspend fun topic(token: String): List<VideoItem> = fromCache("topic:$token") { search(token) }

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
    private fun interleave(lists: List<List<Recommendation>>): List<Recommendation> {
        val out = ArrayList<Recommendation>()
        val seen = HashSet<String>()
        for (i in 0 until (lists.maxOfOrNull { it.size } ?: 0)) {
            for (l in lists) l.getOrNull(i)?.let { if (seen.add(it.item.videoId)) out += it }
        }
        return out
    }

    companion object {
        const val SEEDS = 5
        const val PER_SEED = 10
        const val RECENT = 10
        const val HISTORY_ITEMS = 50
        private const val WATCHED = 0.9
    }
}
