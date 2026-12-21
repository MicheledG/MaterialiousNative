package it.micheledg.materialious.network.youtube

import it.micheledg.materialious.network.BROWSER_USER_AGENT
import it.micheledg.materialious.network.Fetcher
import java.io.IOException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject

class YouTubeException(message: String, cause: Throwable? = null) : IOException(message, cause)

/** What `/sw.js_data` tells a web client about itself. */
data class WebSession(
    val clientName: String,
    val clientVersion: String,
    val visitorData: String,
    val context: JsonObject,
)

/**
 * The part of YouTube.js a SABR client needs, in Kotlin: a WEB session from `/sw.js_data`, the
 * player script's signature timestamp, and the `/player` call (`src/lib/api/youtubejs/video.ts`
 * does the same through YouTube.js).
 */
class Innertube(
    private val fetcher: Fetcher,
    private val json: Json = Json { ignoreUnknownKeys = true },
    private val userAgent: String = BROWSER_USER_AGENT,
    private val language: String = "en",
    private val region: String = "US",
    private val timeZone: String = "Europe/Rome",
    private val utcOffsetMinutes: Int = 60,
) {
    private val base = "https://www.youtube.com"

    private fun getText(url: String, headers: Map<String, String>): String =
        fetcher.open(url, headers).use { r ->
            val text = r.body.string()
            if (!r.isSuccessful) throw YouTubeException("GET ${url.substringBefore('?')} answered ${r.code}")
            text
        }

    /** `GET /sw.js_data`: visitor data, client version and the rest of the WEB context. */
    fun createSession(): WebSession {
        val visitorId = randomString(11)
        val text = getText(
            "$base/sw.js_data",
            mapOf(
                "Accept-Language" to "en-US",
                "User-Agent" to userAgent,
                "Accept" to "*/*",
                "Referer" to "$base/sw.js",
                "Cookie" to "PREF=tz=${timeZone.replace('/', '.')};VISITOR_INFO1_LIVE=$visitorId;",
            ),
        )
        if (!text.startsWith(")]}'")) throw YouTubeException("Incorrect JSPB formatting in /sw.js_data")
        val data = json.parseToJsonElement(text.substring(5)).jsonArray
        val ytcfg = data[0].jsonArray[2].jsonArray
        val device = ytcfg[0].jsonArray[0].jsonArray

        fun str(i: Int): String? = (device.getOrNull(i) as? JsonPrimitive)?.takeIf { it.isString }?.content
        val configInfo = device.getOrNull(61) as? JsonArray
        val appInstallData = (configInfo?.lastOrNull() as? JsonPrimitive)?.contentOrNull
        val visitorData = str(13) ?: throw YouTubeException("No visitor data in /sw.js_data")
        val clientVersion = str(16) ?: throw YouTubeException("No client version in /sw.js_data")

        val client = buildJsonObject {
            put("hl", str(0) ?: language)
            put("gl", region)
            str(3)?.let { put("remoteHost", it) }
            put("screenDensityFloat", 1)
            put("screenHeightPoints", 1440)
            put("screenPixelDensity", 1)
            put("screenWidthPoints", 2560)
            put("visitorData", visitorData)
            put("clientName", "WEB")
            put("clientVersion", clientVersion)
            str(17)?.let { put("osName", it) }
            str(18)?.let { put("osVersion", it) }
            put("userAgent", userAgent)
            put("platform", "DESKTOP")
            put("clientFormFactor", "UNKNOWN_FORM_FACTOR")
            put("userInterfaceTheme", "USER_INTERFACE_THEME_LIGHT")
            put("timeZone", str(79) ?: timeZone)
            put("originalUrl", base)
            str(11)?.let { put("deviceMake", it) }
            str(12)?.let { put("deviceModel", it) }
            str(86)?.let { put("browserName", it) }
            str(87)?.let { put("browserVersion", it) }
            put("utcOffsetMinutes", utcOffsetMinutes)
            put("memoryTotalKbytes", "8000000")
            str(107)?.let { put("rolloutToken", it) }
            str(103)?.let { put("deviceExperimentId", it) }
            putJsonObject("mainAppWebInfo") {
                put("graftUrl", base)
                put("pwaInstallabilityStatus", "PWA_INSTALLABILITY_STATUS_UNKNOWN")
                put("webDisplayMode", "WEB_DISPLAY_MODE_BROWSER")
                put("isWebNativeShareAvailable", true)
            }
            if (appInstallData != null) putJsonObject("configInfo") { put("appInstallData", appInstallData) }
        }
        val context = buildJsonObject {
            put("client", client)
            putJsonObject("user") {
                put("enableSafetyMode", false)
                put("lockedSafetyMode", false)
            }
            putJsonObject("request") {
                put("useSsl", true)
                put("internalExperimentFlags", JsonArray(emptyList()))
            }
        }
        return WebSession("WEB", clientVersion, visitorData, withConfig(context, visitorData, clientVersion))
    }

    /**
     * `POST /youtubei/v1/config`: YouTube.js asks for the client's config once and writes the hash
     * groups it gets back into the context (`configInfo`), so later requests look like a page that
     * loaded its config. A failure leaves the context as it was.
     */
    private fun withConfig(context: JsonObject, visitorData: String, clientVersion: String): JsonObject {
        return try {
            val body = buildJsonObject { put("context", context) }.toString().toByteArray(Charsets.UTF_8)
            val headers = mapOf(
                "Content-Type" to "application/json",
                "Accept-Language" to "",
                "Accept" to "*/*",
                "Referer" to base,
                "X-Goog-Visitor-Id" to visitorData,
                "X-Origin" to base,
                "X-Youtube-Client-Version" to clientVersion,
                "User-Agent" to userAgent,
                "Origin" to base,
            )
            val text = fetcher.open("$base/youtubei/v1/config?prettyPrint=false", headers, body, "POST").use { r ->
                if (!r.isSuccessful) return context
                r.body.string()
            }
            val group = json.parseToJsonElement(text).jsonObject["responseContext"]?.jsonObject?.get("globalConfigGroup")?.jsonObject
            val cold = group?.get("rawColdConfigGroup")?.jsonObject?.get("configData")
            val coldHash = group?.get("coldHashData")
            val hotHash = group?.get("hotHashData")
            val client = context["client"]!!.jsonObject
            val existing = client["configInfo"] as? JsonObject
            val configInfo = buildJsonObject {
                existing?.forEach { (k, v) -> put(k, v) }
                cold?.let { put("coldConfigData", it) }
                coldHash?.let { put("coldHashData", it) }
                hotHash?.let { put("hotHashData", it) }
            }
            val newClient = JsonObject(client.toMutableMap().also { it["configInfo"] = configInfo })
            JsonObject(context.toMutableMap().also { it["client"] = newClient })
        } catch (_: Exception) {
            context
        }
    }

    /** The current player script's id, from `/iframe_api` (a few hundred bytes, not the script). */
    fun playerId(): String {
        val iframe = getText("$base/iframe_api", mapOf("User-Agent" to userAgent))
        return Regex("""player\\?/([0-9a-fA-F]{8})\\?/""").find(iframe)?.groupValues?.get(1)
            ?: throw YouTubeException("No player id in /iframe_api")
    }

    /** The player script's id (from `/iframe_api`) and its `signatureTimestamp`; downloads the whole script. */
    fun playerScript(): PlayerScript {
        val iframe = getText("$base/iframe_api", mapOf("User-Agent" to userAgent))
        val id = Regex("""player\\?/([0-9a-fA-F]{8})\\?/""").find(iframe)?.groupValues?.get(1)
            ?: throw YouTubeException("No player id in /iframe_api")
        val url = "$base/s/player/$id/player_es6.vflset/en_US/base.js"
        val js = getText(url, mapOf("User-Agent" to userAgent))
        val sts = Regex("""signatureTimestamp:(\d+)""").find(js)?.groupValues?.get(1)?.toInt()
            ?: throw YouTubeException("No signatureTimestamp in the player script")
        return PlayerScript(id, url, sts, js)
    }

    /**
     * `POST /youtubei/v1/player` for a watch page, as YouTube.js sends it. Returns the raw text so
     * a caller can record it.
     */
    fun playerResponseText(session: WebSession, videoId: String, signatureTimestamp: Int, reloadToken: String? = null): String {
        val body = buildJsonObject {
            put("videoId", videoId)
            put("racyCheckOk", true)
            put("contentCheckOk", true)
            putJsonObject("playbackContext") {
                putJsonObject("contentPlaybackContext") { put("signatureTimestamp", signatureTimestamp) }
                // A server-requested reload carries back the token it asked with.
                if (reloadToken != null) {
                    putJsonObject("reloadPlaybackContext") { putJsonObject("reloadPlaybackParams") { put("token", reloadToken) } }
                }
            }
            put("context", session.context)
        }.toString().toByteArray(Charsets.UTF_8)
        val headers = mapOf(
            "Content-Type" to "application/json",
            "Accept" to "*/*",
            "Accept-Language" to "*",
            "X-Goog-Visitor-Id" to session.visitorData,
            "X-Youtube-Client-Version" to session.clientVersion,
            "X-Youtube-Client-Name" to "1",
            "User-Agent" to userAgent,
            "Origin" to base,
        )
        return fetcher.open("$base/youtubei/v1/player?prettyPrint=false&alt=json", headers, body, "POST").use { r ->
            val text = r.body.string()
            if (!r.isSuccessful) throw YouTubeException("POST /youtubei/v1/player answered ${r.code}")
            text
        }
    }

    /**
     * `POST /youtubei/v1/<endpoint>` with the session's context and [fields] (`videoId`, `query`, `browseId`...), as YouTube.js
     * sends it. The answer is the raw JSON object; an error status throws [YouTubeException].
     */
    fun call(session: WebSession, endpoint: String, fields: Map<String, JsonElement>): JsonObject {
        val body = buildJsonObject {
            fields.forEach { (k, v) -> put(k, v) }
            put("context", session.context)
        }.toString().toByteArray(Charsets.UTF_8)
        val headers = mapOf(
            "Content-Type" to "application/json",
            "Accept" to "*/*",
            "Accept-Language" to "*",
            "X-Goog-Visitor-Id" to session.visitorData,
            "X-Youtube-Client-Version" to session.clientVersion,
            "X-Youtube-Client-Name" to "1",
            "User-Agent" to userAgent,
            "Origin" to base,
        )
        val text = fetcher.open("$base/youtubei/v1/$endpoint?prettyPrint=false&alt=json", headers, body, "POST").use { r ->
            val answer = r.body.string()
            if (!r.isSuccessful) throw YouTubeException("POST /youtubei/v1/$endpoint answered ${r.code}")
            answer
        }
        return parse(text)
    }

    fun parse(text: String): JsonObject = json.parseToJsonElement(text).jsonObject

    private fun randomString(length: Int): String {
        val alphabet = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_"
        return buildString { repeat(length) { append(alphabet[java.security.SecureRandom().nextInt(alphabet.length)]) } }
    }
}

data class PlayerScript(val id: String, val url: String, val signatureTimestamp: Int, val source: String)
