package it.micheledg.materialious.network

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull

/** A byte range `start..end`, both ends included, as the backend reports `initRange` and `indexRange`. */
data class ByteSpan(val start: Long, val end: Long) {
    override fun toString() = "$start-$end"
}

/** One stream of a plain player answer: a single file, fetched with byte ranges. */
data class PlainFormat(
    val itag: Int,
    /** A signed googlevideo address, valid only from the backend's address: fetch it through `/api/proxy`. */
    val url: String,
    val mimeType: String,
    val bitrate: Int,
    val width: Int,
    val height: Int,
    val fps: Int,
    val init: ByteSpan,
    val index: ByteSpan,
    val contentLength: Long,
    val approxDurationMs: Long,
    val audioTrackId: String?,
    /** `Italian original`, `English (US)`: names the track; the original one says so. */
    val audioTrackName: String?,
    val audioIsDefault: Boolean,
    val muxed: Boolean,
) {
    val isVideo: Boolean get() = mimeType.startsWith("video")
    val isAudio: Boolean get() = mimeType.startsWith("audio")
    val codec: String get() = mimeType.substringAfter("codecs=\"", "").substringBefore('"')
}

/** What `POST /api/plainPlayer` answers: plain stream URLs, or the advice to play over SABR. */
sealed interface PlainAnswer {
    class Plain(
        val client: String,
        val formats: List<PlainFormat>,
        val lengthSeconds: Long,
        /** The caption tracks YouTube offered, raw (`baseUrl`, `languageCode`, `name`, `kind`...). */
        val captionTracks: List<JsonObject>,
        val expiresInSeconds: Long,
    ) : PlainAnswer

    class Sabr(
        /** `live` and `upcoming` say what the video is; any other is why there are no plain streams. */
        val reason: String?,
        val detail: String? = null,
        /** The playlist of a live, which needs no session of this app's own. */
        val liveUrl: String? = null,
        val title: String? = null,
        val author: String? = null,
    ) : PlainAnswer {
        val isUpcoming: Boolean get() = reason == "upcoming"
    }

    companion object {
        fun parse(text: String): PlainAnswer {
            val o = Json.parseToJsonElement(text).jsonObject
            if (o["source"]?.jsonPrimitive?.contentOrNull != "plain") {
                fun str(of: JsonObject?, k: String) = (of?.get(k) as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }
                val details = o["details"] as? JsonObject
                return Sabr(
                    str(o, "reason"), str(o, "detail"), str(o["live"] as? JsonObject, "hlsUrl"), str(details, "title"), str(details, "author"),
                )
            }
            val formats = (o["formats"] as? JsonArray).orEmpty().mapNotNull { (it as? JsonObject)?.let(::format) }
            if (formats.isEmpty()) return Sabr("no formats")
            return Plain(
                client = o["client"]?.jsonPrimitive?.contentOrNull ?: "",
                formats = formats,
                lengthSeconds = o["lengthSeconds"]?.jsonPrimitive?.longOrNull ?: 0,
                captionTracks = (o["captionTracks"] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject },
                expiresInSeconds = o["expiresInSeconds"]?.jsonPrimitive?.longOrNull ?: 0,
            )
        }

        private fun span(o: JsonObject?): ByteSpan? {
            val start = (o?.get("start") as? JsonPrimitive)?.longOrNull ?: return null
            val end = (o["end"] as? JsonPrimitive)?.longOrNull ?: return null
            return ByteSpan(start, end)
        }

        private fun format(o: JsonObject): PlainFormat? {
            fun str(k: String) = (o[k] as? JsonPrimitive)?.contentOrNull
            fun num(k: String) = (o[k] as? JsonPrimitive)?.longOrNull
            val track = o["audioTrack"] as? JsonObject
            return PlainFormat(
                itag = (o["itag"] as? JsonPrimitive)?.intOrNull ?: return null,
                url = str("url") ?: return null,
                mimeType = str("mimeType") ?: return null,
                bitrate = num("bitrate")?.toInt() ?: 0,
                width = num("width")?.toInt() ?: 0,
                height = num("height")?.toInt() ?: 0,
                fps = num("fps")?.toInt() ?: 0,
                init = span(o["initRange"] as? JsonObject) ?: return null,
                index = span(o["indexRange"] as? JsonObject) ?: return null,
                contentLength = num("contentLength") ?: 0,
                approxDurationMs = num("approxDurationMs") ?: 0,
                audioTrackId = (track?.get("id") as? JsonPrimitive)?.contentOrNull,
                audioTrackName = (track?.get("displayName") as? JsonPrimitive)?.contentOrNull,
                audioIsDefault = track == null || (track["isDefault"] as? JsonPrimitive)?.contentOrNull == "true",
                muxed = str("muxed") == "true",
            )
        }
    }
}
