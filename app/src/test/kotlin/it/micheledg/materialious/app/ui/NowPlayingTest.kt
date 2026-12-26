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
import kotlinx.coroutines.CompletableDeferred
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
        override fun jumpTo(videoId: String, positionMs: Long, own: Boolean) { jumps += videoId to positionMs; if (!own) viewerSeeks++ }
        override fun resumeAt(videoId: String, positionMs: Long) = true
        var live = false
        override fun isLive(videoId: String) = live
        override fun flushProgress() = Unit
        override fun restart() { restarts++ }
        var repeating = false
        override fun repeatOne(on: Boolean) { repeating = on }
        override var skips: MediaSkips? = null
        override var playWhenReady = true
        override var viewerSeeks = 0
    }

    private val io = CoroutineScope(Dispatchers.IO)
    private val queue = UserQueue(io, LocalPrefs.temporary(io))
    private val player = FakePlayer()
    private var suggestion: String? = "rel"
    private val list = QueueData("List", listOf("a", "b", "c").map { PlaylistVideo(it, "title $it") })
    private var read: suspend () -> QueueData? = { list }
    private var now = 1_000_000L
    private val progress = mutableListOf<Long>()
    /** The limit each of [progress] was written with. */
    private val limits = mutableListOf<Long>()
    private val asked = mutableListOf<Long>()
    private var elsewhere = CompletableDeferred(0L)
    private var keeps = false
    private var dispatcher: kotlinx.coroutines.CoroutineDispatcher = Dispatchers.Unconfined
    private val playing by lazy { NowPlaying(
        player, queue, CoroutineScope(dispatcher),
        readQueue = { read() }, related = { suggestion?.let { QueueEntry(it, "", "") } }, savedPosition = { 0 },
        details = { null }, keepsPositions = { keeps },
        movedElsewhere = { _, since -> asked += since; elsewhere.await() }, clock = { now },
        newRecorder = { _, _ -> object : WatchRecorder {
            override val hasDetails = true
            override fun known(ref: VideoRef) = Unit
            override fun onProgress(videoId: String, positionMs: Long, durationMs: Long, unlessNewerThan: Long) { progress += positionMs; limits += unlessNewerThan }
            override fun finish() = Unit
        } },
    ).also { it.environment = PlayerEnvironment(backend = BackendClient("http://localhost")) } }

    // The stored queue is read before anything is queued.
    @Before fun settle() = Thread.sleep(300)
    @After fun stop() { playing.dispose(); io.cancel() }

    private fun openList(at: String) { playing.open(at); playing.queue = PlayQueue("pl") }
    private fun v(id: String) = QueuedVideo(id)

    private fun report(at: Long, playWhenReady: Boolean = true) {
        player.playWhenReady = playWhenReady
        playing.onProgress("a", at, 600_000)
    }

    /** Plays "a" to a minute, pauses, and comes back an hour later. */
    private fun leftPaused() {
        keeps = true
        elsewhere = CompletableDeferred()
        playing.open("a")
        report(60_000)
        report(60_000, playWhenReady = false)
        progress.clear()
        limits.clear()
        now += 3_600_000
    }

    @Test fun `playing on after a long pause moves to where another device got, and writes nothing before`() {
        leftPaused()
        report(60_000)
        report(61_000)
        assertEquals(emptyList<Long>(), progress)
        assertEquals(listOf(1_000_000L), asked)
        elsewhere.complete(300_000)
        assertEquals(listOf("a" to 300_000L), player.jumps)
        assertEquals(300_000L, playing.resumedAtMs)
        report(301_000)
        assertEquals(listOf(301_000L), progress)
    }

    @Test fun `a short pause does not ask the history`() {
        keeps = true
        playing.open("a")
        report(60_000)
        now += LONG_PAUSE_MS - 1
        report(60_000)
        assertTrue(asked.isEmpty())
    }

    @Test fun `opening the video already open asks the history`() {
        leftPaused()
        playing.open("a")
        elsewhere.complete(300_000)
        assertEquals(listOf("a" to 300_000L), player.jumps)
    }

    @Test fun `after a link to a time, a long pause still moves to where another device got`() {
        keeps = true
        playing.open("a")
        report(60_000)
        playing.open("a", 300)
        report(300_000, playWhenReady = false)
        now += 3_600_000
        elsewhere = CompletableDeferred(900_000L)
        report(300_000)
        assertEquals(listOf("a" to 300_000L, "a" to 900_000L), player.jumps)
    }

    @Test fun `a live opened again is not moved to where the history has it`() {
        leftPaused()
        player.live = true
        playing.open("a")
        elsewhere.complete(300_000)
        assertTrue(asked.isEmpty())
        assertTrue(player.jumps.isEmpty())
    }

    @Test fun `a seek made meanwhile keeps the viewer's place`() {
        leftPaused()
        report(60_000)
        player.viewerSeeks++
        elsewhere.complete(300_000)
        assertTrue(player.jumps.isEmpty())
        report(90_000)
        // What was held during the read is written too.
        assertEquals(listOf(60_000L, 90_000L), progress)
    }

    @Test fun `a seek made long into the pause keeps the viewer's place`() {
        leftPaused()
        player.viewerSeeks++
        report(90_000, playWhenReady = false)
        report(90_000)
        elsewhere.complete(300_000)
        assertTrue(player.jumps.isEmpty())
    }

    @Test fun `when nobody moved on, the newest position reported meanwhile is written`() {
        leftPaused()
        report(60_000)
        report(70_000)
        elsewhere.complete(0)
        assertEquals(listOf(70_000L), progress)
        assertEquals(listOf(Long.MAX_VALUE), limits)
    }

    @Test fun `a history that cannot be read is not written over, and is asked again`() {
        leftPaused()
        report(60_000)
        elsewhere.completeExceptionally(java.io.IOException("offline"))
        assertEquals(listOf(60_000L), progress)
        assertEquals(listOf(1_000_000L), limits)
        elsewhere = CompletableDeferred(300_000L)
        report(70_000)
        assertEquals(listOf("a" to 300_000L), player.jumps)
        report(301_000)
        assertEquals(Long.MAX_VALUE, limits.last())
    }

    @Test fun `once the viewer has been watching for a while, an unreadable history is not waited for`() {
        leftPaused()
        report(60_000)
        elsewhere.completeExceptionally(java.io.IOException("offline"))
        now += 10_000
        report(70_000)
        assertEquals(2, asked.size)
        assertEquals(1_000_000L, limits.last())
        elsewhere = CompletableDeferred(300_000L)
        now += LOOK_WINDOW_MS
        report(80_000)
        assertEquals(2, asked.size)
        assertTrue(player.jumps.isEmpty())
        assertEquals(Long.MAX_VALUE, limits.last())
    }

    @Test fun `a seek ends the asking and the care for an unread history`() {
        leftPaused()
        report(60_000)
        elsewhere.completeExceptionally(java.io.IOException("offline"))
        player.viewerSeeks++
        report(400_000)
        assertEquals(1, asked.size)
        assertEquals(Long.MAX_VALUE, limits.last())
    }

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    @Test fun `an answer later than the limit moves nothing`() {
        val time = kotlinx.coroutines.test.TestCoroutineScheduler()
        dispatcher = kotlinx.coroutines.test.UnconfinedTestDispatcher(time)
        leftPaused()
        report(60_000)
        time.advanceTimeBy(LOOK_LIMIT_MS + 1)
        elsewhere.complete(300_000)
        assertTrue(player.jumps.isEmpty())
        assertEquals(listOf(60_000L), progress)
        assertEquals(listOf(1_000_000L), limits)
    }

    @Test fun `closing while the history is read saves the last position, leaving a newer row alone`() {
        leftPaused()
        report(60_000)
        report(90_000)
        playing.close()
        assertEquals(listOf(90_000L), progress)
        assertEquals(listOf(1_000_000L), limits)
    }

    @Test fun `another video opened while the history is read saves the last position of the one before`() {
        leftPaused()
        report(60_000)
        report(90_000)
        playing.open("b")
        assertEquals(listOf(90_000L), progress)
        elsewhere.complete(300_000)
        assertTrue(player.jumps.isEmpty())
    }

    @Test fun `a player that failed but is still told to play does not count as playing`() {
        keeps = true
        playing.open("a")
        report(60_000)
        repeat(3) { now += LONG_PAUSE_MS / 2; report(60_000) }
        assertTrue(asked.isEmpty())
        // Played on again, hours later.
        now += 3_600_000
        report(61_000)
        assertEquals(listOf(1_000_000L), asked)
    }

    @Test fun `positions that are not kept are not asked for`() {
        leftPaused()
        keeps = false
        report(60_000)
        playing.open("a")
        assertTrue(asked.isEmpty())
    }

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
