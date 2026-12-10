package it.micheledg.materialious.probe

import it.micheledg.materialious.network.BackendClient
import it.micheledg.materialious.network.DirectFetcher
import it.micheledg.materialious.network.Fetcher
import it.micheledg.materialious.network.ProxyFetcher
import it.micheledg.materialious.network.youtube.Innertube
import it.micheledg.materialious.network.youtube.PlayerScript
import it.micheledg.materialious.sabr.FormatPreferences
import it.micheledg.materialious.sabr.FormatSelector
import it.micheledg.materialious.sabr.PlayerResponse
import it.micheledg.materialious.sabr.PoTokenSession
import it.micheledg.materialious.sabr.ResponseSummary
import it.micheledg.materialious.sabr.SabrClient
import it.micheledg.materialious.sabr.SabrConfig
import it.micheledg.materialious.sabr.SabrException
import it.micheledg.materialious.sabr.SabrHttpResponse
import it.micheledg.materialious.sabr.SabrListener
import it.micheledg.materialious.sabr.SabrTransport
import it.micheledg.materialious.sabr.SabrUrl
import it.micheledg.materialious.sabr.SegmentSink
import it.micheledg.materialious.sabr.TrackType
import it.micheledg.materialious.sabr.proto.ClientInfo
import java.io.File
import java.io.FileOutputStream
import java.security.SecureRandom
import kotlin.system.exitProcess
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

private const val USAGE = """
sabr-probe: native SABR playback spike (JVM).

  login                       sign in with ~/.materialious/e2e.env and keep the session token (0600)
  player <videoId>            one live video load: session + player response; scrubbed fixture with --record DIR
  run <videoId> [options]     SABR loop for one video until --minutes of media time (default 5)
  mint <videoId>              mint a playback token only (no YouTube request); prints its size

options:
  --direct          reach YouTube/googlevideo from this machine instead of through /api/proxy
  --reuse           reuse the player response saved by the last live load (no new video load)
  --minutes N       media time to download, per track (default 5)
  --record DIR      write scrubbed fixtures (player response, UMP part captures) to DIR
  --out DIR         write each track's init + segments to DIR as playable fragmented files
  --max-height N    video height cap (default 720)
  --audio-itag N / --video-itag N
  --no-nsig         do not solve the n challenge (to measure whether it is needed)
  --nsig-node       solve n with the node crutch instead of the backend's /api/nsig (for comparison)
  --web-dir DIR     checkout of materialious/ with node_modules (only for --nsig-node)
env MATERIALIOUS_NSIG_URL  origin serving /api/nsig when the backend is not deployed with it yet
  --paced           behave like a player: playhead follows the wall clock, keep ~20 s buffered ahead
  --report FILE     write the run report as JSON
"""

fun main(args: Array<String>) {
    if (args.isEmpty() || args[0] in setOf("-h", "--help", "help")) {
        println(USAGE.trim())
        return
    }
    val opts = Options.parse(args.drop(1))
    try {
        when (args[0]) {
            "login" -> Commands.login()
            "mint" -> Commands.mint(opts)
            "player" -> Commands.player(opts)
            "run" -> Commands.run(opts)
            else -> {
                System.err.println("Unknown command ${args[0]}\n$USAGE")
                exitProcess(2)
            }
        }
    } catch (e: Exception) {
        System.err.println("FAILED: ${e.javaClass.simpleName}: ${e.message}")
        exitProcess(1)
    }
}

class Options(val positional: List<String>, private val flags: Map<String, String?>) {
    fun has(name: String) = flags.containsKey(name)
    fun value(name: String): String? = flags[name]
    fun int(name: String): Int? = flags[name]?.toIntOrNull()
    val videoId: String get() = positional.firstOrNull() ?: error("A video id is required")

    companion object {
        private val withValue = setOf("--minutes", "--record", "--out", "--max-height", "--audio-itag", "--video-itag", "--web-dir", "--report")

        fun parse(args: List<String>): Options {
            val positional = ArrayList<String>()
            val flags = LinkedHashMap<String, String?>()
            var i = 0
            while (i < args.size) {
                val a = args[i]
                if (a.startsWith("--")) {
                    if (a in withValue) {
                        flags[a] = args.getOrNull(i + 1) ?: error("$a needs a value")
                        i++
                    } else flags[a] = null
                } else positional += a
                i++
            }
            return Options(positional, flags)
        }
    }
}

