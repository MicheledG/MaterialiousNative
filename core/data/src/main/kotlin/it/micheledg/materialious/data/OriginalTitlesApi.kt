package it.micheledg.materialious.data

import it.micheledg.materialious.network.BackendException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.withTimeoutOrNull

/**
 * [inner], with the titles its lists carry as their authors wrote them: Invidious asks YouTube in English and gets machine
 * translations of foreign titles. [ask] is the backend's `/api/originalTitles`. A list waits for it a moment at most and is shown
 * as it came when the answer is late or missing; a late answer is kept for the next time. A backend without the route is asked once.
 */
class OriginalTitlesApi(
    private val inner: InvidiousApi,
    private val scope: CoroutineScope,
    private val io: CoroutineDispatcher = Dispatchers.IO,
    private val ask: (videoIds: List<String>) -> Map<String, String>,
) : InvidiousApi by inner {
    /** Titles asked for, least recently used first; empty for a video the backend did not name. */
    private val known = object : LinkedHashMap<String, String>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: Map.Entry<String, String>) = size > KEEP
    }

    @Volatile private var unsupported = false

    private suspend fun titles(ids: List<String>): Map<String, String> {
        val missing = synchronized(known) { ids.distinct().filter { it !in known } }
        if (missing.isNotEmpty() && !unsupported) {
            val asked = missing.chunked(PER_CALL).map { part ->
                scope.async(io) {
                    try {
                        val found = ask(part)
                        // An empty answer is a backend that could not ask YouTube now, not titles that do not exist.
                        if (found.isNotEmpty()) synchronized(known) { part.forEach { known[it] = found[it].orEmpty() } }
                    } catch (e: Exception) {
                        if (e is BackendException && (e.code == 404 || e.code == 405)) unsupported = true
                    }
                }
            }
            withTimeoutOrNull(WAIT_MS) { asked.forEach { it.await() } }
        }
        return synchronized(known) { ids.mapNotNull { id -> known[id]?.takeIf { it.isNotEmpty() }?.let { id to it } }.toMap() }
    }

    private suspend fun named(videos: List<VideoItem>): List<VideoItem> {
        if (videos.isEmpty()) return videos
        val titles = titles(videos.map { it.videoId })
        return videos.map { v -> titles[v.videoId]?.let { v.copy(title = it) } ?: v }
    }

    override suspend fun search(query: String, filters: SearchFilters, page: Int): List<SearchItem> {
        val items = inner.search(query, filters, page)
        val videos = named(items.filterIsInstance<SearchItem.Video>().map { it.video }).iterator()
        return items.map { if (it is SearchItem.Video) SearchItem.Video(videos.next()) else it }
    }

    override suspend fun channelVideos(channelId: String, tab: ChannelTab, sort: ChannelSort, continuation: String?): Paged<VideoItem> =
        inner.channelVideos(channelId, tab, sort, continuation).let { it.copy(items = named(it.items)) }

    override suspend fun video(videoId: String): VideoDetails =
        inner.video(videoId).let { it.copy(recommendedVideos = named(it.recommendedVideos)) }

    override suspend fun popular(): List<VideoItem> = named(inner.popular())

    override suspend fun trending(): List<VideoItem> = named(inner.trending())

    override suspend fun playlist(playlistId: String, page: Int): PlaylistDetails {
        val list = inner.playlist(playlistId, page)
        if (list.videos.isEmpty()) return list
        val titles = titles(list.videos.map { it.videoId })
        return list.copy(videos = list.videos.map { v -> titles[v.videoId]?.let { v.copy(title = it) } ?: v })
    }

    companion object {
        const val WAIT_MS = 2_000L
        const val PER_CALL = 50
        const val KEEP = 3_000
    }
}
