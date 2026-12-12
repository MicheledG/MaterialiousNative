package it.micheledg.materialious.network

import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

/** What a video can be cast as: the address a Chromecast fetches, or why there is none. */
sealed class CastSource {
    data class Playable(val manifestUrl: String, val mimeType: String = "application/dash+xml") : CastSource()
    /** The server has no instance configured for casting, so no video can be. */
    object NotConfigured : CastSource()
    /** The instance serves no plain manifest for this video: a SABR-only or unavailable one. */
    object NotCastable : CastSource()
}

/**
 * The ticketed manifests the backend serves to a cast receiver, which has no session
 * (`/api/castTicket` mints, `/api/castMedia/manifest` serves; see the web player's casting).
 */
class CastMedia(private val backend: BackendClient) {
    private val jsonType = "application/json".toMediaType()

    /**
     * The manifest of [videoId] on [instance] (the Invidious address of the profile) as a receiver
     * can fetch it. The manifest is fetched once here, so a video the instance cannot serve shows
     * as not castable instead of failing on the TV.
     */
    fun source(videoId: String, instance: String): CastSource {
        val origin = runCatching { instance.toHttpUrl() }.getOrNull()?.let { "${it.scheme}://${it.host}${if (it.port != defaultPort(it.scheme)) ":${it.port}" else ""}" } ?: return CastSource.NotCastable
        val body = buildJsonObject { put("videoId", videoId); put("instance", origin) }.toString().toRequestBody(jsonType)
        val mint = Request.Builder().url(backend.baseUrl + "/api/castTicket").post(body).apply {
            backend.sessionToken?.let { header("Authorization", "Bearer $it") }
        }.build()
        val ticket = backend.http.newCall(mint).execute().use { r ->
            // 404: nothing is configured; 400: this instance is not the configured one.
            if (r.code == 404) return CastSource.NotConfigured
            if (r.code == 400) return CastSource.NotCastable
            if (!r.isSuccessful) throw BackendException("castTicket answered ${r.code}", r.code)
            kotlinx.serialization.json.Json.parseToJsonElement(r.body.string()).jsonObject["ticket"]?.jsonPrimitive?.contentOrNull
        } ?: return CastSource.NotCastable

        val url = (backend.baseUrl + "/api/castMedia/manifest/${java.net.URLEncoder.encode(videoId, "UTF-8")}/${java.net.URLEncoder.encode(ticket, "UTF-8")}").toHttpUrl().newBuilder()
            .addQueryParameter("u", "$origin/api/manifest/dash/id/$videoId")
            .addQueryParameter("o", origin)
            .build()
        // The receiver sends no credentials: neither does this check.
        val probe = Request.Builder().url(url).get().build()
        val playable = backend.http.newBuilder().build().newCall(probe).execute().use { r ->
            r.isSuccessful && r.body.string().contains("<MPD")
        }
        return if (playable) CastSource.Playable(url.toString()) else CastSource.NotCastable
    }

    private fun defaultPort(scheme: String) = if (scheme == "https") 443 else 80
}
