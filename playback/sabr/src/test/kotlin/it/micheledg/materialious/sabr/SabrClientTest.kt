package it.micheledg.materialious.sabr

import it.micheledg.materialious.sabr.proto.ClientInfo
import it.micheledg.materialious.sabr.proto.MediaHeader
import it.micheledg.materialious.sabr.proto.ProtoField
import it.micheledg.materialious.sabr.proto.ProtoWriter
import it.micheledg.materialious.sabr.proto.UmpPartId
import it.micheledg.materialious.sabr.proto.readFields
import it.micheledg.materialious.sabr.ump.UmpWriter
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

private class FakeClock : SabrClock {
    var now = 1_000_000L
    val sleeps = ArrayList<Long>()
    override fun nowMs() = now
    override fun sleep(ms: Long) {
        sleeps += ms
        now += ms
    }
}

/** A scripted googlevideo: each request gets the next canned answer, and is kept for inspection. */
private class ScriptedTransport(private val clock: FakeClock) : SabrTransport {
    class Req(val url: String, val body: ByteArray, val headers: Map<String, String>)

    val requests = ArrayList<Req>()
    val answers = ArrayDeque<(Int) -> SabrHttpResponse>()

    override fun post(url: String, body: ByteArray, headers: Map<String, String>): SabrHttpResponse {
        requests += Req(url, body, headers)
        clock.now += 50
        val answer = answers.removeFirstOrNull() ?: error("no scripted answer for request ${requests.size - 1}")
        return answer(requests.size - 1)
    }
}

private fun ump(vararg parts: Pair<Int, ByteArray>): ByteArray {
    val out = ByteArrayOutputStream()
    parts.forEach { (t, d) -> UmpWriter.part(out, t, d) }
    return out.toByteArray()
}

private fun ok(body: ByteArray, contentType: String = "application/vnd.yt-ump") =
    { _: Int -> SabrHttpResponse(200, contentType, ByteArrayInputStream(body)) }

private fun http(code: Int) = { _: Int -> SabrHttpResponse(code, "text/plain", ByteArrayInputStream(ByteArray(0))) }

private const val VIDEO_ID = "dQw4w9WgXcQ"
private const val LMT = 1757340302000000L

private fun formatId(itag: Int) = ProtoWriter().apply { int(1, itag); int(2, LMT) }.toByteArray()

private fun initMeta(itag: Int, mime: String, endSeg: Long, endMs: Long) = UmpPartId.FORMAT_INITIALIZATION_METADATA to ProtoWriter().apply {
    string(1, VIDEO_ID)
    bytes(2, formatId(itag))
    int(3, endMs)
    int(4, endSeg)
    string(5, mime)
    int(9, endMs)
    int(10, 1000)
}.toByteArray()

private fun header(id: Int, itag: Int, seg: Int, startMs: Long, durMs: Long, length: Long, init: Boolean = false) =
    UmpPartId.MEDIA_HEADER to ProtoWriter().apply {
        int(1, id)
        string(2, VIDEO_ID)
        int(3, itag)
        if (init) bool(8, true) else int(9, seg)
        int(11, startMs)
        int(12, durMs)
        bytes(13, formatId(itag))
        int(14, length)
    }.toByteArray()

private fun media(id: Int, data: ByteArray) = UmpPartId.MEDIA to (byteArrayOf(id.toByte()) + data)
private fun end(id: Int) = UmpPartId.MEDIA_END to byteArrayOf(id.toByte())
private fun status(s: Int, maxRetries: Int = 5) = UmpPartId.STREAM_PROTECTION_STATUS to ProtoWriter().apply { int(1, s); int(2, maxRetries) }.toByteArray()
private fun policy(backoff: Int = 0, cookie: ByteArray? = null) = UmpPartId.NEXT_REQUEST_POLICY to ProtoWriter().apply {
    int(4, backoff)
    if (cookie != null) bytes(7, cookie)
}.toByteArray()
private fun redirect(url: String) = UmpPartId.SABR_REDIRECT to ProtoWriter().apply { string(1, url) }.toByteArray()
private fun sabrError(type: String, code: Int = 1) = UmpPartId.SABR_ERROR to ProtoWriter().apply { string(1, type); int(2, code) }.toByteArray()

