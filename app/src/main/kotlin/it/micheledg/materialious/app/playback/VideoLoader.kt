package it.micheledg.materialious.app.playback

import it.micheledg.materialious.network.BackendClient
import it.micheledg.materialious.network.Fetcher
import it.micheledg.materialious.network.NsigSolver
import it.micheledg.materialious.network.ProxyFetcher
import it.micheledg.materialious.network.youtube.Innertube
import it.micheledg.materialious.network.youtube.WebSession
import it.micheledg.materialious.sabr.FormatPreferences
import it.micheledg.materialious.sabr.FormatSelector
import it.micheledg.materialious.sabr.PlayerResponse
import it.micheledg.materialious.sabr.PlayerReloader
import it.micheledg.materialious.sabr.PoTokenSession
import it.micheledg.materialious.sabr.ReloadedPlayback
import it.micheledg.materialious.sabr.SabrConfig
import it.micheledg.materialious.sabr.SabrFormat
import it.micheledg.materialious.sabr.SabrHttpResponse
import it.micheledg.materialious.sabr.SabrTransport
import it.micheledg.materialious.sabr.SabrUrl
import it.micheledg.materialious.sabr.proto.ClientInfo
import java.net.URLDecoder
import java.net.URLEncoder
import java.security.SecureRandom
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/** Everything a player needs to start one video, except the player itself. */
class LoadedVideo(
    val videoId: String,
    val title: String?,
    val durationMs: Long,
    val session: SabrSession,
    val video: SabrFormat,
    val audio: SabrFormat,
    /** Video formats the user can switch between, best first. */
    val videoFormats: List<SabrFormat>,
)

/** A `/player` answer saved by an earlier load, for debug runs that must not spend a video load. */
class ReplayedPlayer(
    val responseText: String,
    val clientVersion: String,
    val visitorData: String,
    val osName: String?,
    val osVersion: String?,
    val playerId: String,
)

/**
 * Turns a video id into a [SabrSession]: the web session and player response through the backend's
 * proxy (one egress for `/player`, the signed address and every SABR request), the `n` challenge
 * and the signature timestamp from `/api/nsig`, a playback token from `/api/poToken`.
 *
 * One call is one video load as far as YouTube counts it.
 */