object Commands {
    private val sessionStore = SessionStore()
    private val budget = LoadBudget()

    private fun env(): Map<String, String> = readEnvFile(File(materialiousHome, "e2e.env"))

    private fun backend(): BackendClient {
        val e = env()
        val url = e["MATERIALIOUS_E2E_URL"] ?: error("MATERIALIOUS_E2E_URL is missing from ~/.materialious/e2e.env")
        // MATERIALIOUS_NSIG_URL points /api/nsig at a dev stand-in until the backend is deployed with it.
        val client = BackendClient(url, nsigBaseUrl = System.getenv("MATERIALIOUS_NSIG_URL"))
        client.sessionToken = sessionStore.load(url)
        return client
    }

    private fun signedIn(): BackendClient {
        val b = backend()
        if (b.sessionToken != null && b.isLoggedIn()) return b
        return signIn(b)
    }

    private fun signIn(b: BackendClient): BackendClient {
        val e = env()
        val user = e["MATERIALIOUS_E2E_USER"] ?: error("MATERIALIOUS_E2E_USER is missing")
        val pass = e["MATERIALIOUS_E2E_PASSWORD"] ?: error("MATERIALIOUS_E2E_PASSWORD is missing")
        val started = System.currentTimeMillis()
        val token = b.login(user, pass.toCharArray())
        sessionStore.save(b.baseUrl, token)
        println("signed in (Argon2id 1 GiB took ${System.currentTimeMillis() - started} ms); session token stored in ~/.materialious/sabr-probe-session.json")
        return b
    }

    fun login() {
        val b = backend()
        if (b.sessionToken != null && b.isLoggedIn()) {
            println("session token still valid")
            return
        }
        signIn(b)
    }

    fun mint(o: Options) {
        val b = signedIn()
        val started = System.currentTimeMillis()
        val token = b.poToken(o.videoId)
        println("poToken minted in ${System.currentTimeMillis() - started} ms, ${token.length} base64 chars")
    }

    private fun fetcherFor(o: Options, b: BackendClient): Fetcher = if (o.has("--direct")) DirectFetcher() else ProxyFetcher(b)

    private fun scratch(): File = File(materialiousHome, "sabr-probe").also { it.mkdirs() }

    /** A player response kept between runs so one video load can serve several SABR iterations. */
    private class SavedPlayer(val savedAt: Long, val responseText: String, val clientVersion: String, val visitorData: String, val osName: String?, val osVersion: String?, val playerId: String?)

    private fun savedPath(videoId: String) = File(scratch(), "player-$videoId.json")

    private fun savePlayer(videoId: String, text: String, session: it.micheledg.materialious.network.youtube.WebSession, script: PlayerScript?) {
        val client = session.context["client"]!!.jsonObject
        writePrivate(
            savedPath(videoId),
            buildJsonObject {
                put("savedAt", System.currentTimeMillis())
                put("clientVersion", session.clientVersion)
                put("visitorData", session.visitorData)
                client["osName"]?.let { put("osName", it.jsonPrimitive.content) }
                client["osVersion"]?.let { put("osVersion", it.jsonPrimitive.content) }
                script?.let { put("playerId", it.id) }
                put("response", text)
            }.toString(),
        )
        if (script != null && script.source.isNotEmpty()) File(scratch(), "base-${script.id}.js").writeText(script.source)
    }

    private fun loadSaved(videoId: String): SavedPlayer? {
        val f = savedPath(videoId)
        if (!f.exists()) return null
        val o = kotlinx.serialization.json.Json.parseToJsonElement(f.readText()).jsonObject
        return SavedPlayer(
            o.getValue("savedAt").jsonPrimitive.content.toLong(),
            o.getValue("response").jsonPrimitive.content,
            o.getValue("clientVersion").jsonPrimitive.content,
            o.getValue("visitorData").jsonPrimitive.content,
            o["osName"]?.jsonPrimitive?.contentOrNull,
            o["osVersion"]?.jsonPrimitive?.contentOrNull,
            o["playerId"]?.jsonPrimitive?.contentOrNull,
        )
    }

