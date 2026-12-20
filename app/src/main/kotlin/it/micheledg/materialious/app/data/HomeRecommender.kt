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
 * memory for [ttlMillis] so a tab switch or a refresh does not ask the server again. Beside them come the latest of
 * the Takeout channels and the search's answer for the profile's topics: everything suggested relates to what the
 * viewer watched or follows, never to what is popular or live everywhere. Every source may fail; a failure is an
 * empty list (and a line in the log), never an error, because Home does not wait for it.
 */
class HomeRecommender(
    private val history: suspend () -> List<HistoryEntry>,
    private val related: suspend (videoId: String) -> List<VideoItem>,
    /** Channels the Takeout says were watched but are not subscribed to, best first (see [TakeoutChannels]). */
    private val takeoutChannels: suspend () -> List<String> = { emptyList() },
    /** The latest uploads of one channel. */
    private val channelLatest: suspend (channelId: String) -> List<VideoItem> = { emptyList() },
    /** The videos the search finds for a topic phrase. */
    private val search: suspend (query: String) -> List<VideoItem> = { emptyList() },
    /** Topics worth searching for, best first: the followed phrases, then the strongest topics of the profile. */
    private val topicQueries: suspend () -> List<String> = { emptyList() },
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
        val entries = guarded("history") { history() }.sortedByDescending { it.watched }
        val watched = entries.filter { it.lengthSeconds > 0 && it.progress >= it.lengthSeconds * WATCHED }.mapTo(HashSet()) { it.videoId }
        val seen = entries.mapTo(HashSet()) { it.videoId }
        val takeoutAll = guarded("takeoutPick") { takeoutChannels() }
        val queries = guarded("topics") { topicQueries() }
        val recommendations = batch(entries, takeoutAll, queries, 0)
        HomeLog.d("load: history=${entries.size} takeoutChannels=${takeoutAll.size} topicQueries=${queries.size} suggestions=${recommendations.size}")
        val progress = entries.filter { it.lengthSeconds > 0 }.associate { it.videoId to (it.progress.toDouble() / it.lengthSeconds).coerceIn(0.0, 1.0) }
        val partial = entries.filter { it.lengthSeconds > 0 && it.authorId != null && (progress[it.videoId] ?: 0.0).let { p -> p >= 0.05 && p < 0.9 } }
            .map { PartialWatch(it.videoId, it.title, it.authorId.orEmpty(), progress.getValue(it.videoId), it.watched) }
        val recent = entries.filter { it.lengthSeconds > 0 }.take(RECENT)
            .map { RecentWatch(it.videoId, it.title, it.authorId.orEmpty(), it.watched, progress.getValue(it.videoId)) }
        val result = HomeSignals(recommendations, watched, seen, progress, partial, recent, entries.associate { it.videoId to it.title }, entries.take(HISTORY_ITEMS).associate { it.videoId to it.toItem() })
        lock.withLock { signals = result; signalsAt = clock(); lastEntries = entries; lastTakeout = takeoutAll; lastQueries = queries; page = 0; exhausted = false }
        return result
    }

    /** One round of suggestions: the related lists of [seeds] watched videos and the latest of [TakeoutChannels.COUNT] Takeout channels, [round] steps down the lists. */
    private suspend fun batch(entries: List<HistoryEntry>, takeoutAll: List<String>, queries: List<String>, round: Int): List<Recommendation> {
        val seedIds = entries.map { it.videoId }.distinct().drop(round * seeds).take(seeds)
        val titleOf = entries.associate { it.videoId to it.title }
        var searched = 0
        val lists = coroutineScope {
            seedIds.map { id ->
                async {
                    // The server's related list can come back empty (YouTube gives none for many videos): the search for the
                    // watched video's title then stands in for it, still seeded by that video, so it reads "because you watched".
                    val own = fromCache("seed:$id", "related") { related(id) }
                    val found = if (own.isNotEmpty()) own else titleOf[id]?.let(::searchPhrase)?.takeIf { synchronized(this@HomeRecommender) { searched++ < TITLE_SEARCHES } }
                        ?.let { q -> fromCache("seedTitle:$id", "titleSearch") { search(q) }.filter { it.videoId != id } }.orEmpty()
                    found.map { Recommendation(it, Source.RelatedRecent, id) }
                }
            }.awaitAll()
        }
        val takeout = takeoutAll.drop(round * TakeoutChannels.COUNT).take(TakeoutChannels.COUNT)
        val takeoutLists = coroutineScope {
            takeout.map { id -> async { fromCache("channel:$id", "takeoutChannel") { channelLatest(id) }.take(TakeoutChannels.PER_CHANNEL).map { Recommendation(it, Source.TakeoutChannel) } } }.awaitAll()
        }
        // A topic's search has no seed video: it is discovery that the profile's topics, not one watch, asked for.
        val topicLists = coroutineScope {
            queries.drop(round * TOPIC_QUERIES).take(TOPIC_QUERIES).map { q -> async { fromCache("topic:$q", "topicSearch") { search(q) }.take(perSeed).map { Recommendation(it, Source.RelatedRecent) } } }.awaitAll()
        }
        HomeLog.d("round $round: related seeds=${seedIds.size} items=${lists.sumOf { it.size }} empty=${lists.count { it.isEmpty() }}; takeout channels=${takeout.size} items=${takeoutLists.sumOf { it.size }} empty=${takeoutLists.count { it.isEmpty() }}; topics=${topicLists.size} items=${topicLists.sumOf { it.size }}")
        return interleave(takeoutLists + lists.map { it.take(perSeed) } + topicLists)
    }

    /** The first words of a title, enough for the search to find its kin; null when nothing searchable is left. */
    private fun searchPhrase(title: String): String? =
        title.split(Regex("\\s+")).filter { it.isNotBlank() }.take(8).joinToString(" ").takeIf { it.length >= 4 }

    private val moreLock = Mutex()
    private var page = 0
    private var exhausted = false
    private var lastEntries: List<HistoryEntry> = emptyList()
    private var lastTakeout: List<String> = emptyList()
    private var lastQueries: List<String> = emptyList()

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
            val fresh = batch(lastEntries, lastTakeout, lastQueries, round).filter { it.item.videoId !in have && it.item.videoId !in known.seen }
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
    suspend fun topic(token: String): List<VideoItem> = fromCache("topic:$token", "topicChip") { search(token) }

    private suspend fun fromCache(key: String, what: String, fetch: suspend () -> List<VideoItem>): List<VideoItem> {
        lock.withLock { cache[key]?.takeIf { clock() - it.at < ttlMillis }?.let { return it.items } }
        val items = guarded(what) { fetch() }
        // A failed or empty answer is not kept: the next load tries again.
        if (items.isNotEmpty()) lock.withLock { cache[key] = Entry(clock(), items) }
        return items
    }

    private suspend fun <T> guarded(what: String, block: suspend () -> List<T>): List<T> =
        try { block() } catch (e: CancellationException) { throw e } catch (e: Exception) {
            // A source that fails is silent on screen; the log is where it shows (the class and code, never a body).
            HomeLog.d("source failed: $what ${e.javaClass.simpleName}${(e as? it.micheledg.materialious.network.BackendException)?.let { " code=${it.code}" }.orEmpty()}")
            emptyList()
        }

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
        const val SEEDS = 8
        const val TOPIC_QUERIES = 3
        /** At most this many title searches stand in for empty related lists in one round. */
        const val TITLE_SEARCHES = 6
        const val PER_SEED = 10
        const val RECENT = 10
        const val HISTORY_ITEMS = 50
        private const val WATCHED = 0.9
    }
}
