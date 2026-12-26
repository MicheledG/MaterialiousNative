package it.micheledg.materialious.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.IOException
import java.lang.reflect.Proxy

class YoutubeShortsApiTest {
    private val instance = ArrayList<String>()
    private val youtube = ArrayList<String>()

    private fun unused() = Proxy.newProxyInstance(javaClass.classLoader, arrayOf(InvidiousApi::class.java)) { _, m, _ -> error(m.name) } as InvidiousApi

    private fun page(id: String, next: String?) = Paged(listOf(VideoItem(videoId = id)), next)

    private fun api(inner: () -> Paged<VideoItem> = { page("instance", "inv") }, ask: () -> Paged<VideoItem>) = YoutubeShortsApi(
        object : InvidiousApi by unused() {
            override suspend fun channelVideos(channelId: String, tab: ChannelTab, sort: ChannelSort, continuation: String?): Paged<VideoItem> {
                instance += "$tab $continuation"
                return inner()
            }
        },
        Dispatchers.Unconfined,
    ) { _, sort, token -> youtube += "$sort $token"; ask() }

    @Test fun `Shorts come from YouTube, the next pages too`() = runTest {
        val api = api { page("yt", "abc") }
        val first = api.channelVideos("UC1", ChannelTab.Shorts, ChannelSort.Popular, null)
        assertEquals("yt", first.items.single().videoId)
        api.channelVideos("UC1", ChannelTab.Shorts, ChannelSort.Popular, first.next)
        assertEquals(listOf("Popular null", "Popular abc"), youtube)
        assertTrue(instance.isEmpty())
    }

    @Test fun `the other tabs stay with the instance`() = runTest {
        api { error("not asked") }.channelVideos("UC1", ChannelTab.Videos, ChannelSort.Newest, "t")
        assertEquals(listOf("Videos t"), instance)
    }

    @Test fun `the instance answers when YouTube fails or has nothing, and keeps its own pages`() = runTest {
        for (ask in listOf<() -> Paged<VideoItem>>({ throw IOException("no") }, { Paged(emptyList(), null) })) {
            instance.clear()
            val api = api(ask = ask)
            val first = api.channelVideos("UC1", ChannelTab.Shorts, ChannelSort.Newest, null)
            assertEquals("instance", first.items.single().videoId)
            api.channelVideos("UC1", ChannelTab.Shorts, ChannelSort.Newest, first.next)
            assertEquals(listOf("Shorts null", "Shorts inv"), instance)
        }
    }

    @Test fun `a failure is not shown as a channel without Shorts`() = runTest {
        try {
            api({ Paged(emptyList(), null) }) { throw IOException("no") }.channelVideos("UC1", ChannelTab.Shorts, ChannelSort.Newest, null)
            fail()
        } catch (e: IOException) {
            assertEquals("no", e.message)
        }
        assertTrue(api({ Paged(emptyList(), null) }) { Paged(emptyList(), null) }.channelVideos("UC1", ChannelTab.Shorts, ChannelSort.Newest, null).items.isEmpty())
    }
}
