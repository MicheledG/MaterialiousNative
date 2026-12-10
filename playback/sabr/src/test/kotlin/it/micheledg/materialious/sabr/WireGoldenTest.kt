package it.micheledg.materialious.sabr

import it.micheledg.materialious.sabr.proto.AudioFormatCapability
import it.micheledg.materialious.sabr.proto.BufferedRange
import it.micheledg.materialious.sabr.proto.ClientAbrState
import it.micheledg.materialious.sabr.proto.ClientInfo
import it.micheledg.materialious.sabr.proto.FormatId
import it.micheledg.materialious.sabr.proto.FormatInitializationMetadata
import it.micheledg.materialious.sabr.proto.MediaCapabilities
import it.micheledg.materialious.sabr.proto.MediaHeader
import it.micheledg.materialious.sabr.proto.NextRequestPolicy
import it.micheledg.materialious.sabr.proto.ReloadPlaybackContext
import it.micheledg.materialious.sabr.proto.SabrContext
import it.micheledg.materialious.sabr.proto.SabrContextSendingPolicy
import it.micheledg.materialious.sabr.proto.SabrContextUpdate
import it.micheledg.materialious.sabr.proto.SabrError
import it.micheledg.materialious.sabr.proto.SabrRedirect
import it.micheledg.materialious.sabr.proto.SabrSeek
import it.micheledg.materialious.sabr.proto.StreamProtectionStatus
import it.micheledg.materialious.sabr.proto.StreamerContext
import it.micheledg.materialious.sabr.proto.TimeRange
import it.micheledg.materialious.sabr.proto.VideoFormatCapability
import it.micheledg.materialious.sabr.proto.VideoPlaybackAbrRequest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The wire format against LuanRT's `googlevideo` as reference: the fixtures under
 * `src/test/resources/golden` were produced by its generated encoders
 * (`tools/sabr-probe/support/golden.mjs`), so equal bytes mean equal field numbers and order.
 */
class WireGoldenTest {
    private fun resource(name: String): String =
        javaClass.getResourceAsStream("/golden/$name")!!.readBytes().toString(Charsets.UTF_8).trim()

    private fun hex(text: String): ByteArray = ByteArray(text.length / 2) { text.substring(it * 2, it * 2 + 2).toInt(16).toByte() }

    private val lmt = 1757340302000000L
    private val caps = MediaCapabilities(
        video = listOf(VideoFormatCapability(2, 720, 1280, 30, 1_500_000, false)),
        audio = listOf(AudioFormatCapability(1, 2, 0)),
    )
    private fun bytesU(vararg b: Int): ByteArray = ByteArray(b.size) { b[it].toByte() }

    private fun request(
        abr: ClientAbrState,
        init: List<FormatId>,
        buffered: List<BufferedRange>,
        context: StreamerContext,
    ) = VideoPlaybackAbrRequest(
        clientAbrState = abr,
        initializationFormatIds = init,
        bufferedRanges = buffered,
        videoPlaybackUstreamerConfig = bytesU(1, 2, 3, 250, 251, 252),
        selectedAudioFormatIds = listOf(FormatId(140, lmt)),
        selectedVideoFormatIds = listOf(FormatId(136, lmt)),
        streamerContext = context,
    ).encode()

    private val client = ClientInfo(clientName = 1, clientVersion = "2.20261208.00.00", osName = "Windows", osVersion = "10.0")
    private val token = bytesU(0xaa, 0xbb, 0xcc, 0xdd, 0x01)

    @Test
    fun `a mid-session request is byte for byte what the reference encoder writes`() {
        val abr = ClientAbrState(
            playerTimeMs = 15000, elapsedWallTimeMs = 8123, timeSinceLastSeekMs = 8123, timeSinceLastActionMs = 8123,
            bandwidthEstimate = 2_500_000, stickyResolution = 720, audioTrackId = "en.4", drcEnabled = false,
            enableVoiceBoost = false, mediaCapabilities = caps, enabledTrackTypesBitfield = 0,
        )
        val ranges = listOf(
            BufferedRange(FormatId(136, lmt), 0, 15000, 1, 3, TimeRange(0, 15000, 1000)),
            BufferedRange(FormatId(140, lmt, "CgYKBGFjb250EgxvcmlnaW5hbA=="), 0, 15010, 1, 3, TimeRange(0, 15010, 1000)),
        )
        val context = StreamerContext(client, token, bytesU(9, 8, 7, 200), listOf(SabrContext(3, bytesU(5, 6, 7))), listOf(4, 7))
        val actual = request(abr, listOf(FormatId(136, lmt), FormatId(140, lmt)), ranges, context)
        assertArrayEquals(hex(resource("request-mid.hex")), actual)
    }

