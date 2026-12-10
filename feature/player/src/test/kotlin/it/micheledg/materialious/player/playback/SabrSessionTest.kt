package it.micheledg.materialious.player.playback

import it.micheledg.materialious.sabr.SabrClock
import it.micheledg.materialious.sabr.SabrHttpResponse
import it.micheledg.materialious.sabr.SabrTransport
import it.micheledg.materialious.sabr.TrackType
import java.io.ByteArrayInputStream
import java.io.IOException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/** A clock whose sleeps cost nothing, so the client's retry backoff does not slow a test. */
private object InstantClock : SabrClock {
    override fun nowMs() = System.currentTimeMillis()
    override fun sleep(ms: Long) {}
}

class SabrSessionTest {
    private val server = FakeSabrServer(perRequest = 2)
    private var session: SabrSession? = null

    @After
    fun tearDown() {
        session?.close()
    }

    private fun start(
        transport: SabrTransport = server,
        readaheadMs: Long = 30_000,
        video: it.micheledg.materialious.sabr.SabrFormat? = VIDEO,
    ): SabrSession =
        SabrSession(testConfig(video), transport, testTokens(), readaheadMs = readaheadMs, clock = InstantClock)
            .also { it.start(); session = it }

    private fun waitUntil(what: String, timeoutMs: Long = 5_000, condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (!condition()) {
            if (System.currentTimeMillis() > deadline) fail("timed out waiting for $what")
            Thread.sleep(20)
        }
    }

    @Test
    fun `a reader gets the header, then every segment in order, then the end`() {
        val s = start()
        val epoch = s.openStream(TrackType.AUDIO, s.currentGeneration(), 0)
        assertArrayEquals(fixture("audio-init.mp4"), s.awaitInit(TrackType.AUDIO, epoch))
        for (n in 1..5) {
            val seg = s.awaitSegment(TrackType.AUDIO, epoch)!!
            assertArrayEquals("audio segment $n", fixture("audio-seg$n.m4s"), seg.data)
            assertEquals((n - 1) * SEGMENT_MS, seg.startMs)
        }
        val videoEpoch = s.openStream(TrackType.VIDEO, s.currentGeneration(), 0)
        assertEquals(epoch, videoEpoch)
        assertArrayEquals(fixture("video-init.mp4"), s.awaitInit(TrackType.VIDEO, videoEpoch))
        for (n in 1..5) assertArrayEquals(fixture("video-seg$n.m4s"), s.awaitSegment(TrackType.VIDEO, videoEpoch)!!.data)
        assertNull(s.awaitSegment(TrackType.AUDIO, epoch))
        assertNull(s.awaitSegment(TrackType.VIDEO, videoEpoch))
    }

    @Test
    fun `the pump stops at the readahead and goes on when the playhead moves`() {
        val one = FakeSabrServer(perRequest = 1)
        val s = start(one, readaheadMs = 3_000)
        s.openStream(TrackType.AUDIO, s.currentGeneration(), 0)
        // 1 segment = 2 s per request: two requests reach 4 s, which is past 3 s of readahead.
        waitUntil("two requests") { one.requests.size >= 2 }
        Thread.sleep(600)
        assertEquals(2, one.requests.size)
        s.reportPlayhead(4_000)
        waitUntil("a request after the playhead moved") { one.requests.size >= 3 }
        s.reportPlayhead(7_000)
        waitUntil("the end of the stream") { one.requests.size >= 5 }
    }

    @Test
    fun `a seek drops the queue, asks from the target and keeps the headers`() {
        val s = start()
        val first = s.openStream(TrackType.AUDIO, s.currentGeneration(), 0)
        s.openStream(TrackType.VIDEO, s.currentGeneration(), 0)
        s.awaitInit(TrackType.AUDIO, first)
        s.awaitSegment(TrackType.AUDIO, first)

        val second = s.openStream(TrackType.AUDIO, s.currentGeneration(), 6_000)
        assertNotEquals(first, second)
        assertEquals(second, s.openStream(TrackType.VIDEO, s.currentGeneration(), 6_000))
        try {
            s.awaitSegment(TrackType.AUDIO, first)
            fail("the old epoch must fail")
        } catch (e: EpochSupersededException) {
            // expected
        }
        // Not sent again, and still there for the new reader.
        assertArrayEquals(fixture("audio-init.mp4"), s.awaitInit(TrackType.AUDIO, second))
        val seg = s.awaitSegment(TrackType.AUDIO, second)!!
        assertEquals(6_000, seg.startMs)
        assertArrayEquals(fixture("audio-seg4.m4s"), seg.data)
        val seek = server.requests.last { it.playerTimeMs == 6_000L }
        assertTrue("no buffered ranges after a seek", seek.bufferedEnds.isEmpty())
        assertEquals(1, server.requests.count { it.playerTimeMs == 0L && it.bufferedEnds.isEmpty() })
    }