    private fun writeScrubbedPlayer(dir: File, response: PlayerResponse, visitorData: String) {
        val secrets = listOfNotNull(visitorData, response.visitorData).flatMap { listOf(it, java.net.URLDecoder.decode(it, Charsets.UTF_8)) }.distinct()
        val scrubbed = Scrub.playerResponse(response.raw, secrets)
        File(dir, "player-response.json").writeText(prettyJson.encodeToString(kotlinx.serialization.json.JsonElement.serializer(), scrubbed))
        println("scrubbed player response written to ${dir.path}/player-response.json")
    }

    private fun describe(r: PlayerResponse) {
        val url = r.serverAbrStreamingUrl
        println("playability=${r.playabilityStatus}${r.playabilityReason?.let { " ($it)" } ?: ""} formats=${r.formats.size} sabrUrl=${url != null} usable=${r.isUsable}")
        if (url != null) {
            val host = url.substringAfter("://").substringBefore('/')
            val names = url.substringAfter('?', "").split('&').map { it.substringBefore('=') }
            println("  sabr host=$host params=$names")
            println("  has n=${SabrUrl.param(url, "n") != null} sparams=${SabrUrl.param(url, "sparams")}")
            println("  ustreamerConfig=${r.ustreamerConfig?.size ?: 0} bytes, videoDuration=${r.lengthSeconds}s live=${r.isLive}")
        }
        val fmts = r.formats
        println("  audio: " + fmts.filter { it.type == TrackType.AUDIO }.joinToString { "${it.itag}(${it.codec.take(4)},${it.bitrate / 1000}k${if (it.isDrc) ",drc" else ""}${if (it.isVoiceBoost) ",vb" else ""})" })
        println("  video: " + fmts.filter { it.type == TrackType.VIDEO }.joinToString { "${it.itag}(${it.height}p,${it.codec.take(4)})" })
    }

    /** The player id and signature timestamp: from the backend (no script download), or by downloading the script for the node crutch. */
    private fun playerScript(o: Options, b: BackendClient, yt: Innertube): PlayerScript {
        if (o.has("--nsig-node")) return yt.playerScript()
        val id = yt.playerId()
        val sts = b.nsig(id, emptyList()).signatureTimestamp ?: error("The backend gave no signature timestamp")
        return PlayerScript(id, "", sts, "")
    }

    fun player(o: Options) {
        val b = signedIn()
        budget.check()
        budget.record("player ${o.videoId}")
        val fetcher = fetcherFor(o, b)
        val yt = Innertube(fetcher)
        val session = yt.createSession()
        val script = playerScript(o, b, yt)
        println("player script ${script.id} signatureTimestamp=${script.signatureTimestamp} client WEB ${session.clientVersion}")
        val response = PlayerResponse.fetchWithRetry { PlayerResponse.parse(yt.playerResponseText(session, o.videoId, script.signatureTimestamp)) }
        describe(response)
        savePlayer(o.videoId, response.raw.toString(), session, script)
        o.value("--record")?.let { dir ->
            val d = File(dir).also { it.mkdirs() }
            writeScrubbedPlayer(d, response, session.visitorData)
        }
        println("live loads in the last hour: ${budget.used()}")
    }

    private class TrackStats(val type: TrackType) {
        var initBytes = 0L
        var segments = 0
        var mediaBytes = 0L
        var firstStart = -1L
        var lastEnd = 0L
        var gaps = 0
        var overlaps = 0
        var contiguousFrom = -1L
        var contiguousUntil = 0L
        val file: ByteArrayHolder? = null
        fun add(start: Long, dur: Long, size: Int) {
            segments++
            mediaBytes += size
            if (firstStart < 0) {
                firstStart = start
                contiguousFrom = start
            } else {
                val delta = start - lastEnd
                if (delta > TOLERANCE_MS) {
                    gaps++
                    contiguousFrom = start
                } else if (delta < -TOLERANCE_MS) overlaps++
            }
            lastEnd = start + dur
            contiguousUntil = lastEnd
        }

        val contiguousMs: Long get() = if (contiguousFrom < 0) 0 else contiguousUntil - contiguousFrom

        companion object {
            const val TOLERANCE_MS = 60L
        }
    }

    private class ByteArrayHolder