    @Test
    fun `the first request of a session writes its zeros, as the reference does`() {
        val abr = ClientAbrState(
            playerTimeMs = 0, elapsedWallTimeMs = 0, timeSinceLastSeekMs = 0, timeSinceLastActionMs = 0,
            bandwidthEstimate = 0, stickyResolution = 720, audioTrackId = "en.4", drcEnabled = false,
            enableVoiceBoost = false, mediaCapabilities = caps, enabledTrackTypesBitfield = 0,
        )
        val context = StreamerContext(client, token, null, emptyList(), emptyList())
        val actual = request(abr, emptyList(), emptyList(), context)
        assertArrayEquals(hex(resource("request-first.hex")), actual)
    }

    private val messages by lazy {
        Json.parseToJsonElement(resource("messages.json")).jsonObject.mapValues { hex(it.value.jsonPrimitive.content) }
    }

    @Test
    fun `a media header decodes with its format id, time range and length`() {
        val h = MediaHeader.decode(messages.getValue("mediaHeader"))
        assertEquals(3, h.headerId)
        assertEquals("dQw4w9WgXcQ", h.videoId)
        assertEquals(136, h.itag)
        assertEquals(4, h.segmentNum)
        assertFalse(h.isInitializationSegment)
        assertEquals(15000, h.startTimeMs)
        assertEquals(5000, h.segmentDurationMs)
        assertEquals(64000, h.segmentLengthBytes)
        assertEquals("136:", h.formatKey)
        assertEquals(TimeRange(15000, 5000, 1000), h.timeRange)
    }

    @Test
    fun `the next request policy carries a backoff and the playback cookie`() {
        val p = NextRequestPolicy.decode(messages.getValue("nextRequestPolicy"))
        assertEquals(250, p.backoffTimeMs)
        assertEquals(3000, p.targetAudioReadaheadMs)
        assertArrayEquals(bytesU(1, 1, 2, 3, 5, 8), p.playbackCookie)
        assertEquals("dQw4w9WgXcQ", p.videoId)
    }

    @Test
    fun `stream protection status, redirect and error decode`() {
        assertEquals(StreamProtectionStatus(2, 5), StreamProtectionStatus.decode(messages.getValue("streamProtectionStatus")))
        assertEquals("https://rr3---sn-x.googlevideo.com/videoplayback?sabr=1&x=1", SabrRedirect.decode(messages.getValue("sabrRedirect")).url)
        assertEquals(SabrError("sabr.media_serving_enforcement_id_error", 3), SabrError.decode(messages.getValue("sabrError")))
    }

    @Test
    fun `format initialization metadata gives the track and its end`() {
        val m = FormatInitializationMetadata.decode(messages.getValue("formatInitializationMetadata"))
        assertEquals("dQw4w9WgXcQ", m.videoId)
        assertEquals(FormatId(140, lmt), m.formatId)
        assertEquals(43, m.endSegmentNum)
        assertEquals("audio/mp4; codecs=\"mp4a.40.2\"", m.mimeType)
        assertEquals(212000, m.endTimeTicks)
    }

    @Test
    fun `context update, sending policy, seek and reload decode`() {
        val u = SabrContextUpdate.decode(messages.getValue("sabrContextUpdate"))
        assertEquals(2, u.type)
        assertTrue(u.sendByDefault)
        assertEquals(SabrContextUpdate.WRITE_KEEP_EXISTING, u.writePolicy)
        assertArrayEquals(bytesU(4, 4, 4), u.value)

        val p = SabrContextSendingPolicy.decode(messages.getValue("sabrContextSendingPolicy"))
        assertEquals(listOf(1, 2), p.start)
        assertEquals(listOf(3), p.stop)
        assertEquals(listOf(4, 5), p.discard)

        val s = SabrSeek.decode(messages.getValue("sabrSeek"))
        assertEquals(SabrSeek(90000, 1000, SabrSeek.SOURCE_SEEK_TO_HEAD), s)

        assertEquals("reload-token-123", ReloadPlaybackContext.decode(messages.getValue("reloadPlaybackContext")).token)
    }
}
