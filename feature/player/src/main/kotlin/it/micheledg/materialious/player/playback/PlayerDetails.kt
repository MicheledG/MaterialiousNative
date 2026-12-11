package it.micheledg.materialious.player.playback

import it.micheledg.materialious.player.captions.CaptionTrackInfo
import it.micheledg.materialious.sabr.PlayerResponse
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive

private fun JsonObject.obj(key: String): JsonObject? = this[key] as? JsonObject
private fun JsonObject.str(key: String): String? = (this[key] as? kotlinx.serialization.json.JsonPrimitive)?.contentOrNull

val PlayerResponse.title: String? get() = raw.obj("videoDetails")?.str("title")
val PlayerResponse.author: String? get() = raw.obj("videoDetails")?.str("author")
val PlayerResponse.shortDescription: String? get() = raw.obj("videoDetails")?.str("shortDescription")
val PlayerResponse.isPostLive: Boolean get() = raw.obj("videoDetails")?.str("isPostLiveDvr") == "true"
val PlayerResponse.hlsManifestUrl: String? get() = raw.obj("streamingData")?.str("hlsManifestUrl")
val PlayerResponse.dashManifestUrl: String? get() = raw.obj("streamingData")?.str("dashManifestUrl")

/** `captions.playerCaptionsTracklistRenderer.captionTracks`, empty when the video has none. */
val PlayerResponse.captionTracks: List<CaptionTrackInfo>
    get() {
        val renderer = raw.obj("captions")?.obj("playerCaptionsTracklistRenderer") ?: return emptyList()
        val translatable = (renderer["translationLanguages"] as? JsonArray)?.isNotEmpty() == true
        return (renderer["captionTracks"] as? JsonArray).orEmpty().mapNotNull { t ->
            val o = t as? JsonObject ?: return@mapNotNull null
            val url = o.str("baseUrl") ?: return@mapNotNull null
            val name = o.obj("name")?.str("simpleText")
                ?: (o.obj("name")?.get("runs") as? JsonArray)?.mapNotNull { (it as? JsonObject)?.str("text") }?.joinToString("")
                ?: o.str("languageCode") ?: ""
            CaptionTrackInfo(
                baseUrl = url,
                languageCode = o.str("languageCode") ?: return@mapNotNull null,
                name = name,
                isAuto = o.str("kind") == "asr",
                isTranslatable = o.str("isTranslatable") == "true" && translatable,
            )
        }
    }

/** The id of the default audio track (`en.4`), whose prefix is the spoken language. */
val PlayerResponse.defaultAudioTrackId: String?
    get() = formats.firstOrNull { it.audioTrackId != null && it.isOriginalAudio }?.audioTrackId
