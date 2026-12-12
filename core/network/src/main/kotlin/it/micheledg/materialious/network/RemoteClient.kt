package it.micheledg.materialious.network

import java.util.concurrent.TimeUnit
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

/** One entry of a TV queue. */
data class RemoteQueueItem(val videoId: String, val title: String? = null, val author: String? = null, val lengthSeconds: Double? = null)

data class RemoteCaptionTrack(val id: String, val label: String)

/** What the TV reports about itself; the TV is the source of truth. */
data class RemoteState(
    val videoId: String? = null,
    val title: String = "",
    val author: String = "",
    val status: String = "idle",
    val position: Double = 0.0,
    val duration: Double = 0.0,
    val volume: Double = 1.0,
    val muted: Boolean = false,
    val speed: Double = 1.0,
    val live: Boolean = false,
    val captionTracks: List<RemoteCaptionTrack> = emptyList(),
    val activeCaption: String? = null,
    val queue: List<RemoteQueueItem> = emptyList(),
) {
    /** The position now, given the state arrived [elapsedMs] ago. */
    fun positionAfter(elapsedMs: Long): Double {
        if (status != "playing") return position
        val moved = position + (elapsedMs.coerceAtLeast(0) / 1000.0) * speed
        return if (duration > 0) minOf(duration, moved) else moved
    }
}

/** A TV a phone can control. [own] is false for one linked with a code. */
data class RemoteReceiver(val id: String, val name: String, val own: Boolean, val nowPlayingTitle: String?, val nowPlayingStatus: String?)

/** A command for the TV, in the relay's wire format (`src/lib/remote/protocol.ts`). */
sealed class RemoteCommand {
    abstract fun toJson(): JsonObject

    object Play : RemoteCommand() { override fun toJson() = buildJsonObject { put("type", "play") } }
    object Pause : RemoteCommand() { override fun toJson() = buildJsonObject { put("type", "pause") } }
    object Next : RemoteCommand() { override fun toJson() = buildJsonObject { put("type", "next") } }
    object Previous : RemoteCommand() { override fun toJson() = buildJsonObject { put("type", "previous") } }
    object Stop : RemoteCommand() { override fun toJson() = buildJsonObject { put("type", "stop") } }
    data class Seek(val seconds: Double) : RemoteCommand() {
        override fun toJson() = buildJsonObject { put("type", "seek"); put("to", seconds.coerceIn(0.0, MAX_SECONDS)) }
    }
    data class SeekBy(val delta: Double) : RemoteCommand() {
        override fun toJson() = buildJsonObject { put("type", "seekBy"); put("delta", delta.coerceIn(-600.0, 600.0)) }
    }
    data class Volume(val level: Double) : RemoteCommand() {
        override fun toJson() = buildJsonObject { put("type", "volume"); put("level", level.coerceIn(0.0, 1.0)) }
    }
    data class Mute(val muted: Boolean) : RemoteCommand() {
        override fun toJson() = buildJsonObject { put("type", "mute"); put("muted", muted) }
    }
    /** [track] null turns captions off. */
    data class Captions(val track: String?) : RemoteCommand() {
        override fun toJson() = buildJsonObject { put("type", "captions"); put("track", track?.let { JsonPrimitive(it) } ?: JsonNull) }
    }
    data class Speed(val rate: Double) : RemoteCommand() {
        override fun toJson() = buildJsonObject { put("type", "speed"); put("rate", rate.coerceIn(0.25, 2.0)) }
    }
    data class Load(val videoId: String, val startSeconds: Double? = null, val queue: List<RemoteQueueItem> = emptyList()) : RemoteCommand() {
        override fun toJson() = buildJsonObject {
            put("type", "load")
            put("videoId", videoId)
            startSeconds?.let { put("startTime", it.coerceIn(0.0, MAX_SECONDS)) }
            if (queue.isNotEmpty()) put("queue", JsonArray(queue.take(MAX_QUEUE).map { it.toJson() }))
        }
    }
    data class QueueAdd(val item: RemoteQueueItem, val playNext: Boolean = false) : RemoteCommand() {
        override fun toJson() = buildJsonObject { put("type", "queueAdd"); put("item", item.toJson()); put("playNext", playNext) }
    }
    data class QueueRemove(val index: Int) : RemoteCommand() {
        override fun toJson() = buildJsonObject { put("type", "queueRemove"); put("index", index) }
    }
    data class QueuePlay(val index: Int) : RemoteCommand() {
        override fun toJson() = buildJsonObject { put("type", "queuePlay"); put("index", index) }
    }

