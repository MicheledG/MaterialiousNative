package it.micheledg.materialious.player.playback

import it.micheledg.materialious.player.captions.CaptionRules
import it.micheledg.materialious.player.captions.CaptionTrackInfo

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
import it.micheledg.materialious.sabr.TrackType
import it.micheledg.materialious.sabr.proto.ClientInfo
import java.net.URLDecoder
import java.net.URLEncoder
import java.security.SecureRandom
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

enum class ManifestKind { DASH, HLS }

/** How the video is played. */
sealed interface Playback {
    /** Native SABR: two tracks fed from [session]; [ladder] has one format per height, best first. */
    class Sabr(val session: SabrSession, val video: SabrFormat, val audio: SabrFormat, val ladder: List<SabrFormat>) : Playback

    /** Plain Media3 on a manifest, for videos whose player response has no SABR formats (post-live, premieres). */
    class Manifest(val url: String, val kind: ManifestKind) : Playback
}

/** Everything a player needs to start one video, except the player itself. */
class LoadedVideo(
    val videoId: String,
    val title: String?,
    val durationMs: Long,
    val isLive: Boolean,
    val description: String?,
    val captionTracks: List<CaptionTrackInfo>,
    /** Spoken language (`it`), when known. */
    val spokenLanguage: String?,
    val playback: Playback,
    val throughput: ThroughputEstimator,
    /** The player response with every address and token removed, for fixtures. */
    val scrubbedResponse: String,
    /** The live load's answer, for debug builds that replay it instead of spending another load; null when this was a replay. */
    val replay: ReplayedPlayer? = null,
    /** The channel's name, for the media notification. */
    val author: String? = null,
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
    fun load(
        videoId: String,
        startPositionMs: Long = 0,
        replay: ReplayedPlayer? = null,
        preferences: FormatPreferences = FormatPreferences(maxHeight = 720, videoCodecPrefixes = listOf("avc1", "vp09"), audioCodecPrefixes = listOf("mp4a", "opus")),
        /** True on a retry: the playback token is minted again instead of reused. */
        freshToken: Boolean = false,
    ): LoadedVideo {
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
        val clientJson = web?.context?.get("client")?.jsonObject
        val toReplay = if (replay != null) null else ReplayedPlayer(
            response.raw.toString(), clientVersion, visitorData,
            clientJson?.get("osName")?.jsonPrimitive?.contentOrNull, clientJson?.get("osVersion")?.jsonPrimitive?.contentOrNull, playerId,
        )
        if (!response.isUsable) throw PlayerFailure.fromPlayability(response.playabilityStatus, response.playabilityReason)
        val throughput = ThroughputEstimator()
        val captionTracks = response.captionTracks
        val spoken = CaptionRules.spokenLanguage(captionTracks, response.defaultAudioTrackId)
        val serverUrl = response.serverAbrStreamingUrl
        val ustreamer = response.ustreamerConfig
        if (serverUrl.isNullOrEmpty() || ustreamer == null || response.formats.isEmpty() || (response.isLive && response.hlsManifestUrl != null)) {
            // Post-live and premiere videos come without SABR formats but with a manifest.
            val hls = response.hlsManifestUrl
            val dash = response.dashManifestUrl
            val manifest = when {
                hls != null -> Playback.Manifest(hls, ManifestKind.HLS)
                dash != null -> Playback.Manifest(dash, ManifestKind.DASH)
                else -> throw PlayerFailure(PlayerFailure.Kind.UNAVAILABLE, "No way to stream this video was offered")
            }
            log("no SABR formats; playing the ${manifest.kind} manifest")
            return LoadedVideo(
                videoId, response.title, (response.lengthSeconds ?: 0) * 1000, response.isLive, response.shortDescription,
                captionTracks, spoken, manifest, throughput, Scrub.response(response), toReplay, response.author,
            )
        }

        val cpn = randomCpn()
        val streamingUrl = SabrUrl.streamingUrl(solveN(playerId, serverUrl), cpn)

        // Fragmented MP4 (H.264, AAC) and WebM (VP9, Opus) have an extractor; AV1 and surround do not.
        val playable = response.formats.filter { f ->
            f.mimeType.contains("mp4") && (f.codec.startsWith("avc1") || f.codec.startsWith("mp4a")) ||
                f.mimeType.contains("webm") && (f.codec.startsWith("vp09") || f.codec.startsWith("vp9") || f.codec.startsWith("opus"))
        }
        val audio = FormatSelector.pickAudio(playable, preferences) ?: throw PlayerFailure(PlayerFailure.Kind.UNAVAILABLE, "No audio format this phone can play")
        val video = FormatSelector.pickVideo(playable, preferences) ?: throw PlayerFailure(PlayerFailure.Kind.UNAVAILABLE, "No video format this phone can play")
        val ladder = ladderOf(playable, preferences)

        val client = web?.context?.get("client")?.jsonObject
        val tokens = PoTokenSession(videoId, { id, force -> backend.poToken(id, force) }, log = log, freshFirstToken = freshToken)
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
        val listener = object : it.micheledg.materialious.sabr.SabrListener {
            override fun onResponse(summary: it.micheledg.materialious.sabr.ResponseSummary) {
                if (summary.httpStatus == 200) throughput.add(summary.mediaBytes, summary.durationMs)
                log("sabr rn=${summary.requestNumber} http=${summary.httpStatus} ${summary.bytes / 1024} KB ${summary.durationMs} ms segments=${summary.segments} buffered=${summary.bufferedMs} backoff=${summary.backoffMs} status=${summary.protectionStatuses}")
            }
            override fun onRetry(attempt: Int, error: Throwable, waitMs: Long) = log("sabr retry $attempt in $waitMs ms: ${error.message}")
            override fun onLog(message: String) = log("sabr $message")
        }
        val session = SabrSession(config, transport, tokens, reloader, startPositionMs = startPositionMs, listener = listener, log = log)
        return LoadedVideo(
            videoId, response.title, durationMs, response.isLive, response.shortDescription, captionTracks, spoken,
            Playback.Sabr(session, video, audio, ladder), throughput, Scrub.response(response), toReplay, response.author,
        )
    }

    /** One format per height, best codec first, tallest first. */
    private fun ladderOf(formats: List<SabrFormat>, prefs: FormatPreferences): List<SabrFormat> =
        formats.filter { it.type == TrackType.VIDEO }
            .groupBy { it.height }
            .mapNotNull { (_, group) -> FormatSelector.pickVideo(group, prefs.copy(maxHeight = Int.MAX_VALUE)) }
            .sortedByDescending { it.height }

    private fun solveN(playerId: String, url: String): String {
        val n = SabrUrl.param(url, "n") ?: return url
        val raw = URLDecoder.decode(n, "UTF-8")
        val solved = nsig.solve(playerId, listOf(raw)).solved[raw] ?: error("The backend did not solve the n challenge")
        return SabrUrl.withParam(url, "n", URLEncoder.encode(solved, "UTF-8"))
    }

    private fun randomCpn(): String {
        val alphabet = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_"
        val rnd = SecureRandom()
        return buildString { repeat(16) { append(alphabet[rnd.nextInt(alphabet.length)]) } }
    }
}
