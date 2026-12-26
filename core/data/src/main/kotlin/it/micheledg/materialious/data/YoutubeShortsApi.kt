package it.micheledg.materialious.data

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * [inner], with a channel's Shorts asked of YouTube itself: Invidious cannot read the tab any more (every card is a
 * `parse-error`). [youtube] is [InnertubeLists.channelShorts]. The instance is asked when YouTube fails or has nothing;
 * a page's token stays with whoever gave it.
 */
class YoutubeShortsApi(
    private val inner: InvidiousApi,
    private val io: CoroutineDispatcher = Dispatchers.IO,
    private val youtube: (channelId: String, sort: ChannelSort, token: String?) -> Paged<VideoItem>,
) : InvidiousApi by inner {
    override suspend fun channelVideos(channelId: String, tab: ChannelTab, sort: ChannelSort, continuation: String?): Paged<VideoItem> {
        val ours = continuation?.takeIf { it.startsWith(OURS) }?.removePrefix(OURS)
        if (tab != ChannelTab.Shorts || continuation != null && ours == null) return inner.channelVideos(channelId, tab, sort, continuation)
        if (ours != null) return ask(channelId, sort, ours)
        val failure = try {
            val page = ask(channelId, sort, null)
            if (page.items.isNotEmpty()) return page
            null
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            e
        }
        val other = try {
            inner.channelVideos(channelId, tab, sort, null)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            throw failure ?: e
        }
        // Nothing readable from the instance does not make a failure an empty tab.
        if (other.items.isEmpty() && failure != null) throw failure
        return other
    }

    private suspend fun ask(channelId: String, sort: ChannelSort, token: String?): Paged<VideoItem> =
        withContext(io) { youtube(channelId, sort, token) }.let { page -> page.copy(next = page.next?.let { OURS + it }) }

    private companion object {
        const val OURS = "youtube:"
    }
}
