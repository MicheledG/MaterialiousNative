package it.micheledg.materialious.sabr

import it.micheledg.materialious.sabr.proto.BufferedRange
import it.micheledg.materialious.sabr.proto.ClientAbrState
import it.micheledg.materialious.sabr.proto.ClientInfo
import it.micheledg.materialious.sabr.proto.FormatId
import it.micheledg.materialious.sabr.proto.FormatInitializationMetadata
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
import it.micheledg.materialious.sabr.proto.UmpPartId
import it.micheledg.materialious.sabr.proto.VideoPlaybackAbrRequest
import it.micheledg.materialious.sabr.ump.UmpPart
import it.micheledg.materialious.sabr.ump.UmpReader
import java.io.Closeable
import java.io.IOException
import java.io.InputStream

/** The HTTP response of one SABR POST. The body is read while it arrives. */
class SabrHttpResponse(
    val code: Int,
    val contentType: String?,
    val body: InputStream,
    private val closer: Closeable? = null,
) : Closeable {
    override fun close() {
        runCatching { body.close() }
        runCatching { closer?.close() }
    }
}

/** How a SABR POST reaches googlevideo: direct, or through the backend proxy. */
fun interface SabrTransport {
    @Throws(IOException::class)
    fun post(url: String, body: ByteArray, headers: Map<String, String>): SabrHttpResponse
}

/** Receives finished segments, in the order the server delivered them. */
fun interface SegmentSink {
    fun onSegment(track: TrackType, header: MediaHeader, startMs: Long, durationMs: Long, data: ByteArray)
}

/** A new streaming address and ustreamer config after the server asked for a player reload. */
class ReloadedPlayback(val serverAbrStreamingUrl: String, val ustreamerConfig: ByteArray)

fun interface PlayerReloader {
    fun reload(context: ReloadPlaybackContext): ReloadedPlayback
}

/** A summary of one response, for diagnostics and tests. */
data class ResponseSummary(
    val requestNumber: Int,
    val httpStatus: Int,
    val bytes: Long,
    val durationMs: Long,
    val partCounts: Map<Int, Int>,
    val protectionStatuses: List<Int>,
    val segments: Int,
    val mediaBytes: Long,
    val redirectedTo: String?,
    val error: SabrError?,
    val backoffMs: Int,
    val playerTimeMs: Long,
    val bufferedMs: Long,
)

interface SabrListener {
    fun onRequest(requestNumber: Int, bodyBytes: Int, playerTimeMs: Long, tokenBytes: Int) {}
    fun onResponse(summary: ResponseSummary) {}
    fun onRetry(attempt: Int, error: Throwable, waitMs: Long) {}
    fun onLog(message: String) {}

    /** Every UMP part as it arrives, before it is interpreted: for recording fixtures. */
    fun onPart(requestNumber: Int, type: Int, data: ByteArray) {}
}

class SabrException(message: String, val retryable: Boolean = true, cause: Throwable? = null) :
    RuntimeException(message, cause)

data class SabrConfig(
    val videoId: String,
    val serverAbrStreamingUrl: String,
    val ustreamerConfig: ByteArray,
    val clientInfo: ClientInfo,
    val audio: SabrFormat,
    val video: SabrFormat?,
    val startTimeMs: Long = 0,
    val requestHeaders: Map<String, String> = emptyMap(),
    val maxRetries: Int = 10,
    val stallDetectionMs: Long = 30_000,
    val maxStalls: Int = 3,
    /** Server errors that no retry fixes. */
    val fatalErrors: Set<String> = setOf("sabr.media_serving_enforcement_id_error"),
    /** Drop a segment whose bytes differ from the header's length; tests on truncated fixtures turn it off. */
    val checkSegmentLengths: Boolean = true,
)

/**
 * The SABR request loop for one playback: builds a `VideoPlaybackAbrRequest`, reads the UMP
 * answer part by part, hands finished segments to a [SegmentSink], and carries what the server
 * says between requests (next-request policy, playback cookie, contexts, redirects).
 *
 * Port of the loop in LuanRT's `googlevideo` `SabrStream` (MIT) and of what this fork's
 * `ShakaPlayerAdapter` adds to it, written blocking so it fits a Media3 loader thread.
 * Not thread safe: one thread calls [step].
 */