class SabrClientTest {
    private val clock = FakeClock()
    private val transport = ScriptedTransport(clock)
    private val audio = SabrFormat(140, LMT, null, "audio/mp4; codecs=\"mp4a.40.2\"", 128_000, 128_000, 0, 0, 0, 2, null, 20_000, false, false, true)
    private val video = SabrFormat(136, LMT, null, "video/mp4; codecs=\"avc1.4d401f\"", 1_000_000, 900_000, 1280, 720, 30, 0, null, 20_000, false, false, true)
    private val streamUrl = "https://rr2---sn-abc.googlevideo.com/videoplayback?sabr=1&expire=${(clock.now / 1000) + 21600}&sparams=expire,sabr&sig=S"
    private val delivered = ArrayList<Triple<TrackType, MediaHeader, ByteArray>>()
    private val mints = ArrayList<Boolean>()

    private fun tokens() = PoTokenSession(
        VIDEO_ID,
        { _, force -> mints += force; java.util.Base64.getEncoder().encodeToString(byteArrayOf(1, 2, 3, mints.size.toByte())) },
        clock = clock,
        refreshCooldownMs = 15_000,
    )

    private fun client(
        tokens: PoTokenSession = tokens(),
        reloader: PlayerReloader? = null,
        listener: SabrListener = object : SabrListener {},
        configure: (SabrConfig) -> SabrConfig = { it },
    ) = SabrClient(
        configure(
            SabrConfig(
                videoId = VIDEO_ID,
                serverAbrStreamingUrl = streamUrl,
                ustreamerConfig = byteArrayOf(9, 9),
                clientInfo = ClientInfo(1, "2.20261206.00.00"),
                audio = audio,
                video = video,
                stallDetectionMs = 30_000,
                maxRetries = 3,
            ),
        ),
        transport, tokens, SegmentSink { t, h, _, _, d -> delivered += Triple(t, h, d) }, reloader, listener, clock,
    )

    /** The first full answer: init segments for both tracks and the first 10 s of each. */
    private fun firstAnswer() = ump(
        status(1), policy(0, byteArrayOf(5, 5)),
        initMeta(140, "audio/mp4; codecs=\"mp4a.40.2\"", 4, 20_000),
        initMeta(136, "video/mp4; codecs=\"avc1.4d401f\"", 4, 20_000),
        header(1, 140, 0, 0, 0, 4, init = true), media(1, byteArrayOf(1, 1, 1, 1)), end(1),
        header(2, 136, 0, 0, 0, 4, init = true), media(2, byteArrayOf(2, 2, 2, 2)), end(2),
        header(3, 140, 1, 0, 5000, 6), media(3, byteArrayOf(1, 2, 3)), media(3, byteArrayOf(4, 5, 6)), end(3),
        header(4, 140, 2, 5000, 5000, 3), media(4, byteArrayOf(7, 8, 9)), end(4),
        header(5, 136, 1, 0, 5000, 3), media(5, byteArrayOf(3, 3, 3)), end(5),
        header(6, 136, 2, 5000, 5000, 3), media(6, byteArrayOf(4, 4, 4)), end(6),
    )

    private fun fields(body: ByteArray): List<ProtoField> = readFields(body)
    private fun streamerContext(body: ByteArray) = readFields(fields(body).first { it.number == 19 }.asBytes())

    @Test
    fun `a first answer yields both tracks' init and segments in order and moves the playhead`() {
        transport.answers += ok(firstAnswer())
        val c = client()
        val s = c.step()

        assertEquals(listOf(200), listOf(s.httpStatus))
        assertEquals(listOf(1), s.protectionStatuses)
        assertEquals(4, s.segments)
        assertEquals(10_000, s.bufferedMs)
        assertEquals(10_000, s.playerTimeMs)
        // 2 init segments + 4 media segments, with the multi-part one stitched together.
        assertEquals(6, delivered.size)
        assertArrayEquals(byteArrayOf(1, 2, 3, 4, 5, 6), delivered.first { it.second.headerId == 3 }.third)
        assertEquals(setOf(TrackType.AUDIO, TrackType.VIDEO), delivered.map { it.first }.toSet())
        assertFalse(c.endOfStream)
    }

