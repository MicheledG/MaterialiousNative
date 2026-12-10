package it.micheledg.materialious.sabr

import it.micheledg.materialious.sabr.proto.AudioFormatCapability
import it.micheledg.materialious.sabr.proto.FormatId
import it.micheledg.materialious.sabr.proto.MediaCapabilities
import it.micheledg.materialious.sabr.proto.VideoFormatCapability
import it.micheledg.materialious.sabr.proto.readFields
import java.net.URLDecoder
import java.util.Base64
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.longOrNull

enum class TrackType { AUDIO, VIDEO }

/** One entry of `streamingData.adaptiveFormats`, with what a SABR request needs to name it. */
data class SabrFormat(
    val itag: Int,
    val lastModified: Long,
    val xtags: String?,
    val mimeType: String,
    val bitrate: Int,
    val averageBitrate: Int,
    val width: Int,
    val height: Int,
    val fps: Int,
    val audioChannels: Int,
    val audioTrackId: String?,
    val approxDurationMs: Long,
    val isDrc: Boolean,
    val isVoiceBoost: Boolean,
    val isOriginalAudio: Boolean,
) {
    val type: TrackType get() = if (mimeType.startsWith("audio")) TrackType.AUDIO else TrackType.VIDEO
    val formatId: FormatId get() = FormatId(itag, lastModified, xtags)
    val key: String get() = formatId.key
    val codec: String get() = mimeType.substringAfter("codecs=\"", "").substringBefore('"')

    companion object {
        fun parse(o: JsonObject): SabrFormat? {
            val itag = o["itag"]?.jsonPrimitiveOrNull()?.intOrNull ?: return null
            val mime = o["mimeType"]?.jsonPrimitiveOrNull()?.contentOrNull ?: return null
            val xtags = o["xtags"]?.jsonPrimitiveOrNull()?.contentOrNull
            val tags = decodeXtags(xtags)
            val audioTrack = o["audioTrack"] as? JsonObject
            return SabrFormat(
                itag = itag,
                lastModified = o["lastModified"]?.jsonPrimitiveOrNull()?.longOrNull ?: 0,
                xtags = xtags,
                mimeType = mime,
                bitrate = o["bitrate"]?.jsonPrimitiveOrNull()?.intOrNull ?: 0,
                averageBitrate = o["averageBitrate"]?.jsonPrimitiveOrNull()?.intOrNull ?: 0,
                width = o["width"]?.jsonPrimitiveOrNull()?.intOrNull ?: 0,
                height = o["height"]?.jsonPrimitiveOrNull()?.intOrNull ?: 0,
                fps = o["fps"]?.jsonPrimitiveOrNull()?.intOrNull ?: 0,
                audioChannels = o["audioChannels"]?.jsonPrimitiveOrNull()?.intOrNull ?: 0,
                audioTrackId = audioTrack?.get("id")?.jsonPrimitiveOrNull()?.contentOrNull,
                approxDurationMs = o["approxDurationMs"]?.jsonPrimitiveOrNull()?.longOrNull ?: 0,
                isDrc = (o["isDrc"] as? JsonPrimitive)?.contentOrNull == "true" || tags["drc"] == "1",
                isVoiceBoost = tags["vb"] == "1",
                isOriginalAudio = tags["acont"].let { it == null || it == "original" },
            )
        }

        fun parseAll(array: JsonArray?): List<SabrFormat> =
            array.orEmpty().mapNotNull { (it as? JsonObject)?.let(::parse) }

        private fun kotlinx.serialization.json.JsonElement.jsonPrimitiveOrNull(): JsonPrimitive? = this as? JsonPrimitive

        /** `xtags` is a URL-encoded base64 `FormatXTags` message: repeated key/value strings. */
        fun decodeXtags(xtags: String?): Map<String, String> {
            if (xtags.isNullOrEmpty()) return emptyMap()
            return try {
                val raw = URLDecoder.decode(xtags, Charsets.UTF_8)
                val bytes = decodeBase64Lenient(raw)
                val out = LinkedHashMap<String, String>()
                for (f in readFields(bytes)) if (f.number == 1) {
                    var k = ""
                    var v = ""
                    for (kv in readFields(f.asBytes())) when (kv.number) {
                        1 -> k = kv.asString()
                        2 -> v = kv.asString()
                    }
                    out[k] = v
                }
                out
            } catch (_: Exception) {
                emptyMap()
            }
        }
    }
}

