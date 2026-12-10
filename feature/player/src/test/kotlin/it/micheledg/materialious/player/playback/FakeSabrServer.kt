package it.micheledg.materialious.player.playback

import it.micheledg.materialious.sabr.PoTokenSession
import it.micheledg.materialious.sabr.SabrConfig
import it.micheledg.materialious.sabr.SabrFormat
import it.micheledg.materialious.sabr.SabrHttpResponse
import it.micheledg.materialious.sabr.SabrTransport
import it.micheledg.materialious.sabr.proto.ClientInfo
import it.micheledg.materialious.sabr.proto.ProtoWriter
import it.micheledg.materialious.sabr.proto.UmpPartId
import it.micheledg.materialious.sabr.proto.readFields
import it.micheledg.materialious.sabr.ump.UmpWriter
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream

const val VIDEO_ID = "dQw4w9WgXcQ"
const val LMT = 1757340302000000L
const val SEGMENT_MS = 2_000L

fun fixture(name: String): ByteArray =
    FakeSabrServer::class.java.getResourceAsStream("/fixtures/fmp4/$name")!!.use { it.readBytes() }

val AUDIO = SabrFormat(140, LMT, null, "audio/mp4; codecs=\"mp4a.40.2\"", 24_000, 24_000, 0, 0, 0, 1, null, 10_000, false, false, true)
val VIDEO = SabrFormat(136, LMT, null, "video/mp4; codecs=\"avc1.42c00c\"", 60_000, 60_000, 160, 120, 25, 0, null, 10_000, false, false, true)
val VIDEO_LOW = SabrFormat(134, LMT, null, "video/mp4; codecs=\"avc1.42c00c\"", 30_000, 30_000, 160, 120, 25, 0, null, 10_000, false, false, true)

fun testConfig(video: SabrFormat? = VIDEO) = SabrConfig(
    videoId = VIDEO_ID,
    serverAbrStreamingUrl = "https://rr2---sn-abc.googlevideo.com/videoplayback?sabr=1&expire=4102444800&sparams=expire,sabr&sig=S",
    ustreamerConfig = byteArrayOf(9, 9),
    clientInfo = ClientInfo(1, "2.20261206.00.00"),
    audio = AUDIO,
    video = video,
    stallDetectionMs = 30_000,
    maxRetries = 3,
)

fun testTokens() = PoTokenSession(VIDEO_ID, { _, _ -> java.util.Base64.getEncoder().encodeToString(byteArrayOf(1, 2, 3)) })

/**
 * A googlevideo that serves the recorded fragmented MP4 fixtures (generated once with ffmpeg from a
 * test pattern and a sine: 10 s, five 2 s segments per track) framed as UMP the way the server does,
 * `perRequest` segments per track per answer, starting at the segment that contains the player time
 * or follows the buffered range the request reports.
 */
class FakeSabrServer(private val perRequest: Int = 2, private val segments: Int = 5) : SabrTransport {
    class Req(val playerTimeMs: Long, val url: String, val bufferedEnds: Map<Int, Int>, val selectedVideoItag: Int?)

    val requests = ArrayList<Req>()
    @Volatile var holdMs = 0L

    private fun field(bytes: ByteArray, number: Int) = readFields(bytes).filter { it.number == number }

    override fun post(url: String, body: ByteArray, headers: Map<String, String>): SabrHttpResponse {
        val top = readFields(body)
        val abr = readFields(top.first { it.number == 1 }.asBytes())
        val playerTime = abr.firstOrNull { it.number == 28 }?.asLong() ?: 0
        val ends = HashMap<Int, Int>()
        for (range in top.filter { it.number == 3 }) {
            val f = readFields(range.asBytes())
            val itag = readFields(f.first { it.number == 1 }.asBytes()).first { it.number == 1 }.asInt()
            ends[itag] = f.first { it.number == 5 }.asInt()
        }
        val initialized = top.filter { it.number == 2 }.map { readFields(it.asBytes()).first { f -> f.number == 1 }.asInt() }.toSet()
        val video = top.filter { it.number == 17 }.map { readFields(it.asBytes()).first { f -> f.number == 1 }.asInt() }.firstOrNull()
        synchronized(requests) { requests += Req(playerTime, url, ends, video) }
        if (holdMs > 0) Thread.sleep(holdMs)

        val out = ByteArrayOutputStream()
        fun part(type: Int, data: ByteArray) = UmpWriter.part(out, type, data)
        part(UmpPartId.STREAM_PROTECTION_STATUS, ProtoWriter().apply { int(1, 1); int(2, 5) }.toByteArray())
        part(UmpPartId.NEXT_REQUEST_POLICY, ProtoWriter().apply { int(4, 0); bytes(7, byteArrayOf(5, 5)) }.toByteArray())
        var headerId = 1
        for ((name, format) in listOf("audio" to AUDIO, "video" to (video?.let { if (it == VIDEO_LOW.itag) VIDEO_LOW else VIDEO } ?: VIDEO))) {
            val itag = format.itag
            if (itag !in initialized) {
                part(UmpPartId.FORMAT_INITIALIZATION_METADATA, ProtoWriter().apply {
                    string(1, VIDEO_ID); bytes(2, formatId(itag)); int(3, segments * SEGMENT_MS); int(4, segments.toLong())
                    string(5, format.mimeType); int(9, segments * SEGMENT_MS); int(10, 1000)
                }.toByteArray())
                val id = headerId++
                val initBytes = fixture("$name-init.mp4")
                part(UmpPartId.MEDIA_HEADER, header(id, itag, 0, 0, 0, initBytes.size.toLong(), init = true))
                part(UmpPartId.MEDIA, byteArrayOf(id.toByte()) + initBytes)
                part(UmpPartId.MEDIA_END, byteArrayOf(id.toByte()))
            }
            val buffered = ends[itag]
            val first = if (buffered != null) buffered + 1 else (playerTime / SEGMENT_MS).toInt() + 1
            for (seg in first until minOf(first + perRequest, segments + 1)) {
                val data = fixture("$name-seg$seg.m4s")
                val id = headerId++
                part(UmpPartId.MEDIA_HEADER, header(id, itag, seg, (seg - 1) * SEGMENT_MS, SEGMENT_MS, data.size.toLong()))
                // Delivered in two parts, the way a real answer splits a segment.
                val half = data.size / 2
                part(UmpPartId.MEDIA, byteArrayOf(id.toByte()) + data.copyOfRange(0, half))
                part(UmpPartId.MEDIA, byteArrayOf(id.toByte()) + data.copyOfRange(half, data.size))
                part(UmpPartId.MEDIA_END, byteArrayOf(id.toByte()))
            }
        }
        return SabrHttpResponse(200, "application/vnd.yt-ump", ByteArrayInputStream(out.toByteArray()))
    }

    private fun formatId(itag: Int) = ProtoWriter().apply { int(1, itag); int(2, LMT) }.toByteArray()

    private fun header(id: Int, itag: Int, seg: Int, startMs: Long, durMs: Long, length: Long, init: Boolean = false) =
        ProtoWriter().apply {
            int(1, id)
            string(2, VIDEO_ID)
            int(3, itag)
            if (init) bool(8, true) else int(9, seg)
            int(11, startMs)
            int(12, durMs)
            bytes(13, formatId(itag))
            int(14, length)
        }.toByteArray()
}
