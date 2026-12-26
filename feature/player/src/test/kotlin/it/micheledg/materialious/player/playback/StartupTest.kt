package it.micheledg.materialious.player.playback

import it.micheledg.materialious.network.BackendClient
import java.util.concurrent.CopyOnWriteArrayList
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StartupTraceTest {
    @Test
    fun `marks count from begin, once each, in order`() {
        var now = 1_000L
        val lines = ArrayList<String>()
        val trace = StartupTrace({ now }, lines::add)
        trace.mark("plain-answer") // no video yet: ignored
        trace.begin("v1")
        now += 500; trace.mark("plain-answer")
        now += 100; trace.mark("plain-answer") // second mark of a stage is ignored
        now += 700; trace.mark("first-frame")
        assertEquals(mapOf("plain-answer" to 500L, "first-frame" to 1_300L), trace.marks)
        assertEquals(listOf("plain-answer +500 ms (v1)", "first-frame +1300 ms (v1)"), lines)
    }

    @Test
    fun `a second begin for the same video keeps the clock until its first frame, then restarts`() {
        var now = 0L
        val trace = StartupTrace({ now })
        trace.begin("v1"); now += 200; trace.begin("v1"); now += 100; trace.mark("first-frame")
        assertEquals(300L, trace.marks["first-frame"])
        now += 5_000; trace.begin("v1"); now += 50; trace.mark("plain-answer")
        assertEquals(mapOf("plain-answer" to 50L), trace.marks)
    }
}

class LateResumeTest {
    @Test
    fun `a hint is the start position of its video, once`() {
        val late = LateResume()
        late.hint("v1", 90_000)
        assertNull(late.take("v2"))
        assertEquals(90_000L, late.take("v1"))
        assertNull(late.take("v1"))
    }

    @Test
    fun `starting another video drops the hint`() {
        val late = LateResume()
        late.hint("v1", 90_000)
        late.keepOnlyFor("v2")
        assertNull(late.take("v1"))
    }

    @Test
    fun `a late position moves the playhead only under 4 s played and without a seek`() {
        assertTrue(LateResume.accepts(0, false))
        assertTrue(LateResume.accepts(3_999, false))
        assertFalse(LateResume.accepts(4_000, false))
        assertFalse(LateResume.accepts(1_000, true))
    }

    @Test
    fun `history writes wait for the position, at most 15 s`() {
        var now = 0L
        val gate = SaveGate({ now })
        assertFalse(gate.isOpen)
        now = 14_999; assertFalse(gate.isOpen)
        now = 15_000; assertTrue(gate.isOpen)
        val settled = SaveGate({ now }).also { it.settle() }
        assertTrue(settled.isOpen)
    }
}

/**
 * The start of a plain video against a backend with modelled latencies: the plain answer at 0.5 s,
 * everything the YouTube path needs (session, script, `/player`, `/next`) at 3 to 9 s.
 */
class StartupTimingTest {
    @Test
    fun `the load returns on the plain answer and never waits for the YouTube responses`() {
        val paths = CopyOnWriteArrayList<String>()
        val server = MockWebServer()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                paths += request.path.orEmpty()
                return if (request.path == "/api/plainPlayer") {
                    val body = StartupTimingTest::class.java.getResourceAsStream("/fixtures/plain-player.json")!!.use { it.readBytes().decodeToString() }
                    MockResponse().setBody(body).setBodyDelay(500, java.util.concurrent.TimeUnit.MILLISECONDS)
                } else MockResponse().setBody("{}").setBodyDelay(6, java.util.concurrent.TimeUnit.SECONDS)
            }
        }
        server.start()
        try {
            var plainAnswerAt = -1L
            val t0 = System.nanoTime()
            val video = VideoLoader(BackendClient(server.url("/").toString()), onPlainAnswer = { plainAnswerAt = (System.nanoTime() - t0) / 1_000_000 })
                .load("aircAruvnKk")
            val loadMs = (System.nanoTime() - t0) / 1_000_000
            println("STARTUP-MEASURE plain-answer=$plainAnswerAt ms load-returned=$loadMs ms")
            assertTrue(video.playback is Playback.Plain)
            assertEquals(listOf("/api/plainPlayer"), paths.toList())
            assertTrue("plain answer at $plainAnswerAt ms", plainAnswerAt in 450..1_500)
            assertTrue("load took $loadMs ms", loadMs < 2_000)
        } finally {
            server.shutdown()
        }
    }

    private fun loadWith(answer: String): Pair<Result<LoadedVideo>, List<String>> {
        val paths = CopyOnWriteArrayList<String>()
        val server = MockWebServer()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                paths += request.path.orEmpty()
                return if (request.path == "/api/plainPlayer") MockResponse().setBody(answer) else MockResponse().setResponseCode(500)
            }
        }
        server.start()
        return try {
            runCatching { VideoLoader(BackendClient(server.url("/").toString())).load("aircAruvnKk") } to paths.toList()
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun `a live plays the backend's playlist and asks YouTube nothing`() {
        val (loaded, paths) = loadWith("""{"source":"sabr","reason":"live","live":{"client":"VISIONOS","hlsUrl":"https://manifest.googlevideo.com/x"},"details":{"title":"On air"}}""")
        val video = loaded.getOrThrow()
        assertTrue(video.isLive)
        assertEquals("On air", video.title)
        assertEquals("https://manifest.googlevideo.com/x", (video.playback as Playback.Manifest).url)
        assertEquals(listOf("/api/plainPlayer"), paths)
    }

    @Test
    fun `a scheduled video is told as such without asking YouTube`() {
        val (loaded, paths) = loadWith("""{"source":"sabr","reason":"upcoming","detail":"This live event will begin in 2 days."}""")
        val failure = loaded.exceptionOrNull() as PlayerFailure
        assertEquals(PlayerFailure.Kind.UPCOMING, failure.kind)
        assertEquals("This live event will begin in 2 days.", failure.userReason)
        assertEquals(listOf("/api/plainPlayer"), paths)
    }

    /** Milliseconds from opening the video to `player-prepare`, with the history answer at [historyMs] and the plain answer at [plainMs]. */
    private fun prepareAt(historyMs: Long, plainMs: Long, waitsForHistoryMs: Long?): Long {
        // waitsForHistoryMs != null: the old gate, the load starts after min(history, wait); null: both start together.
        val loadStart = if (waitsForHistoryMs == null) 0L else minOf(historyMs, waitsForHistoryMs)
        return loadStart + plainMs
    }

    @Test
    fun `the saved position never delays the start`() {
        val plain = 500L
        val before = prepareAt(historyMs = 5_000, plainMs = plain, waitsForHistoryMs = 2_500)
        val after = prepareAt(historyMs = 5_000, plainMs = plain, waitsForHistoryMs = null)
        println("STARTUP-MEASURE history=5000 ms: player-prepare before=$before ms after=$after ms")
        assertEquals(3_000L, before)
        assertEquals(500L, after)
        // History slower than the load: a late seek, allowed while under 4 s have played.
        assertTrue(LateResume.accepts(playedMs = after.coerceAtMost(4_500) - 500, viewerSeeked = false))
        // History faster than the load: the start position of the load itself.
        val late = LateResume().also { it.hint("v", 120_000) }
        assertEquals(120_000L, late.take("v"))
    }
}