class VideoLoader(
    private val backend: BackendClient,
    private val fetcher: Fetcher = ProxyFetcher(backend),
    private val nsig: NsigSolver = NsigSolver { id, values -> backend.nsig(id, values) },
    private val log: (String) -> Unit = {},
) {
    fun load(videoId: String, replay: ReplayedPlayer? = null, preferences: FormatPreferences = FormatPreferences(maxHeight = 720, videoCodecPrefixes = listOf("avc1"), audioCodecPrefixes = listOf("mp4a"))): LoadedVideo {
        val yt = Innertube(fetcher)
        val web: WebSession?
        val playerId: String
        val timestamp: Int
        val response: PlayerResponse
        if (replay != null) {
            web = null
            playerId = replay.playerId
            timestamp = 0
            response = PlayerResponse.parse(replay.responseText)
        } else {
            web = yt.createSession()
            playerId = yt.playerId()
            timestamp = nsig.solve(playerId, emptyList()).signatureTimestamp
                ?: error("The backend gave no signature timestamp")
            response = PlayerResponse.fetchWithRetry(attempts = 2) {
                PlayerResponse.parse(yt.playerResponseText(web, videoId, timestamp))
            }
        }
        val clientVersion = replay?.clientVersion ?: web!!.clientVersion
        val visitorData = replay?.visitorData ?: web!!.visitorData
        if (!response.isUsable) {
            error("YouTube would not play this video (${response.playabilityStatus}: ${response.playabilityReason ?: "no reason given"})")
        }
        val serverUrl = response.serverAbrStreamingUrl ?: error("No SABR streaming address in the player response")
        val ustreamer = response.ustreamerConfig ?: error("No ustreamer config in the player response")

        val cpn = randomCpn()
        val streamingUrl = SabrUrl.streamingUrl(solveN(playerId, serverUrl), cpn)

        // Only fragmented MP4 (H.264 and AAC) is handled by the extractor.
        val mp4 = response.formats.filter { it.mimeType.contains("mp4") }
        val audio = FormatSelector.pickAudio(mp4, preferences) ?: error("No AAC audio format")
        val video = FormatSelector.pickVideo(mp4, preferences) ?: error("No H.264 video format")
        val ladder = mp4.filter { it.mimeType.startsWith("video") && it.codec.startsWith("avc1") }
            .sortedByDescending { it.height }

        val client = web?.context?.get("client")?.jsonObject
        val tokens = PoTokenSession(videoId, { id, force -> backend.poToken(id, force) }, log = log)
        val transport = SabrTransport { url, body, headers ->
            val r = fetcher.open(url, headers, body, "POST")
            SabrHttpResponse(r.code, r.header("content-type"), r.body.byteStream(), r)
        }
        val reloader = PlayerReloader { context ->
            val text = yt.playerResponseText(web ?: error("A replayed response cannot be reloaded"), videoId, timestamp, context.token)
            val reloaded = PlayerResponse.parse(text)
            val url = reloaded.serverAbrStreamingUrl ?: error("Reloaded player response has no SABR address")
            val config = reloaded.ustreamerConfig ?: ustreamer
            ReloadedPlayback(SabrUrl.streamingUrl(solveN(playerId, url), cpn), config)
        }
        val config = SabrConfig(
            videoId = videoId,
            serverAbrStreamingUrl = streamingUrl,
            ustreamerConfig = ustreamer,
            clientInfo = ClientInfo(
                clientName = 1,
                clientVersion = clientVersion,
                osName = replay?.osName ?: client?.get("osName")?.jsonPrimitive?.contentOrNull,
                osVersion = replay?.osVersion ?: client?.get("osVersion")?.jsonPrimitive?.contentOrNull,
            ),
            audio = audio,
            video = video,
            requestHeaders = mapOf(
                "X-Youtube-Client-Name" to "1",
                "X-Youtube-Client-Version" to clientVersion,
                "X-Goog-Visitor-Id" to visitorData,
            ),
        )
        val durationMs = (response.lengthSeconds ?: (maxOf(audio.approxDurationMs, video.approxDurationMs) / 1000)) * 1000
        val title = (response.raw["videoDetails"] as? kotlinx.serialization.json.JsonObject)?.get("title")?.jsonPrimitive?.contentOrNull
        val listener = object : it.micheledg.materialious.sabr.SabrListener {
            override fun onResponse(summary: it.micheledg.materialious.sabr.ResponseSummary) =
                log("sabr rn=${summary.requestNumber} http=${summary.httpStatus} ${summary.bytes / 1024} KB ${summary.durationMs} ms segments=${summary.segments} buffered=${summary.bufferedMs} backoff=${summary.backoffMs} status=${summary.protectionStatuses}")
            override fun onRetry(attempt: Int, error: Throwable, waitMs: Long) = log("sabr retry $attempt in $waitMs ms: ${error.message}")
            override fun onLog(message: String) = log("sabr $message")
        }
        val session = SabrSession(config, transport, tokens, reloader, listener = listener, log = log)
        return LoadedVideo(videoId, title, durationMs, session, video, audio, ladder)
    }

    private fun solveN(playerId: String, url: String): String {
        val n = SabrUrl.param(url, "n") ?: return url
        val raw = URLDecoder.decode(n, Charsets.UTF_8)
        val solved = nsig.solve(playerId, listOf(raw)).solved[raw] ?: error("The backend did not solve the n challenge")
        return SabrUrl.withParam(url, "n", URLEncoder.encode(solved, Charsets.UTF_8))
    }

    private fun randomCpn(): String {
        val alphabet = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_"
        val rnd = SecureRandom()
        return buildString { repeat(16) { append(alphabet[rnd.nextInt(alphabet.length)]) } }
    }
}
