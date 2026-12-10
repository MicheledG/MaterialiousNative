package it.micheledg.materialious.sabr

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull

/** The parts of a raw `/player` response SABR playback reads. */
class PlayerResponse(val raw: JsonObject) {
    val playabilityStatus: String? get() = raw["playabilityStatus"]?.jsonObject?.get("status")?.jsonPrimitive?.contentOrNull
    val playabilityReason: String? get() = raw["playabilityStatus"]?.jsonObject?.get("reason")?.jsonPrimitive?.contentOrNull
    private val streaming: JsonObject? get() = raw["streamingData"] as? JsonObject
    val serverAbrStreamingUrl: String? get() = streaming?.get("serverAbrStreamingUrl")?.jsonPrimitive?.contentOrNull
    val formats: List<SabrFormat> get() = SabrFormat.parseAll(streaming?.get("adaptiveFormats") as? kotlinx.serialization.json.JsonArray)
    val hasManifest: Boolean
        get() = streaming?.get("dashManifestUrl") != null || streaming?.get("hlsManifestUrl") != null
    val visitorData: String? get() = (raw["responseContext"] as? JsonObject)?.get("visitorData")?.jsonPrimitive?.contentOrNull
    val videoId: String? get() = (raw["videoDetails"] as? JsonObject)?.get("videoId")?.jsonPrimitive?.contentOrNull
    val lengthSeconds: Long?
        get() = (raw["videoDetails"] as? JsonObject)?.get("lengthSeconds")?.jsonPrimitive?.longOrNull
    val isLive: Boolean
        get() = (raw["videoDetails"] as? JsonObject)?.get("isLive")?.jsonPrimitive?.contentOrNull == "true"

    /** `video_playback_ustreamer_config`, base64 as YouTube sends it. */
    val ustreamerConfig: ByteArray?
        get() {
            val text = (((raw["playerConfig"] as? JsonObject)?.get("mediaCommonConfig") as? JsonObject)
                ?.get("mediaUstreamerRequestConfig") as? JsonObject)
                ?.get("videoPlaybackUstreamerConfig")?.jsonPrimitive?.contentOrNull ?: return null
            return decodeBase64Lenient(text)
        }

    /** Whether the response carries what SABR playback needs (see `playerResponseRetry.ts`). */
    val isUsable: Boolean
        get() {
            if (playabilityStatus != "OK") return false
            if (streaming == null) return false
            if (hasManifest) return true
            return !serverAbrStreamingUrl.isNullOrEmpty() && formats.isNotEmpty()
        }

    companion object {
        fun parse(text: String, json: Json = Json { ignoreUnknownKeys = true }): PlayerResponse =
            PlayerResponse(json.parseToJsonElement(text).jsonObject)

        /**
         * Asks again, with a fresh request each time, when YouTube answers a response that cannot
         * start playback (OK but no streams). Any other playability status is returned at once, so a
         * video that is really unavailable reports why; only a throw on the last attempt is rethrown.
         */
        fun fetchWithRetry(
            attempts: Int = 3,
            clock: SabrClock = SabrClock.System,
            fetch: () -> PlayerResponse,
        ): PlayerResponse {
            for (attempt in 1..maxOf(1, attempts)) {
                var response: PlayerResponse? = null
                var failure: Exception? = null
                try {
                    response = fetch()
                    if (response.isUsable) return response
                    // Asking again helps when YouTube answered OK without streams; a bot check or a
                    // refusal stays the same and every extra request counts against the load budget.
                    if (response.playabilityStatus != "OK") return response
                } catch (e: Exception) {
                    failure = e
                }
                if (attempt >= attempts) return response ?: throw failure!!
                clock.sleep(400L * attempt)
            }
            error("unreachable")
        }
    }
}
