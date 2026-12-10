package it.micheledg.materialious.player.playback

import it.micheledg.materialious.sabr.PlayerResponse
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** Removes what makes a saved player response personal or live: addresses, tokens, visitor data. */
object Scrub {
    private val secretKeys = setOf(
        "url", "signatureCipher", "serverAbrStreamingUrl", "videoPlaybackUstreamerConfig", "visitorData",
        "poToken", "trackingParams", "clickTrackingParams", "serviceTrackingParams", "hlsManifestUrl", "dashManifestUrl",
    )

    fun response(response: PlayerResponse): String = scrub(response.raw, null).toString()

    private fun scrub(e: JsonElement, key: String?): JsonElement = when (e) {
        is JsonObject -> JsonObject(e.mapValues { (k, v) -> scrub(v, k) }.filterKeys { it !in setOf("playbackTracking", "storyboards", "heartbeatParams", "attestation") })
        is JsonArray -> JsonArray(e.map { scrub(it, key) })
        is JsonPrimitive -> when {
            key == "baseUrl" -> JsonPrimitive(e.content.substringBefore('?') + "?" + e.content.substringAfter('?', "").split('&').filter { it.startsWith("lang=") || it.startsWith("kind=") || it.startsWith("v=") }.joinToString("&"))
            key in secretKeys -> JsonPrimitive("scrubbed")
            else -> e
        }
        JsonNull -> e
    }
}
