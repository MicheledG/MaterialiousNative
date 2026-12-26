package it.micheledg.materialious.app.ui

import it.micheledg.materialious.app.data.LocalPrefs
import it.micheledg.materialious.app.data.QueuedVideo
import it.micheledg.materialious.app.data.UserQueue
import it.micheledg.materialious.data.PlaylistVideo
import it.micheledg.materialious.data.VideoRef
import it.micheledg.materialious.network.BackendClient
import it.micheledg.materialious.player.MediaSkips
import it.micheledg.materialious.player.PlayerEnvironment
import it.micheledg.materialious.player.QueueEntry
import it.micheledg.materialious.player.playback.SaveGate
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** What plays next, with no screen composed: the lock screen, picture in picture and a stopped app. */
class NowPlayingTest {
    private class FakePlayer : PlayerPort {
        val played = mutableListOf<String>()
        val jumps = mutableListOf<Pair<String, Long>>()
        var restarts = 0
        override fun play(environment: PlayerEnvironment, videoId: String, startPositionMs: Long) { played += videoId }
        override fun jumpTo(videoId: String, positionMs: Long) { jumps += videoId to positionMs }
        override fun resumeAt(videoId: String, positionMs: Long) = true
        override fun flushProgress() = Unit
        override fun restart() { restarts++ }
        var repeating = false
        override fun repeatOne(on: Boolean) { repeating = on }
        override var skips: MediaSkips? = null
    }

    private val io = CoroutineScope(Dispatchers.IO)
    private val queue = UserQueue(io, LocalPrefs.temporary(io))
    private val player = FakePlayer()
    private var suggestion: String? = "rel"
    private val list = QueueData("List", listOf("a", "b", "c").map { PlaylistVideo(it, "title $it") })
    private var read: suspend () -> QueueData? = { list }
    private val playing = NowPlaying(
        player, queue, CoroutineScope(Dispatchers.Unconfined),
        readQueue = { read() }, related = { suggestion?.let { QueueEntry(it, "", "") } }, savedPosition = { 0 },
        details = { null }, keepsPositions = { false },
        newRecorder = { _, _ -> object : WatchRecorder {
            override val hasDetails = true
            override fun known(ref: VideoRef) = Unit
            override fun onProgress(videoId: String, positionMs: Long, durationMs: Long) = Unit
            override fun finish() = Unit
        } },
    ).also { it.environment = PlayerEnvironment(backend = BackendClient("http://localhost")) }

    // The stored queue is read before anything is queued.
    @Before fun settle() = Thread.sleep(300)
    @After fun stop() { playing.dispose(); io.cancel() }

    private fun openList(at: String) { playing.open(at); playing.queue = PlayQueue("pl") }
    private fun v(id: String) = QueuedVideo(id)

    @Test fun `the first video is left to the screen, every one after it is loaded at once`() {
        openList("a")
        assertEquals(emptyList<String>(), player.played)
        playing.next()
        assertEquals(listOf("b"), player.played)
        assertEquals("b", playing.target?.videoId)
    }

    @Test fun `each press on next is one video of the queue, none is thrown away`() {
        playing.open("x")
        listOf("q1", "q2", "q3").forEach { queue.add(v(it)) }
        val skips = player.skips!!
        skips.next(); skips.next()
        assertEquals(listOf("q1", "q2"), player.played)
        assertEquals(listOf("q3"), queue.items.value.map { it.videoId })
    }

    @Test fun `a playlist goes on where it was after a video queued by hand`() {
        openList("a")
        queue.playNext(v("zzz"))
        playing.next()
        assertEquals("zzz", playing.target?.videoId)
        assertTrue(playing.playsOn())
        playing.next()
        assertEquals("b", playing.target?.videoId)
        assertEquals("pl", playing.queue?.playlistId)
    }

    @Test fun `previous on a queued video goes back into the playlist`() {
        openList("b")
        queue.playNext(v("zzz"))
        playing.next()
        player.skips!!.previous()
        assertEquals("b", playing.target?.videoId)
        player.skips!!.previous()
        assertEquals("a", playing.target?.videoId)
        player.skips!!.previous()
        assertEquals(1, player.restarts)
    }

    @Test fun `with nothing chosen the suggestion follows and the playlist is over`() {
        openList("c")
        assertFalse(playing.playsOn())
        playing.next()
        assertEquals(listOf("rel"), player.played)
        assertNull(playing.queue)
    }

    @Test fun `a link with a time to the open video jumps there`() {
        playing.open("a")
        playing.open("a", 300)
        assertEquals(listOf("a" to 300_000L), player.jumps)
        assertEquals(emptyList<String>(), player.played)
    }

    @Test fun `repeat one holds for the playlist's videos only, with no screen to set it`() {
        openList("a")
        playing.cycleRepeat()
        playing.cycleRepeat()
        assertEquals(it.micheledg.materialious.player.QueueRepeat.One, playing.queue?.repeat)
        queue.playNext(v("zzz"))
        player.repeating = true
        playing.next()
        assertFalse(player.repeating)
        player.skips!!.previous()
        assertEquals("a", playing.target?.videoId)
        assertTrue(player.repeating)
    }

    @Test fun `the open video's words are kept for who sends it elsewhere`() {
        playing.open("a")
        playing.known(VideoRef("a", "Title", "Channel", "c", "", 10, 0))
        assertEquals("Title", playing.openDetails?.title)
        playing.open("b")
        assertNull(playing.openDetails)
    }

    @Test fun `a closed player takes no more skips`() {
        playing.open("a")
        playing.close()
        assertNull(player.skips)
        assertNull(playing.target)
        playing.next()
        assertEquals(emptyList<String>(), player.played)
    }

    @Test fun `next waits for a list still being read instead of leaving it`() {
        val answer = kotlinx.coroutines.CompletableDeferred<QueueData?>()
        read = { answer.await() }
        openList("a")
        playing.next()
        assertEquals(emptyList<String>(), player.played)
        answer.complete(list)
        assertEquals(listOf("b"), player.played)
        assertEquals("pl", playing.queue?.playlistId)
    }

    @Test fun `a list that could not be read is asked for again`() {
        var asked = 0
        read = { if (asked++ == 0) null else list }
        openList("a")
        playing.next()
        val until = System.currentTimeMillis() + 5_000
        while (player.played.isEmpty() && System.currentTimeMillis() < until) Thread.sleep(50)
        assertEquals(listOf("b"), player.played)
    }

    @Test fun `the video on screen queued behind itself plays again`() {
        playing.open("x")
        queue.add(v("x"))
        playing.next()
        assertEquals(1, player.restarts)
        assertEquals("x", playing.target?.videoId)
        assertTrue(queue.items.value.isEmpty())
    }
}
