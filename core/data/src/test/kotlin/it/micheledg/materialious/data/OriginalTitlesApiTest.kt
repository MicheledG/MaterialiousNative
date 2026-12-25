package it.micheledg.materialious.data

import it.micheledg.materialious.network.BackendException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test
import java.lang.reflect.Proxy

@OptIn(ExperimentalCoroutinesApi::class)
class OriginalTitlesApiTest {
    private val asked = ArrayList<List<String>>()

    /** An API whose popular list and search answer the given translated titles; nothing else is called. */
    private class Lists(private val videos: List<VideoItem>, private val none: InvidiousApi) : InvidiousApi by none {
        override suspend fun popular() = videos
        override suspend fun search(query: String, filters: SearchFilters, page: Int): List<SearchItem> =
            listOf(SearchItem.Channel(ChannelItem("UC1", "Canale"))) + videos.map { SearchItem.Video(it) }
    }

    private fun unused() = Proxy.newProxyInstance(javaClass.classLoader, arrayOf(InvidiousApi::class.java)) { _, m, _ -> error(m.name) } as InvidiousApi

    private fun TestScope.api(ids: List<String>, ask: (List<String>) -> Map<String, String>) = OriginalTitlesApi(
        Lists(ids.map { VideoItem(videoId = it, title = "translated $it") }, unused()), backgroundScope, StandardTestDispatcher(testScheduler),
    ) { asked += it; ask(it) }

    @Test fun `a list shows the original titles and keeps the others`() = runTest {
        val api = api(listOf("a", "b")) { mapOf("a" to "Uno") }
        assertEquals(listOf("Uno", "translated b"), api.popular().map { it.title })
        assertEquals(listOf("Uno", "translated b"), api.popular().map { it.title })
        assertEquals("a title is asked for once, found or not", listOf(listOf("a", "b")), asked)
    }

    @Test fun `search keeps its order and its other kinds of result`() = runTest {
        val items = api(listOf("a")) { mapOf("a" to "Uno") }.search("q", SearchFilters(), 1)
        assertEquals("Canale", (items[0] as SearchItem.Channel).channel.author)
        assertEquals("Uno", (items[1] as SearchItem.Video).video.title)
    }

    @Test fun `a long list is asked for in parts`() = runTest {
        api((1..70).map { "v$it" }) { part -> part.associateWith { "t" } }.popular()
        assertEquals(listOf(50, 20), asked.map { it.size })
    }

    @Test fun `a backend without the route is asked once`() = runTest {
        val api = api(listOf("a")) { throw BackendException("no route", 404) }
        repeat(2) { assertEquals("translated a", api.popular().single().title) }
        assertEquals(1, asked.size)
    }

    @Test fun `an empty answer or a failure is asked again next time`() = runTest {
        var turn = 0
        val api = api(listOf("a")) { when (turn++) { 0 -> emptyMap(); 1 -> throw BackendException("busy", 500); else -> mapOf("a" to "Uno") } }
        assertEquals(listOf("translated a", "translated a", "Uno"), List(3) { api.popular().single().title })
    }
}