class SabrClient(
    private val config: SabrConfig,
    private val transport: SabrTransport,
    private val tokens: PoTokenSession,
    private val sink: SegmentSink,
    private val reloader: PlayerReloader? = null,
    private val listener: SabrListener = object : SabrListener {},
    private val clock: SabrClock = SabrClock.System,
) {
    private class Track(val type: TrackType, var formatId: FormatId, var mimeType: String) {
        var endSegmentNum: Long = 0
        var endTimeMs: Long = 0
        val tracked = LinkedHashMap<Int, Seg>()
        var summary: Summary? = null

        class Seg(val num: Int, val startMs: Long, val endMs: Long, val isInit: Boolean)
        class Summary(val startMs: Long, val durationMs: Long, val startSeg: Int, val endSeg: Int)

        val endOfStreamReached: Boolean get() = endSegmentNum > 0 && tracked.containsKey(endSegmentNum.toInt())

        fun record(seg: Seg) {
            tracked[seg.num] = seg
            while (tracked.size > MAX_TRACKED) tracked.remove(tracked.keys.first())
            val media = tracked.values.filter { !it.isInit }
            val first = media.minByOrNull { it.num }
            val last = media.maxByOrNull { it.num }
            summary = if (first == null || last == null) null
            else Summary(first.startMs, maxOf(0, last.endMs - first.startMs), first.num, last.num)
        }

        companion object {
            const val MAX_TRACKED = 64
        }
    }

    private class Pending(val formatKey: String, val header: MediaHeader, val type: TrackType) {
        val chunks = ArrayList<ByteArray>()
        var loaded = 0L
    }

    private var url: String = config.serverAbrStreamingUrl
    private var ustreamerConfig: ByteArray = config.ustreamerConfig
    private var nextPolicy: NextRequestPolicy? = null
    private val contextUpdates = LinkedHashMap<Int, SabrContextUpdate>()
    private val activeContextTypes = HashSet<Int>()
    private val initialized = LinkedHashMap<String, Track>()
    private val audioTrack = Track(TrackType.AUDIO, config.audio.formatId, config.audio.mimeType)
    private var video: SabrFormat? = config.video
    private var videoTrack: Track? = video?.let { Track(TrackType.VIDEO, it.formatId, it.mimeType) }
    private fun trackOf(type: TrackType): Track? = if (type == TrackType.AUDIO) audioTrack else videoTrack
    private var lastSeekAt = 0L

    private var playerTimeMs = config.startTimeMs
    private var requestNumber = 0
    private var startedAt = 0L
    private var lastProgressAt = 0L
    private var lastBufferedMs = 0L
    private var stallCount = 0
    private var spsRejectCount = 0
    private var bandwidthBytesPerSec = 0.0
    private var consecutive403 = 0

    var finished = false
        private set

    /**
     * Where the player is, when one is playing: requests then report the real position instead of
     * the buffered edge a downloader reports, and the server sizes its answer to the readahead.
     */
    @Volatile
    var playheadMs: Long? = null

    /** Set from another thread to cut the response being read short; [step] then throws a non-retryable [SabrException]. */
    @Volatile
    var abortRequested: Boolean = false

    /**
     * The player moved to [timeMs] outside what is buffered: forget what was received, so the server
     * sends media from there. Session state (token, cookie, initialized formats) is kept, as a
     * player's own seek does. Call from the thread that calls [step].
     */
    fun seekTo(timeMs: Long) {
        for (t in listOfNotNull(audioTrack, videoTrack)) {
            t.tracked.clear()
            t.summary = null
        }
        playerTimeMs = timeMs
        playheadMs = timeMs
        lastSeekAt = clock.nowMs()
        lastProgressAt = lastSeekAt
        lastBufferedMs = 0
        stallCount = 0
        finished = false
        abortRequested = false
    }

    /**
     * Quality switch: ask for [format] instead of the current video format from [timeMs] on. The
     * server answers with the new format's initialization segment and media.
     */
    fun switchVideo(format: SabrFormat, timeMs: Long) {
        require(format.type == TrackType.VIDEO) { "Not a video format: ${format.itag}" }
        videoTrack?.let { initialized.remove(it.formatId.key) }
        video = format
        videoTrack = Track(TrackType.VIDEO, format.formatId, format.mimeType)
        seekTo(timeMs)
    }

    /** Media time buffered on every initialized track, in ms (the shorter of audio and video). */
    val bufferedMs: Long get() = buffered().let { if (it == Long.MAX_VALUE) 0 else it }

    /** Whether the server has delivered the last segment of every track this session asked for. */
    val endOfStream: Boolean
        get() {
            val a = audioTrack.endOfStreamReached
            val v = videoTrack?.endOfStreamReached ?: true
            return a && v
        }

    /** One request/response cycle, with the retry policy of the reference client. */
    fun step(): ResponseSummary {
        if (startedAt == 0L) {
            startedAt = clock.nowMs()
            lastProgressAt = startedAt
        }
        val backoff = nextPolicy?.backoffTimeMs ?: 0
        if (backoff > 0) {
            listener.onLog("backing off $backoff ms")
            clock.sleep(backoff.toLong())
        }
        checkStall()
        var attempt = 1
        while (true) {
            try {
                val summary = fetchAndProcess()
                if (endOfStream) finished = true
                return summary
            } catch (e: SabrException) {
                if (!e.retryable || attempt > config.maxRetries) throw e
                val wait = minOf(INITIAL_RETRY_BACKOFF_MS * (1L shl (attempt - 1)), MAX_RETRY_BACKOFF_MS)
                listener.onRetry(attempt, e, wait)
                clock.sleep(wait)
                attempt++
            } catch (e: IOException) {
                switchToFallbackHost()
                if (attempt > config.maxRetries) throw SabrException("Retries exhausted: ${e.message}", false, e)
                val wait = minOf(INITIAL_RETRY_BACKOFF_MS * (1L shl (attempt - 1)), MAX_RETRY_BACKOFF_MS)
                listener.onRetry(attempt, e, wait)
                clock.sleep(wait)
                attempt++
            }
        }
    }

    private fun checkStall() {
        val now = clock.nowMs()
        if (now - lastProgressAt > config.stallDetectionMs) {
            stallCount++
            listener.onLog("stalled for ${config.stallDetectionMs} ms (stall #$stallCount)")
            if (stallCount >= config.maxStalls) throw SabrException("Stream stalled $stallCount times", false)
            lastProgressAt = now
        }
    }

    private fun buffered(): Long {
        var until = Long.MAX_VALUE
        for (t in initialized.values) {
            val s = t.summary ?: return 0
            until = minOf(until, s.startMs + s.durationMs)
        }
        return until
    }

    private fun bufferedRanges(): List<BufferedRange> = initialized.values.mapNotNull { t ->
        val s = t.summary ?: return@mapNotNull null
        BufferedRange(
            formatId = t.formatId,
            startTimeMs = s.startMs,
            durationMs = s.durationMs,
            startSegmentIndex = s.startSeg,
            endSegmentIndex = s.endSeg,
            timeRange = TimeRange(s.startMs, s.durationMs, 1000),
        )
    }

    private fun buildRequest(): ByteArray {
        val now = clock.nowMs()
        val elapsed = now - startedAt
        val contexts = ArrayList<SabrContext>()
        val unsent = ArrayList<Int>()
        for ((type, update) in contextUpdates) {
            if (type in activeContextTypes) contexts += SabrContext(type, update.value) else unsent += type
        }
        val audio = config.audio
        val video = video
        val abr = ClientAbrState(
            playerTimeMs = playheadMs ?: playerTimeMs,
            elapsedWallTimeMs = elapsed,
            timeSinceLastSeekMs = now - maxOf(lastSeekAt, startedAt),
            timeSinceLastActionMs = elapsed,
            bandwidthEstimate = bandwidthBytesPerSec.toLong(),
            stickyResolution = video?.height,
            audioTrackId = audio.audioTrackId,
            drcEnabled = if (audio.isVoiceBoost) false else audio.isDrc,
            enableVoiceBoost = audio.isVoiceBoost,
            mediaCapabilities = FormatSelector.capabilities(video, audio),
            enabledTrackTypesBitfield = if (video == null) 1 else 0,
        )
        val initIds = ArrayList<FormatId>()
        videoTrack?.takeIf { it.key in initialized.keys }?.let { initIds += it.formatId }
        if (audioTrack.key in initialized.keys) initIds += audioTrack.formatId
        val request = VideoPlaybackAbrRequest(
            clientAbrState = abr,
            initializationFormatIds = initIds,
            bufferedRanges = bufferedRanges(),
            videoPlaybackUstreamerConfig = ustreamerConfig,
            selectedAudioFormatIds = listOf(audio.formatId),
            selectedVideoFormatIds = listOfNotNull(video?.formatId),
            streamerContext = StreamerContext(
                clientInfo = config.clientInfo,
                poToken = tokens.tokenForRequest(),
                playbackCookie = nextPolicy?.playbackCookie,
                sabrContexts = contexts,
                unsentSabrContexts = unsent,
            ),
        )
        return request.encode()
    }

    private val Track.key: String get() = formatId.key

    private fun fetchAndProcess(): ResponseSummary {
        val startedMs = clock.nowMs()
        val rn = requestNumber
        val body = buildRequest()
        val tokenBytes = tokens.diagnostics.requestsWithToken
        listener.onRequest(rn, body.size, playerTimeMs, tokenBytes)
        val headers = LinkedHashMap<String, String>()
        headers["content-type"] = "application/x-protobuf"
        headers["accept"] = "application/vnd.yt-ump"
        headers["accept-encoding"] = "identity"
        headers.putAll(config.requestHeaders)
        val requestUrl = SabrUrl.withParam(url, "rn", rn.toString())
        requestNumber++

        val response = transport.post(requestUrl, body, headers)
        response.use { r ->
            if (r.code == 403 && urlExpired()) {
                reloadPlayback(null)
                throw SabrException("Streaming address expired; reloaded", true)
            }
            // A refusal that repeats is not worth ten more requests: the signed address does not change.
            if (r.code == 403) throw SabrException("Server returned 403", consecutive403++ < MAX_CONSECUTIVE_403)
            if (r.code !in 200..299) throw SabrException("Server returned ${r.code}", true)
            consecutive403 = 0
            if (r.contentType?.substringBefore(';')?.trim() != "application/vnd.yt-ump") {
                throw SabrException("Unexpected content type from server: ${r.contentType}", true)
            }
            return readResponse(r.body, rn, r.code, startedMs)
        }
    }

    private fun readResponse(stream: InputStream, rn: Int, httpStatus: Int, startedMs: Long): ResponseSummary {
        val reader = UmpReader()
        val pending = HashMap<Int, Pending>()
        val partCounts = HashMap<Int, Int>()
        val statuses = ArrayList<Int>()
        var segments = 0
        var mediaBytes = 0L
        var total = 0L
        var redirect: String? = null
        var error: SabrError? = null
        var serverSeek = false
        var backoff = 0
        val buf = ByteArray(64 * 1024)
        var first = true

        fun handle(part: UmpPart) {
            partCounts.merge(part.type, 1, Int::plus)
            listener.onPart(rn, part.type, part.data)
            when (part.type) {
                UmpPartId.SABR_ERROR -> {
                    val e = SabrError.decode(part.data)
                    error = e
                    throw SabrException("SABR error: ${e.type} - ${e.code}", e.type !in config.fatalErrors)
                }
                UmpPartId.FORMAT_INITIALIZATION_METADATA -> {
                    val m = FormatInitializationMetadata.decode(part.data)
                    if (m.videoId != config.videoId) return
                    val id = m.formatId ?: return
                    if (initialized.containsKey(id.key)) return
                    val type = if (m.mimeType.contains("audio")) TrackType.AUDIO else TrackType.VIDEO
                    val track = trackOf(type) ?: return
                    track.formatId = id.copy(lastModified = if (id.lastModified != 0L) id.lastModified else track.formatId.lastModified)
                    track.mimeType = m.mimeType
                    track.endSegmentNum = m.endSegmentNum
                    track.endTimeMs = if (m.endTimeTimescale > 0) (m.endTimeTicks * 1000.0 / m.endTimeTimescale).toLong() else m.endTimeMs
                    initialized[id.key] = track
                }
                UmpPartId.MEDIA_HEADER -> {
                    val h = MediaHeader.decode(part.data)
                    if (h.videoId != config.videoId) return
                    val track = initialized[h.formatKey] ?: return
                    val segNum = if (h.isInitializationSegment) 0 else h.segmentNum
                    if (track.tracked.containsKey(segNum)) return
                    pending[h.headerId] = Pending(h.formatKey, h, track.type)
                }
                UmpPartId.MEDIA -> {
                    if (part.data.isEmpty()) return
                    val p = pending[part.data[0].toInt() and 0xFF] ?: return
                    val chunk = part.data.copyOfRange(1, part.data.size)
                    p.chunks += chunk
                    p.loaded += chunk.size
                }
                UmpPartId.MEDIA_END -> {
                    if (part.data.isEmpty()) return
                    val id = part.data[0].toInt() and 0xFF
                    val p = pending.remove(id) ?: return
                    val track = initialized[p.formatKey] ?: return
                    val expected = p.header.segmentLengthBytes
                    if (config.checkSegmentLengths && expected > 0 && p.loaded != expected) {
                        listener.onLog("partial segment ${p.header.segmentNum} for ${p.formatKey}: $expected expected, ${p.loaded} received")
                        return
                    }
                    val data = ByteArray(p.loaded.toInt())
                    var o = 0
                    for (c in p.chunks) {
                        System.arraycopy(c, 0, data, o, c.size)
                        o += c.size
                    }
                    var dur = p.header.segmentDurationMs
                    if (dur <= 0 && !p.header.isInitializationSegment) dur = 0
                    val start = p.header.startTimeMs
                    val segNum = if (p.header.isInitializationSegment) 0 else p.header.segmentNum
                    sink.onSegment(track.type, p.header, start, dur, data)
                    track.record(Track.Seg(segNum, start, start + dur, p.header.isInitializationSegment))
                    tokens.onMediaDelivered(data.size)
                    if (!p.header.isInitializationSegment) {
                        segments++
                        mediaBytes += data.size
                        recordProgress(buffered())
                    }
                }
                UmpPartId.SABR_SEEK -> {
                    val s = SabrSeek.decode(part.data)
                    if (s.seekSource == SabrSeek.SOURCE_SEEK_TO_HEAD) {
                        val ts = if (s.seekMediaTimescale > 0) s.seekMediaTimescale else 1000
                        playerTimeMs = Math.floor(s.seekMediaTime * 1000.0 / ts).toLong()
                        serverSeek = true
                        recordProgress(playerTimeMs, reset = true)
                    }
                }
                UmpPartId.SABR_CONTEXT_UPDATE -> {
                    val u = SabrContextUpdate.decode(part.data)
                    if (u.value.isEmpty()) return
                    if (u.writePolicy == SabrContextUpdate.WRITE_KEEP_EXISTING && contextUpdates.containsKey(u.type)) return
                    contextUpdates[u.type] = u
                    if (u.sendByDefault) activeContextTypes += u.type
                }
                UmpPartId.SABR_CONTEXT_SENDING_POLICY -> {
                    val p = SabrContextSendingPolicy.decode(part.data)
                    activeContextTypes.addAll(p.start)
                    activeContextTypes.removeAll(p.stop.toSet())
                    p.discard.forEach { contextUpdates.remove(it) }
                }
                UmpPartId.NEXT_REQUEST_POLICY -> {
                    val p = NextRequestPolicy.decode(part.data)
                    nextPolicy = p
                    backoff = p.backoffTimeMs
                }
                UmpPartId.STREAM_PROTECTION_STATUS -> {
                    val s = StreamProtectionStatus.decode(part.data)
                    if (s.status == 0) return
                    statuses += s.status
                    val maxRetries = if (s.maxRetries != 0) s.maxRetries else 5
                    if (spsRejectCount >= maxRetries) {
                        throw SabrException("Stream protection attestation rejected after $spsRejectCount attempts", false)
                    }
                    if (s.status == 3) spsRejectCount++
                    tokens.onStreamProtectionStatus(s.status)
                }
                UmpPartId.SABR_REDIRECT -> {
                    val r = SabrRedirect.decode(part.data)
                    if (r.url.isNotEmpty()) {
                        url = r.url
                        redirect = r.url
                    }
                }
                UmpPartId.RELOAD_PLAYER_RESPONSE -> {
                    reloadPlayback(ReloadPlaybackContext.decode(part.data))
                }
            }
        }

        var failure: Throwable? = null
        try {
            while (true) {
                if (abortRequested) throw SabrException("Response abandoned", false)
                val n = stream.read(buf)
                if (n < 0) break
                if (n == 0) continue
                total += n
                if (!first) {
                    // The first chunk includes time to first byte, so it does not count.
                    noteBandwidth(n, clock.nowMs() - startedMs)
                }
                first = false
                for (part in reader.feed(buf, 0, n)) handle(part)
            }
        } catch (e: Throwable) {
            failure = e
            throw e
        } finally {
            if (failure == null && reader.pendingBytes > 0) {
                listener.onLog("response ended with ${reader.pendingBytes} bytes of an incomplete part")
            }
        }

        if (!serverSeek) {
            val b = buffered()
            if (b != Long.MAX_VALUE) playerTimeMs = b
        }
        val summary = ResponseSummary(
            requestNumber = rn,
            httpStatus = httpStatus,
            bytes = total,
            durationMs = clock.nowMs() - startedMs,
            partCounts = partCounts,
            protectionStatuses = statuses,
            segments = segments,
            mediaBytes = mediaBytes,
            redirectedTo = redirect,
            error = error,
            backoffMs = backoff,
            playerTimeMs = playerTimeMs,
            bufferedMs = bufferedMs,
        )
        listener.onResponse(summary)
        return summary
    }

    private fun noteBandwidth(bytes: Int, sinceStartMs: Long) {
        if (sinceStartMs <= 0) return
        val sample = bytes * 1000.0 / sinceStartMs
        bandwidthBytesPerSec = if (bandwidthBytesPerSec == 0.0) sample else bandwidthBytesPerSec * 0.8 + sample * 0.2
    }

    private fun recordProgress(progressMs: Long, reset: Boolean = false) {
        if (!reset && progressMs <= lastBufferedMs) return
        lastProgressAt = clock.nowMs()
        lastBufferedMs = progressMs
        stallCount = 0
    }

    private fun urlExpired(): Boolean {
        val expire = SabrUrl.param(url, "expire")?.toLongOrNull() ?: return false
        return expire * 1000 - clock.nowMs() <= 0
    }

    private fun reloadPlayback(context: ReloadPlaybackContext?) {
        val reloader = reloader ?: throw SabrException("Streaming data reload requested but no handler was found", false)
        // A reload starts the session over: the token it continues with is minted again.
        runCatching { tokens.refresh(force = true) }
        val r = try {
            reloader.reload(context ?: ReloadPlaybackContext(null))
        } catch (e: Exception) {
            throw SabrException("An error occurred while reloading streaming data: ${e.message}", false, e)
        }
        url = r.serverAbrStreamingUrl
        ustreamerConfig = r.ustreamerConfig
        contextUpdates.clear()
        activeContextTypes.clear()
        nextPolicy = null
    }

    private fun switchToFallbackHost() {
        SabrUrl.nextFallbackUrl(url)?.let {
            listener.onLog("switching to fallback host")
            url = it
        }
    }

    companion object {
        const val MAX_CONSECUTIVE_403 = 2
        const val INITIAL_RETRY_BACKOFF_MS = 500L
        const val MAX_RETRY_BACKOFF_MS = 5_000L
    }
}