    companion object {
        const val MAX_SECONDS = 24.0 * 3600
        const val MAX_QUEUE = 50
    }
}

private fun RemoteQueueItem.toJson(): JsonObject = buildJsonObject {
    put("videoId", videoId)
    title?.let { put("title", it.take(200)) }
    author?.let { put("author", it.take(120)) }
    lengthSeconds?.let { put("lengthSeconds", it.coerceIn(0.0, RemoteCommand.MAX_SECONDS)) }
}

/** What a pairing code answered. */
sealed class PairOutcome {
    data class Linked(val id: String, val name: String) : PairOutcome()
    object NotValid : PairOutcome()
    object Limited : PairOutcome()
}

/** What the session stream delivers. */
sealed class RemoteEvent {
    data class State(val state: RemoteState) : RemoteEvent()
    object Offline : RemoteEvent()
}

/** Splits a server-sent event stream into the `data:` payload of each message. */
class SseParser(private val onData: (String) -> Unit) {
    private val data = StringBuilder()
    private var has = false

    fun line(line: String) {
        when {
            line.isEmpty() -> {
                if (has) onData(data.toString())
                data.setLength(0)
                has = false
            }
            line.startsWith(":") -> Unit
            line.startsWith("data:") -> {
                if (has) data.append('\n')
                data.append(line.substring(5).removePrefix(" "))
                has = true
            }
        }
    }
}

/**
 * The phone side of the TV remote: list the account's TVs, link one with a code, command it and
 * follow its state. Everything is under under `/api/user/remote` on the Materialious backend.
 */
class RemoteClient(private val backend: BackendClient, private val json: Json = Json { ignoreUnknownKeys = true }) {
    private val jsonType = "application/json".toMediaType()
    // The server sends a heartbeat well inside this; a quiet stream is a dead one.
    private val streamHttp = backend.http.newBuilder().readTimeout(60, TimeUnit.SECONDS).callTimeout(0, TimeUnit.SECONDS).build()

    private fun request(path: String): Request.Builder {
        val b = Request.Builder().url(backend.baseUrl + "/api/user/remote" + path)
        backend.sessionToken?.let { b.header("Authorization", "Bearer $it") }
        return b
    }