/** Base64 of either alphabet, with or without padding (the TypeScript `base64ToU8`). */
fun decodeBase64Lenient(text: String): ByteArray {
    val std = text.replace('-', '+').replace('_', '/')
    val padded = std.padEnd(std.length + (4 - std.length % 4) % 4, '=')
    return Base64.getDecoder().decode(padded)
}

/** Which audio and video format a session asks for. */
data class FormatPreferences(
    val maxHeight: Int = 720,
    val videoCodecPrefixes: List<String> = listOf("avc1", "vp09", "av01"),
    val audioCodecPrefixes: List<String> = listOf("mp4a", "opus"),
    val videoItag: Int? = null,
    val audioItag: Int? = null,
)

object FormatSelector {
    /**
     * Voice-boost audio is unsupported by SABR clients (the server answers with a backoff and no
     * media), so it is never chosen; among the rest the original track at the best bitrate wins.
     */
    fun pickAudio(formats: List<SabrFormat>, prefs: FormatPreferences): SabrFormat? {
        val all = formats.filter { it.type == TrackType.AUDIO && !it.isVoiceBoost }
        prefs.audioItag?.let { itag -> return all.firstOrNull { it.itag == itag } }
        // Stereo first: the surround tracks (itag 256/258) need a decoder a phone speaker cannot use.
        val audio = all.filter { it.audioChannels in 1..2 }.ifEmpty { all }
        return audio.sortedWith(
            compareByDescending<SabrFormat> { it.isOriginalAudio }
                .thenByDescending { !it.isDrc }
                .thenBy { codecRank(it, prefs.audioCodecPrefixes) }
                .thenByDescending { it.averageBitrate.takeIf { b -> b > 0 } ?: it.bitrate },
        ).firstOrNull()
    }

    fun pickVideo(formats: List<SabrFormat>, prefs: FormatPreferences): SabrFormat? {
        val video = formats.filter { it.type == TrackType.VIDEO }
        prefs.videoItag?.let { itag -> return video.firstOrNull { it.itag == itag } }
        val capped = video.filter { it.height <= prefs.maxHeight }.ifEmpty { video }
        return capped.sortedWith(
            compareBy<SabrFormat> { codecRank(it, prefs.videoCodecPrefixes) }
                .thenByDescending { it.height }
                // 60 fps variants of a height come after the 30 fps one.
                .thenBy { it.fps > 30 }
                .thenByDescending { it.bitrate },
        ).firstOrNull()
    }

    private fun codecRank(f: SabrFormat, prefixes: List<String>): Int {
        val i = prefixes.indexOfFirst { f.codec.startsWith(it) || f.mimeType.contains(it) }
        return if (i < 0) prefixes.size else i
    }

    /** The codec numbers of MediaCapabilities, from the mime type (the TypeScript client uses an itag table). */
    fun capabilities(video: SabrFormat?, audio: SabrFormat?): MediaCapabilities? {
        val v = video?.let {
            VideoFormatCapability(
                videoCodec = when {
                    it.codec.startsWith("avc") -> 2
                    it.codec.startsWith("vp09") || it.codec.startsWith("vp9") -> 4
                    it.codec.startsWith("av01") -> 8
                    else -> 0
                },
                maxHeight = it.height,
                maxWidth = it.width,
                maxFramerate = it.fps,
                maxBitrateBps = it.bitrate,
                is10BitSupported = false,
            )
        }
        val a = audio?.let {
            AudioFormatCapability(
                audioCodec = if (it.codec.startsWith("opus")) 3 else 1,
                numChannels = it.audioChannels,
                spatialCapabilityBitmask = 0,
            )
        }
        if (v == null && a == null) return null
        return MediaCapabilities(listOfNotNull(v), listOfNotNull(a))
    }
}