/** Query-string handling that never re-encodes what YouTube signed (see `sparams`). */
object SabrUrl {
    /** Sets one query parameter, replacing the first existing one in place and leaving every other byte alone. */
    fun withParam(url: String, name: String, value: String): String {
        val hashAt = url.indexOf('#').let { if (it < 0) url.length else it }
        val fragment = url.substring(hashAt)
        val base = url.substring(0, hashAt)
        val q = base.indexOf('?')
        if (q < 0) return "$base?$name=$value$fragment"
        val head = base.substring(0, q)
        val pairs = base.substring(q + 1).split('&').filter { it.isNotEmpty() }.toMutableList()
        val i = pairs.indexOfFirst { it.substringBefore('=') == name }
        val pair = "$name=$value"
        if (i >= 0) pairs[i] = pair else pairs += pair
        return "$head?${pairs.joinToString("&")}$fragment"
    }

    fun param(url: String, name: String): String? {
        val q = url.indexOf('?')
        if (q < 0) return null
        return url.substring(q + 1).substringBefore('#').split('&')
            .firstOrNull { it.substringBefore('=') == name }?.substringAfter('=', "")
    }

    /**
     * The address a player sends: the signed query plus the playback nonce and the UMP flags.
     * `sparams` names what the signature covers and is never touched.
     */
    fun streamingUrl(serverAbrUrl: String, cpn: String): String =
        withParam(withParam(withParam(serverAbrUrl, "cpn", cpn), "ump", "1"), "sip", "1")

    /** The next server in `mn`, when `fvip` and `mn` are present (googlevideo's own fallback hosts). */
    fun nextFallbackUrl(url: String): String? {
        val fvip = param(url, "fvip") ?: return null
        val mn = param(url, "mn")?.split(',') ?: return null
        val count = param(url, "fallback_count")?.toIntOrNull() ?: 0
        val next = count + 1
        if (next >= mn.size || mn[next].isEmpty()) return null
        val schemeEnd = url.indexOf("://")
        val hostEnd = url.indexOf('/', schemeEnd + 3).let { if (it < 0) url.length else it }
        val host = url.substring(schemeEnd + 3, hostEnd)
        val suffix = host.replace(Regex("^[^.]*"), "")
        val prefix = if (host.startsWith("rr")) "rr" else "r"
        val newHost = "$prefix$fvip---${mn[next]}$suffix"
        val replaced = url.substring(0, schemeEnd + 3) + newHost + url.substring(hostEnd)
        return withParam(replaced, "fallback_count", next.toString())
    }
}