    @Test
    fun `the second request reports what is buffered, the cookie and the initialized formats`() {
        transport.answers += ok(firstAnswer())
        transport.answers += ok(ump(status(1)))
        val c = client()
        c.step()
        c.step()

        val first = transport.requests[0]
        val second = transport.requests[1]
        assertEquals("application/x-protobuf", first.headers["content-type"])
        assertEquals("application/vnd.yt-ump", first.headers["accept"])
        assertEquals("0", SabrUrl.param(first.url, "rn"))
        assertEquals("1", SabrUrl.param(second.url, "rn"))
        assertEquals("expire,sabr", SabrUrl.param(second.url, "sparams"))

        val top = fields(second.body)
        assertEquals(2, top.count { it.number == 3 }) // one buffered range per track
        assertEquals(2, top.count { it.number == 2 }) // both formats initialized
        val ranges = top.filter { it.number == 3 }.map { readFields(it.asBytes()) }
        ranges.forEach { r ->
            assertEquals(10_000, r.first { it.number == 3 }.asLong())
            assertEquals(1, r.first { it.number == 4 }.asInt())
            assertEquals(2, r.first { it.number == 5 }.asInt())
        }
        val ctx = streamerContext(second.body)
        assertArrayEquals(byteArrayOf(5, 5), ctx.first { it.number == 3 }.asBytes())
        val abr = readFields(top.first { it.number == 1 }.asBytes())
        assertEquals(10_000, abr.first { it.number == 28 }.asLong()) // playerTimeMs
        // The first request has no buffered ranges and no init ids.
        assertEquals(0, fields(first.body).count { it.number == 3 || it.number == 2 })
    }

    @Test
    fun `a seek forgets the buffered ranges, keeps the session and asks from the target`() {
        transport.answers += ok(firstAnswer())
        transport.answers += ok(ump(status(1)))
        val c = client()
        c.step()
        c.seekTo(120_000)
        assertEquals(0, c.bufferedMs)
        c.step()

        val top = fields(transport.requests[1].body)
        assertEquals(0, top.count { it.number == 3 }) // nothing buffered after the seek
        assertEquals(2, top.count { it.number == 2 }) // formats stay initialized: no new init segments
        val abr = readFields(top.first { it.number == 1 }.asBytes())
        assertEquals(120_000, abr.first { it.number == 28 }.asLong())
        val ctx = streamerContext(transport.requests[1].body)
        assertArrayEquals(byteArrayOf(5, 5), ctx.first { it.number == 3 }.asBytes()) // cookie kept
        assertFalse(c.endOfStream)
    }

    @Test
    fun `switching video asks for the new format and drops the old one's ranges`() {
        transport.answers += ok(firstAnswer())
        transport.answers += ok(ump(status(1)))
        val c = client()
        c.step()
        val low = SabrFormat(135, LMT, null, "video/mp4; codecs=\"avc1.4d401e\"", 500_000, 450_000, 854, 480, 30, 0, null, 20_000, false, false, true)
        c.switchVideo(low, 5_000)
        c.step()

        val top = fields(transport.requests[1].body)
        val selectedVideo = top.filter { it.number == 17 }.map { readFields(it.asBytes()).first { f -> f.number == 1 }.asInt() }
        assertEquals(listOf(135), selectedVideo)
        val ranges = top.filter { it.number == 3 }.map { readFields(it.asBytes()) }
        assertEquals(0, ranges.size)
        // Only the audio format is still initialized.
        assertEquals(1, top.count { it.number == 2 })
    }

    @Test
    fun `an abort cuts the response short without a retry`() {
        transport.answers += ok(firstAnswer())
        val c = client()
        c.abortRequested = true
        try {
            c.step()
            fail("expected an abort")
        } catch (e: SabrException) {
            assertFalse(e.retryable)
        }
        assertEquals(1, transport.requests.size)
        c.seekTo(0)
        assertFalse(c.abortRequested)
    }

    @Test
    fun `the next-request backoff is waited out before the next request`() {
        transport.answers += ok(ump(status(1), policy(backoff = 1800)))
        transport.answers += ok(ump(status(1)))
        val c = client()
        c.step()
        c.step()
        assertTrue(clock.sleeps.contains(1800L))
    }