    @Test
    fun `a repeated seek to the same time after data was consumed starts a new epoch`() {
        val s = start()
        val a = s.openStream(TrackType.AUDIO, s.currentGeneration(), 0)
        s.openStream(TrackType.VIDEO, s.currentGeneration(), 0)
        s.awaitInit(TrackType.AUDIO, a)
        s.awaitSegment(TrackType.AUDIO, a)
        val b = s.openStream(TrackType.AUDIO, s.currentGeneration(), 0)
        assertNotEquals(a, b)
    }

    @Test
    fun `opening again at the same time before anything was consumed rejoins the epoch`() {
        val s = start()
        val a = s.openStream(TrackType.AUDIO, s.currentGeneration(), 0)
        assertEquals(a, s.openStream(TrackType.AUDIO, s.currentGeneration(), 0))
    }

    @Test
    fun `a resumed video makes no epoch at 0 and asks from the start position`() {
        val s = SabrSession(testConfig(), server, testTokens(), startPositionMs = 6_000, clock = InstantClock)
            .also { it.start(); session = it }
        // Media3 opens at 0 to read the header, then at the resume position.
        val first = s.openStream(TrackType.AUDIO, s.currentGeneration(), 0)
        s.openStream(TrackType.VIDEO, s.currentGeneration(), 0)
        assertEquals(first, s.openStream(TrackType.AUDIO, s.currentGeneration(), 6_000))
        assertArrayEquals(fixture("audio-init.mp4"), s.awaitInit(TrackType.AUDIO, first))
        assertEquals(6_000, s.awaitSegment(TrackType.AUDIO, first)!!.startMs)
        assertTrue("no request asked from 0", server.requests.none { it.playerTimeMs == 0L })
    }

    @Test
    fun `switching video asks for the new format and fails the readers of the old one`() {
        val s = start()
        val gen0 = s.currentGeneration()
        val epoch = s.openStream(TrackType.VIDEO, gen0, 0)
        s.awaitInit(TrackType.VIDEO, epoch)

        val gen1 = s.switchVideo(VIDEO_LOW, 4_000)
        assertEquals(gen0 + 1, gen1)
        try {
            s.openStream(TrackType.VIDEO, gen0, 4_000)
            fail("an old reader must not join")
        } catch (e: EpochSupersededException) {
            // expected
        }
        val e1 = s.openStream(TrackType.VIDEO, gen1, 4_000)
        s.openStream(TrackType.AUDIO, gen1, 4_000)
        assertArrayEquals(fixture("video-init.mp4"), s.awaitInit(TrackType.VIDEO, e1))
        assertEquals(4_000, s.awaitSegment(TrackType.VIDEO, e1)!!.startMs)
        assertEquals(VIDEO_LOW.itag, server.requests.last { it.playerTimeMs == 4_000L }.selectedVideoItag)
        // The audio header was not resent and is still served.
        assertArrayEquals(fixture("audio-init.mp4"), s.awaitInit(TrackType.AUDIO, e1))
    }

    @Test
    fun `a request that keeps failing reaches the reader as an IOException`() {
        val failing = SabrTransport { _, _, _ -> SabrHttpResponse(500, "text/plain", ByteArrayInputStream(ByteArray(0))) }
        val s = start(failing)
        val epoch = s.openStream(TrackType.AUDIO, s.currentGeneration(), 0)
        try {
            s.awaitInit(TrackType.AUDIO, epoch)
            fail("expected a failure")
        } catch (e: IOException) {
            assertTrue(e.message!!.contains("SABR playback failed"))
        }
    }

    @Test
    fun `closing the session frees a blocked reader`() {
        val slow = FakeSabrServer().also { it.holdMs = 60_000 }
        val s = start(slow)
        val epoch = s.openStream(TrackType.AUDIO, s.currentGeneration(), 0)
        val error = AtomicReference<Throwable>()
        val done = CountDownLatch(1)
        Thread {
            try {
                s.awaitSegment(TrackType.AUDIO, epoch)
            } catch (t: Throwable) {
                error.set(t)
            }
            done.countDown()
        }.start()
        Thread.sleep(300)
        s.close()
        assertTrue(done.await(5, TimeUnit.SECONDS))
        assertTrue(error.get() is IOException)
    }
}
