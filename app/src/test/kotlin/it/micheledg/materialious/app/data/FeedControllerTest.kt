package it.micheledg.materialious.app.data

import it.micheledg.materialious.network.BackendException
import it.micheledg.materialious.network.FeedVideo
import it.micheledg.materialious.network.SyncedSettings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class FeedControllerTest {
    private val dispatcher = StandardTestDispatcher()

    @Before fun setUp() = Dispatchers.setMain(dispatcher)
    @After fun tearDown() = Dispatchers.resetMain()

    private fun video(id: String, type: String = "video", length: Int = 600) = FeedVideo(type = type, videoId = id, title = id, lengthSeconds = length)

    @Test
    fun `pages append in order, repeats are dropped and an empty page ends the feed`() = runTest(dispatcher) {
        val pages = mapOf(1 to listOf(video("a"), video("b")), 2 to listOf(video("b"), video("c")), 3 to emptyList())
        val asked = mutableListOf<Int>()
        val c = FeedController(this, { SyncedSettings() }, { FeedSource { n -> asked += n; pages.getValue(n) } }, dispatcher)
        c.refresh(); advanceUntilIdle()
        assertEquals(listOf("a", "b"), c.state.value.videos.map { it.videoId })
        c.loadMore(); advanceUntilIdle()
        assertEquals(listOf("a", "b", "c"), c.state.value.videos.map { it.videoId })
        c.loadMore(); advanceUntilIdle()
        assertTrue(c.state.value.endReached)
        c.loadMore(); advanceUntilIdle()
        assertEquals(listOf(1, 2, 3), asked)
    }

    @Test
    fun `a first page is followed by pages two and three, and the scroll goes on from there`() = runTest(dispatcher) {
        val asked = mutableListOf<Int>()
        var failing = 0
        val c = FeedController(this, { SyncedSettings() }, { FeedSource { n -> asked += n; if (n == failing) throw java.io.IOException("down"); listOf(video("p$n")) } }, dispatcher, pagesAhead = 3)
        c.refresh(); advanceUntilIdle()
        assertEquals(listOf("p1", "p2", "p3"), c.state.value.videos.map { it.videoId })
        assertFalse(c.state.value.loading)
        c.loadMore(); advanceUntilIdle()
        assertEquals(listOf(1, 2, 3, 4), asked)
        // A later page that fails says nothing and is asked for again by the scroll.
        failing = 2; asked.clear()
        c.refresh(); advanceUntilIdle()
        assertEquals(listOf("p1"), c.state.value.videos.map { it.videoId })
        assertEquals(null, c.state.value.error)
        assertFalse(c.state.value.loading)
        failing = 0
        c.loadMore(); advanceUntilIdle()
        assertEquals(listOf(1, 2, 2), asked)
    }

    @Test
    fun `retry asks again for what failed, also after the feed was read to its end`() = runTest(dispatcher) {
        val asked = mutableListOf<Int>()
        var down = false
        val c = FeedController(this, { SyncedSettings() }, { FeedSource { n -> asked += n; if (down) throw java.io.IOException("down"); if (n > 2) emptyList() else listOf(video("p$n")) } }, dispatcher)
        c.refresh(); advanceUntilIdle()
        // A next page that failed is asked for again.
        down = true
        c.loadMore(); advanceUntilIdle()
        down = false
        c.retry(); advanceUntilIdle()
        c.loadMore(); advanceUntilIdle()
        assertTrue(c.state.value.endReached)
        assertEquals(listOf(1, 2, 2, 3), asked)
        // A refresh that failed starts from the first page, though the next page would not be asked for.
        down = true
        c.refresh(); advanceUntilIdle()
        down = false; asked.clear()
        c.retry(); advanceUntilIdle()
        assertEquals(listOf(1), asked)
        assertEquals(null, c.state.value.error)
    }

    @Test
    fun `refresh starts again from page one`() = runTest(dispatcher) {
        var round = 0
        val c = FeedController(this, { SyncedSettings() }, { FeedSource { n -> listOf(video("r$round-p$n")) } }, dispatcher)
        c.refresh(); advanceUntilIdle()
        c.loadMore(); advanceUntilIdle()
        round = 1
        c.refresh(); advanceUntilIdle()
        assertEquals(listOf("r1-p1"), c.state.value.videos.map { it.videoId })
        assertFalse(c.state.value.refreshing)
    }

    @Test
    fun `shorts are hidden when the account says so`() = runTest(dispatcher) {
        val c = FeedController(this, { SyncedSettings(hideShorts = true) }, { FeedSource { listOf(video("a"), video("s", "shortVideo", 30), video("l", "shortVideo", 417)) } }, dispatcher)
        c.refresh(); advanceUntilIdle()
        assertEquals(listOf("a", "l"), c.state.value.videos.map { it.videoId })
    }

    @Test
    fun `a hashtagged short and an untagged short video are told apart`() = runTest(dispatcher) {
        val tagged = FeedVideo(type = "shortVideo", videoId = "t", title = "cat #Shorts", lengthSeconds = 120)
        val plain = FeedVideo(type = "shortVideo", videoId = "p", title = "cat", lengthSeconds = 120)
        val c = FeedController(this, { SyncedSettings(hideShorts = true) }, { FeedSource { listOf(tagged, plain) } }, dispatcher)
        c.refresh(); advanceUntilIdle()
        assertEquals(listOf("p"), c.state.value.videos.map { it.videoId })
    }

    @Test
    fun `no linked account, a refused session and a network failure are told apart`() = runTest(dispatcher) {
        var failure: Exception? = null
        val c = FeedController(this, { SyncedSettings() }, { FeedSource { throw failure!! } }, dispatcher)
        failure = BackendException("403", 403); c.refresh(); advanceUntilIdle()
        assertEquals(FeedError.Unauthorized, c.state.value.error)
        failure = java.io.IOException("down"); c.refresh(); advanceUntilIdle()
        assertEquals(FeedError.Network, c.state.value.error)
        val none = FeedController(this, { SyncedSettings() }, { null }, dispatcher)
        none.refresh(); advanceUntilIdle()
        assertEquals(FeedError.NotLinked, none.state.value.error)
    }

    @Test
    fun `offline, the saved list stays through a pull and a load more, and an unreadable answer does not crash`() = runTest(dispatcher) {
        var failure: Exception? = null
        val c = FeedController(this, { SyncedSettings() }, { FeedSource { failure?.let { e -> throw e }; listOf(video("fresh")) } }, dispatcher)
        c.restore(listOf(video("saved1"), video("saved2")))
        failure = java.net.UnknownHostException("offline")
        c.refresh(); advanceUntilIdle()
        assertEquals(listOf("saved1", "saved2"), c.state.value.videos.map { it.videoId })
        assertEquals(FeedError.Network, c.state.value.error)
        assertFalse(c.state.value.refreshing)
        c.loadMore(); advanceUntilIdle()
        assertEquals(listOf("saved1", "saved2"), c.state.value.videos.map { it.videoId })
        assertFalse(c.state.value.loading)
        failure = kotlinx.serialization.SerializationException("bad json")
        c.refresh(); advanceUntilIdle()
        assertEquals(FeedError.Server, c.state.value.error)
        assertEquals(2, c.state.value.videos.size)
        failure = null
        c.refresh(); advanceUntilIdle()
        assertEquals(listOf("fresh"), c.state.value.videos.map { it.videoId })
    }
}