    @Test
    fun `a redirect changes the address for the following requests`() {
        transport.answers += ok(ump(status(1), redirect("https://rr9---sn-new.googlevideo.com/videoplayback?sabr=1&sparams=a&sig=Z")))
        transport.answers += ok(ump(status(1)))
        val c = client()
        val first = c.step()
        c.step()
        assertEquals("https://rr9---sn-new.googlevideo.com/videoplayback?sabr=1&sparams=a&sig=Z", first.redirectedTo)
        assertTrue(transport.requests[1].url.startsWith("https://rr9---sn-new.googlevideo.com/videoplayback?sabr=1&sparams=a&sig=Z&rn=1"))
    }

    @Test
    fun `a retryable SABR error is retried with growing waits, then succeeds`() {
        transport.answers += ok(ump(sabrError("sabr.something_transient")))
        transport.answers += ok(ump(sabrError("sabr.something_transient")))
        transport.answers += ok(ump(status(1)))
        val retries = ArrayList<Long>()
        val c = client(listener = object : SabrListener {
            override fun onRetry(attempt: Int, error: Throwable, waitMs: Long) {
                retries += waitMs
            }
        })
        c.step()
        assertEquals(listOf(500L, 1000L), retries)
        assertEquals(3, transport.requests.size)
    }

    @Test
    fun `the enforcement error is fatal and is not retried`() {
        transport.answers += ok(ump(status(2), sabrError("sabr.media_serving_enforcement_id_error", 3)))
        val c = client()
        try {
            c.step()
            fail("expected a failure")
        } catch (e: SabrException) {
            assertTrue(e.message!!.contains("sabr.media_serving_enforcement_id_error"))
            assertFalse(e.retryable)
        }
        assertEquals(1, transport.requests.size)
    }

    @Test
    fun `retries run out after the configured count`() {
        repeat(5) { transport.answers += http(503) }
        val c = client()
        try {
            c.step()
            fail("expected a failure")
        } catch (e: SabrException) {
            assertTrue(e.message!!.contains("503"))
        }
        assertEquals(4, transport.requests.size) // the first try and three retries
    }

    @Test
    fun `an answer that is not UMP is retried`() {
        transport.answers += ok(ByteArray(3), contentType = "text/html")
        transport.answers += ok(ump(status(1)))
        client().step()
        assertEquals(2, transport.requests.size)
    }

    @Test
    fun `a network failure moves to the next fallback host before retrying`() {
        val withFallback = "https://rr3---sn-aaa.googlevideo.com/videoplayback?fvip=3&mn=sn-aaa,sn-bbb&sabr=1&sparams=sabr&sig=S"
        transport.answers += { throw IOException("connection reset") }
        transport.answers += ok(ump(status(1)))
        client(configure = { it.copy(serverAbrStreamingUrl = withFallback) }).step()
        assertTrue(transport.requests[0].url.contains("sn-aaa"))
        assertTrue(transport.requests[1].url.startsWith("https://rr3---sn-bbb.googlevideo.com/"))
    }

    @Test
    fun `a status of pending mints once, a rejection mints again after the cooldown`() {
        transport.answers += ok(ump(status(2)))
        transport.answers += ok(ump(status(2)))
        transport.answers += ok(ump(status(3)))
        val t = tokens()
        val c = client(t)
        c.step()
        // One initial mint for the first request, one refresh for the pending status.
        assertEquals(listOf(false, true), mints)
        c.step()
        // Pending again on the same token generation: no further mint.
        assertEquals(2, mints.size)
        clock.now += 20_000
        c.step()
        assertEquals(3, mints.size)
        assertEquals(1, t.diagnostics.firstStatusAtMs.keys.count { it == 3 })
    }

    @Test
    fun `the token a request carries is the current one`() {
        transport.answers += ok(ump(status(3)))
        transport.answers += ok(ump(status(1)))
        val c = client()
        c.step()
        c.step()
        fun token(i: Int) = streamerContext(transport.requests[i].body).first { it.number == 2 }.asBytes()
        assertArrayEquals(byteArrayOf(1, 2, 3, 1), token(0))
        assertArrayEquals(byteArrayOf(1, 2, 3, 2), token(1))
    }