    private fun nsigSolve(o: Options, playerId: String?, n: String): String {
        val web = o.value("--web-dir") ?: System.getenv("MATERIALIOUS_WEB_DIR") ?: error("The n challenge needs --web-dir (spike crutch)")
        val base = File(scratch(), "base-${playerId ?: error("No player script id saved; run `player` first")}.js")
        require(base.exists()) { "Player script ${base.path} is missing; run `player` again" }
        val script = File(System.getProperty("sabr.probe.support", "tools/sabr-probe/support"), "nsig.mjs")
        val pb = ProcessBuilder("node", script.absolutePath, base.path, n).redirectErrorStream(false)
        pb.environment()["MATERIALIOUS_WEB_DIR"] = web
        val p = pb.start()
        val out = p.inputStream.bufferedReader().readText().trim()
        val code = p.waitFor()
        if (code != 0 || out.isEmpty()) error("n solver failed (exit $code): ${p.errorStream.bufferedReader().readText().take(300)}")
        return out
    }

    fun run(o: Options) {
        val minutes = (o.value("--minutes")?.toDoubleOrNull() ?: 5.0)
        val targetMs = (minutes * 60_000).toLong()
        val b = signedIn()
        val fetcher = fetcherFor(o, b)
        val videoId = o.videoId

        // -- player response (a live video load unless reused)
        val response: PlayerResponse
        val clientVersion: String
        val visitorData: String
        val osName: String?
        val osVersion: String?
        var playerId: String? = null
        val saved = if (o.has("--reuse")) loadSaved(videoId) else null
        if (saved != null) {
            response = PlayerResponse.parse(saved.responseText)
            clientVersion = saved.clientVersion
            visitorData = saved.visitorData
            osName = saved.osName
            osVersion = saved.osVersion
            playerId = saved.playerId
            println("reusing the player response saved ${(System.currentTimeMillis() - saved.savedAt) / 1000}s ago (no video load)")
        } else {
            budget.check()
            budget.record("run ${videoId}")
            val yt = Innertube(fetcher)
            val session = yt.createSession()
            val script = playerScript(o, b, yt)
            response = PlayerResponse.fetchWithRetry { PlayerResponse.parse(yt.playerResponseText(session, videoId, script.signatureTimestamp)) }
            savePlayer(videoId, response.raw.toString(), session, script)
            val client = session.context["client"]!!.jsonObject
            clientVersion = session.clientVersion
            visitorData = session.visitorData
            osName = client["osName"]?.jsonPrimitive?.contentOrNull
            osVersion = client["osVersion"]?.jsonPrimitive?.contentOrNull
            playerId = script.id
            println("live video loads in the last hour: ${budget.used()}")
        }
        describe(response)
        val record = o.value("--record")?.let { File(it) }
        record?.let {
            it.mkdirs()
            writeScrubbedPlayer(it, response, visitorData)
        }
        if (!response.isUsable) error("The player response is not usable (${response.playabilityStatus}: ${response.playabilityReason})")
        val serverUrl0 = response.serverAbrStreamingUrl ?: error("No SABR streaming URL in the player response")
        val ustreamer = response.ustreamerConfig ?: error("No ustreamer config in the player response")

        // -- the n challenge
        var serverUrl = serverUrl0
        val n = SabrUrl.param(serverUrl, "n")
        if (n != null && !o.has("--no-nsig")) {
            val raw = java.net.URLDecoder.decode(n, Charsets.UTF_8)
            val solved = if (o.has("--nsig-node")) nsigSolve(o, playerId, raw)
            else b.nsig(playerId ?: error("No player script id saved; run `player` first"), listOf(raw)).solved.getValue(raw)
            serverUrl = SabrUrl.withParam(serverUrl, "n", java.net.URLEncoder.encode(solved, Charsets.UTF_8))
            println("n challenge solved with ${if (o.has("--nsig-node")) "the node crutch" else "the backend /api/nsig"} (${n.length} -> ${solved.length} chars)")
        } else if (n != null) println("n challenge present and NOT solved (--no-nsig)")
        else println("no n parameter in the SABR URL")

        // -- formats
        val prefs = FormatPreferences(
            maxHeight = o.int("--max-height") ?: 720,
            videoItag = o.int("--video-itag"),
            audioItag = o.int("--audio-itag"),
        )
        val audio = FormatSelector.pickAudio(response.formats, prefs) ?: error("No usable audio format")
        val video = FormatSelector.pickVideo(response.formats, prefs) ?: error("No usable video format")
        println("selected audio itag ${audio.itag} (${audio.codec}, ${audio.bitrate / 1000} kbps), video itag ${video.itag} (${video.height}p ${video.codec}, ${video.bitrate / 1000} kbps)")

        // -- token
        val tokens = PoTokenSession(videoId, { id, force -> b.poToken(id, force) }, log = { println("  [token] $it") })
        val mintStart = System.currentTimeMillis()
        tokens.tokenForRequest()
        println("playback token minted in ${System.currentTimeMillis() - mintStart} ms")

        // -- SABR
        val cpn = randomCpn()
        val streamingUrl = SabrUrl.streamingUrl(serverUrl, cpn)
        val stats = mapOf(TrackType.AUDIO to TrackStats(TrackType.AUDIO), TrackType.VIDEO to TrackStats(TrackType.VIDEO))
        val outDir = o.value("--out")?.let { File(it).also(File::mkdirs) }
        val outputs = HashMap<TrackType, FileOutputStream>()
        val sink = SegmentSink { track, header, start, dur, data ->
            val s = stats.getValue(track)
            if (header.isInitializationSegment) s.initBytes += data.size else s.add(start, dur, data.size)
            if (outDir != null) {
                val ext = if ((if (track == TrackType.AUDIO) audio else video).mimeType.contains("webm")) "webm" else "mp4"
                outputs.getOrPut(track) { FileOutputStream(File(outDir, "${track.name.lowercase()}-$videoId.$ext")) }.write(data)
            }
        }
        val statuses = ArrayList<Int>()
        val recorder = FixtureRecorder(record)
        val currentParts = ArrayList<Pair<Int, ByteArray>>()
        var enforcementError: String? = null
        var lastError: String? = null
        val listener = object : SabrListener {
            override fun onRequest(requestNumber: Int, bodyBytes: Int, playerTimeMs: Long, tokenBytes: Int) {
                currentParts.clear()
                if (requestNumber == 0) println("request 0: body $bodyBytes bytes, playerTime=${playerTimeMs}ms")
            }

            override fun onPart(requestNumber: Int, type: Int, data: ByteArray) {
                currentParts += type to data
            }

            override fun onResponse(summary: ResponseSummary) {
                statuses += summary.protectionStatuses
                recorder.recordResponse(summary.requestNumber, summary.httpStatus, currentParts.toList(), summary.bytes)
                println(
                    "rn=%-3d http=%d %7.1f KB in %5d ms  parts=%s  protection=%s  segments=%d  buffered=%.1fs%s".format(
                        summary.requestNumber, summary.httpStatus, summary.bytes / 1024.0, summary.durationMs,
                        summary.partCounts.toSortedMap(), summary.protectionStatuses, summary.segments, summary.bufferedMs / 1000.0,
                        if (summary.backoffMs > 0) "  backoff=${summary.backoffMs}ms" else "",
                    ),
                )
            }

            override fun onRetry(attempt: Int, error: Throwable, waitMs: Long) {
                lastError = error.message
                println("  retry $attempt after ${waitMs}ms: ${error.message}")
            }

            override fun onLog(message: String) = println("  [sabr] $message")
        }
        val transport = SabrTransport { url, body, headers ->
            val r = fetcher.open(url, headers, body, "POST")
            SabrHttpResponse(r.code, r.header("content-type"), r.body.byteStream(), r)
        }
        val config = SabrConfig(
            videoId = videoId,
            serverAbrStreamingUrl = streamingUrl,
            ustreamerConfig = ustreamer,
            clientInfo = ClientInfo(clientName = 1, clientVersion = clientVersion, osName = osName, osVersion = osVersion),
            audio = audio,
            video = video,
            requestHeaders = mapOf(
                "X-Youtube-Client-Name" to "1",
                "X-Youtube-Client-Version" to clientVersion,
                "X-Goog-Visitor-Id" to visitorData,
            ),
            checkSegmentLengths = true,
        )
        val client = SabrClient(config, transport, tokens, sink, reloader = null, listener = listener)

        val started = System.currentTimeMillis()
        var failure: String? = null
        var requests = 0
        try {
            if (o.has("--paced")) {
                // A player: the playhead advances with the wall clock; a request is made when less
                // than 20 s are buffered ahead of it. Underruns are the time the buffer ran dry.
                var underrunMs = 0L
                var last = System.currentTimeMillis()
                while (!client.endOfStream) {
                    val now = System.currentTimeMillis()
                    val playhead = now - started
                    if (playhead >= targetMs) break
                    val ahead = client.bufferedMs - playhead
                    if (ahead <= 0 && playhead > 3000) underrunMs += now - last
                    last = now
                    client.playheadMs = playhead
                    if (ahead < 20_000) {
                        if (requests++ >= 800) throw SabrException("Request limit reached", false)
                        client.step()
                    } else Thread.sleep(300)
                }
                println("  paced: playhead reached ${(System.currentTimeMillis() - started) / 1000}s, buffer dry for ${underrunMs} ms")
            } else while (client.bufferedMs < targetMs && !client.endOfStream) {
                if (System.currentTimeMillis() - started > 25 * 60_000L) throw SabrException("Wall-clock limit of 25 minutes reached", false)
                if (requests++ >= 800) throw SabrException("Request limit reached", false)
                client.step()
            }
        } catch (e: Exception) {
            failure = "${e.javaClass.simpleName}: ${e.message}"
            if (e.message?.contains("enforcement") == true) enforcementError = e.message
            println("  stopped: $failure")
        } finally {
            outputs.values.forEach { it.close() }
            recorder.flush("sabr-responses.jsonl")
        }
        val elapsed = System.currentTimeMillis() - started

        // -- verdict
        val a = stats.getValue(TrackType.AUDIO)
        val v = stats.getValue(TrackType.VIDEO)
        val diag = tokens.diagnostics
        println()
        println("== result for $videoId (${if (o.has("--direct")) "direct" else "via /api/proxy"}) after ${elapsed / 1000}s, $requests requests")
        for (s in listOf(a, v)) {
            println("  ${s.type.name.lowercase()}: init ${s.initBytes} B, ${s.segments} segments, ${s.mediaBytes / 1024} KB, media ${s.firstStart / 1000.0}s..${s.lastEnd / 1000.0}s, contiguous ${s.contiguousMs / 1000.0}s, gaps=${s.gaps} overlaps=${s.overlaps}")
        }
        println("  stream protection statuses seen: ${statuses.groupingBy { it }.eachCount().toSortedMap()} (first at ${diag.firstStatusAtMs}) tokenGeneration=${diag.tokenGeneration} refreshes=${diag.refreshes}")
        val statusOk = statuses.isNotEmpty() && statuses.all { it == 1 }
        // A paced run stops when the playhead reaches the target: the buffer is then about 20 s past it.
        val audioOk = a.contiguousMs >= targetMs
        val videoOk = v.contiguousMs >= targetMs
        val noEnforcement = enforcementError == null && failure?.contains("enforcement") != true
        println("  PASS status 1 throughout   : $statusOk")
        println("  PASS audio contiguous >= ${targetMs / 1000}s: $audioOk")
        println("  PASS video contiguous >= ${targetMs / 1000}s: $videoOk")
        println("  PASS no enforcement error  : $noEnforcement")
        o.value("--report")?.let { path ->
            File(path).writeText(
                buildJsonObject {
                    put("videoId", videoId)
                    put("path", if (o.has("--direct")) "direct" else "proxy")
                    put("elapsedMs", elapsed)
                    put("requests", requests)
                    put("audioContiguousMs", a.contiguousMs)
                    put("videoContiguousMs", v.contiguousMs)
                    put("audioSegments", a.segments)
                    put("videoSegments", v.segments)
                    put("audioBytes", a.mediaBytes)
                    put("videoBytes", v.mediaBytes)
                    put("statusAllOne", statusOk)
                    put("statuses", statuses.groupingBy { it }.eachCount().toSortedMap().toString())
                    put("failure", failure ?: "")
                    put("pass", statusOk && audioOk && videoOk && noEnforcement)
                }.toString(),
            )
        }
        exitProcess(if (statusOk && audioOk && videoOk && noEnforcement) 0 else 1)
    }

    private fun randomCpn(): String {
        val alphabet = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_"
        val rnd = SecureRandom()
        return buildString { repeat(16) { append(alphabet[rnd.nextInt(alphabet.length)]) } }
    }
}
