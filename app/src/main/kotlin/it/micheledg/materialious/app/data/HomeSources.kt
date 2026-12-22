package it.micheledg.materialious.app.data

import it.micheledg.materialious.data.ChannelSort
import it.micheledg.materialious.data.ChannelTab
import it.micheledg.materialious.data.InnertubeLists
import it.micheledg.materialious.data.InvidiousApi
import it.micheledg.materialious.data.SearchFilters
import it.micheledg.materialious.data.SearchItem
import it.micheledg.materialious.data.SearchType
import it.micheledg.materialious.data.VideoItem
import it.micheledg.materialious.network.BackendException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * The lists Home is made from. They come from YouTube's own answers ([InnertubeLists]), the way the TV's YouTube.js
 * gets them; Invidious answers instead only when YouTube's call fails or comes back empty, because its scraper often
 * has no related list for a video. A line under the `HomeFeed` log tag says which one answered.
 *
 * The related list of a seed is the exception: it comes from the watch page's `/next` alone. The instance's answer for a
 * video resolves its streams (a `/player` call), which Home must never spend on each seed.
 */
class HomeSources(
    private val youtube: InnertubeLists,
    private val invidious: InvidiousApi,
    private val io: CoroutineDispatcher = Dispatchers.IO,
) {
    suspend fun related(videoId: String): List<VideoItem> = withContext(io) { youtube.related(videoId) }

    suspend fun search(query: String): List<VideoItem> =
        firstFilled("search", { youtube.search(query) }) {
            invidious.search(query, SearchFilters(type = SearchType.Video), 1).filterIsInstance<SearchItem.Video>().map { it.video }
        }

    suspend fun channelLatest(channelId: String): List<VideoItem> =
        firstFilled("channel", { youtube.channelVideos(channelId) }) { invidious.channelVideos(channelId, ChannelTab.Videos, ChannelSort.Newest, null).items }

    suspend fun channelShorts(channelId: String): List<VideoItem> =
        firstFilled("shorts", { youtube.channelShorts(channelId) }) { invidious.channelVideos(channelId, ChannelTab.Shorts, ChannelSort.Newest, null).items }

    private suspend fun firstFilled(what: String, primary: () -> List<VideoItem>, fallback: suspend () -> List<VideoItem>): List<VideoItem> {
        val own = try {
            withContext(io) { primary() }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            HomeLog.d("youtube $what failed: ${e.javaClass.simpleName}${(e as? BackendException)?.let { " code=${it.code}" }.orEmpty()}")
            null
        }
        if (!own.isNullOrEmpty()) return own
        if (own != null) HomeLog.d("youtube $what answered nothing, asking the instance")
        return fallback()
    }
}