    fun receivers(): List<RemoteReceiver> {
        backend.http.newCall(request("/receivers").get().build()).execute().use { r ->
            val text = r.body.string()
            if (!r.isSuccessful) throw BackendException("receivers answered ${r.code}", r.code)
            val list = json.parseToJsonElement(text).jsonObject["receivers"]?.jsonArray ?: return emptyList()
            return list.mapNotNull { element ->
                val o = element.jsonObject
                val id = o["id"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
                val playing = (o["nowPlaying"] as? JsonObject)
                RemoteReceiver(
                    id = id,
                    name = o["name"]?.jsonPrimitive?.contentOrNull ?: "TV",
                    own = o["own"]?.jsonPrimitive?.booleanOrNull ?: false,
                    nowPlayingTitle = playing?.get("title")?.jsonPrimitive?.contentOrNull,
                    nowPlayingStatus = playing?.get("status")?.jsonPrimitive?.contentOrNull,
                )
            }
        }
    }

    fun pair(code: String): PairOutcome {
        val body = buildJsonObject { put("code", code.trim()) }.toString().toRequestBody(jsonType)
        backend.http.newCall(request("/pair").post(body).build()).execute().use { r ->
            val text = r.body.string()
            return when {
                r.isSuccessful -> {
                    val o = json.parseToJsonElement(text).jsonObject
                    PairOutcome.Linked(o.getValue("id").jsonPrimitive.content, o["name"]?.jsonPrimitive?.contentOrNull ?: "TV")
                }
                r.code == 429 -> PairOutcome.Limited
                r.code == 404 -> PairOutcome.NotValid
                else -> throw BackendException("pair answered ${r.code}", r.code)
            }
        }
    }

    /** Sends one command; false when the TV is gone or too many were sent. */
    fun send(receiverId: String, command: RemoteCommand, from: String): Boolean {
        val url = (backend.baseUrl + "/api/user/remote/session/$receiverId/command").toHttpUrl().newBuilder().addQueryParameter("from", from).build()
        val body = command.toJson().toString().toRequestBody(jsonType)
        backend.http.newCall(request("/session/$receiverId/command").url(url).post(body).build()).execute().use { r ->
            if (r.code == 404 || r.code == 429) return false
            if (!r.isSuccessful) throw BackendException("command answered ${r.code}", r.code)
            return true
        }
    }

    /**
     * Follows a TV (telling it who connects, as [deviceName]) until the stream ends, which blocks the calling thread; the caller reconnects.
     * A 404 means the TV is gone or the link was revoked: that throws [BackendException] with code 404.
     */
    fun follow(receiverId: String, deviceName: String, onEvent: (RemoteEvent) -> Unit) {
        val url = (backend.baseUrl + "/api/user/remote/session/$receiverId").toHttpUrl().newBuilder().addQueryParameter("name", deviceName).build()
        val call = streamHttp.newCall(request("/session/$receiverId").url(url).header("Accept", "text/event-stream").get().build())
        call.execute().use { r ->
            if (!r.isSuccessful) throw BackendException("session answered ${r.code}", r.code)
            val parser = SseParser { payload -> parseEvent(payload)?.let(onEvent) }
            r.body.source().let { source ->
                while (!source.exhausted()) parser.line(source.readUtf8Line() ?: break)
            }
        }
    }

    internal fun parseEvent(payload: String): RemoteEvent? {
        val o = runCatching { json.parseToJsonElement(payload).jsonObject }.getOrNull() ?: return null
        return when (o["event"]?.jsonPrimitive?.contentOrNull) {
            "offline" -> RemoteEvent.Offline
            "state" -> (o["state"] as? JsonObject)?.let { RemoteEvent.State(parseState(it)) }
            else -> null
        }
    }

    private fun parseState(o: JsonObject): RemoteState {
        fun num(key: String, fallback: Double) = o[key]?.jsonPrimitive?.doubleOrNull ?: fallback
        val captions = o["captions"] as? JsonObject
        return RemoteState(
            videoId = o["videoId"]?.jsonPrimitive?.contentOrNull,
            title = o["title"]?.jsonPrimitive?.contentOrNull ?: "",
            author = o["author"]?.jsonPrimitive?.contentOrNull ?: "",
            status = o["status"]?.jsonPrimitive?.contentOrNull ?: "idle",
            position = num("position", 0.0),
            duration = num("duration", 0.0),
            volume = num("volume", 1.0),
            muted = o["muted"]?.jsonPrimitive?.booleanOrNull ?: false,
            speed = num("speed", 1.0),
            live = o["live"]?.jsonPrimitive?.booleanOrNull ?: false,
            captionTracks = captions?.get("tracks")?.jsonArray?.mapNotNull {
                val t = it.jsonObject
                RemoteCaptionTrack(t["id"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null, t["label"]?.jsonPrimitive?.contentOrNull ?: "")
            } ?: emptyList(),
            activeCaption = captions?.get("active")?.jsonPrimitive?.contentOrNull,
            queue = o["queue"]?.jsonArray?.mapNotNull {
                val q = it.jsonObject
                RemoteQueueItem(
                    q["videoId"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null,
                    q["title"]?.jsonPrimitive?.contentOrNull,
                    q["author"]?.jsonPrimitive?.contentOrNull,
                    q["lengthSeconds"]?.jsonPrimitive?.doubleOrNull,
                )
            } ?: emptyList(),
        )
    }
}