    @Test
    fun `rejection past the server's retry limit stops the session`() {
        repeat(3) { transport.answers += ok(ump(status(3, maxRetries = 2))) }
        val c = client()
        c.step()
        clock.now += 20_000
        c.step()
        clock.now += 20_000
        try {
            c.step()
            fail("expected a failure")
        } catch (e: SabrException) {
            assertTrue(e.message!!.contains("rejected"))
            assertFalse(e.retryable)
        }
    }

    @Test
    fun `a segment shorter than its header says is dropped`() {
        transport.answers += ok(
            ump(
                initMeta(140, "audio/mp4; codecs=\"mp4a.40.2\"", 4, 20_000),
                initMeta(136, "video/mp4; codecs=\"avc1.4d401f\"", 4, 20_000),
                header(3, 140, 1, 0, 5000, 6), media(3, byteArrayOf(1, 2, 3)), end(3),
            ),
        )
        val s = client().step()
        assertEquals(0, s.segments)
        assertTrue(delivered.isEmpty())
    }

    @Test
    fun `the last segment of both tracks ends the stream`() {
        transport.answers += ok(
            ump(
                initMeta(140, "audio/mp4; codecs=\"mp4a.40.2\"", 2, 10_000),
                initMeta(136, "video/mp4; codecs=\"avc1.4d401f\"", 2, 10_000),
                header(1, 140, 1, 0, 5000, 1), media(1, byteArrayOf(1)), end(1),
                header(2, 140, 2, 5000, 5000, 1), media(2, byteArrayOf(1)), end(2),
                header(3, 136, 1, 0, 5000, 1), media(3, byteArrayOf(1)), end(3),
                header(4, 136, 2, 5000, 5000, 1), media(4, byteArrayOf(1)), end(4),
            ),
        )
        val c = client()
        c.step()
        assertTrue(c.endOfStream)
        assertTrue(c.finished)
    }

    @Test
    fun `an expired address answered with 403 is reloaded`() {
        val expired = streamUrl.replace(Regex("expire=\\d+"), "expire=${clock.now / 1000 - 10}")
        transport.answers += http(403)
        transport.answers += ok(ump(status(1)))
        var reloads = 0
        val reloader = PlayerReloader {
            reloads++
            ReloadedPlayback("https://rr2---sn-abc.googlevideo.com/videoplayback?sabr=1&expire=${clock.now / 1000 + 3600}&sparams=sabr&sig=N", byteArrayOf(7))
        }
        client(reloader = reloader, configure = { it.copy(serverAbrStreamingUrl = expired) }).step()
        assertEquals(1, reloads)
        assertTrue(transport.requests[1].url.contains("sig=N"))
        assertEquals(listOf(false, true), mints) // the token is minted again with the reload
    }

    @Test
    fun `without progress the stall detector gives up after three windows`() {
        repeat(10) { transport.answers += ok(ump(status(1))) }
        val c = client()
        try {
            repeat(10) {
                c.step()
                clock.now += 31_000
            }
            fail("expected a stall")
        } catch (e: SabrException) {
            assertTrue(e.message!!.contains("stalled"))
        }
    }

    @Test
    fun `a player response with no streams is asked for again, a bot check is not`() {
        var calls = 0
        val noStreams = PlayerResponse.parse("""{"playabilityStatus":{"status":"OK"},"streamingData":{}}""")
        val good = PlayerResponse.parse(
            """{"playabilityStatus":{"status":"OK"},"streamingData":{"serverAbrStreamingUrl":"https://x","adaptiveFormats":[{"itag":140,"mimeType":"audio/mp4; codecs=\"mp4a.40.2\""}]}}""",
        )
        val got = PlayerResponse.fetchWithRetry(clock = clock) { if (++calls < 3) noStreams else good }
        assertEquals(3, calls)
        assertTrue(got.isUsable)

        calls = 0
        val bot = PlayerResponse.parse("""{"playabilityStatus":{"status":"LOGIN_REQUIRED","reason":"Sign in to confirm you are not a bot"}}""")
        val answer = PlayerResponse.fetchWithRetry(clock = clock) { calls++; bot }
        assertEquals(1, calls)
        assertEquals("LOGIN_REQUIRED", answer.playabilityStatus)
        assertNull(answer.serverAbrStreamingUrl)
    }
}
