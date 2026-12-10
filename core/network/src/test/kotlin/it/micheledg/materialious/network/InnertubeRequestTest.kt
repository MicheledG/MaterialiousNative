package it.micheledg.materialious.network

import it.micheledg.materialious.network.youtube.Innertube
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * What the Kotlin session sends to YouTube, compared with what YouTube.js sends for the same
 * inputs (captured once with a recording `fetch`, see docs/NATIVE-ANDROID.md): the same calls in
 * the same order, the same headers, and a context with the same fields in the same order.
 */
class InnertubeRequestTest {
    private class Sent(val method: String, val url: String, val headers: Map<String, String>, val body: String)

    /** The device-info array of `/sw.js_data`, with only the indices the session reads. */
    private val swData: String = run {
        val device = MutableList<Any?>(110) { null }
        device[0] = "it"; device[1] = "IT"; device[3] = "203.0.113.9"; device[11] = ""; device[12] = ""
        device[13] = "VISITORDATA%3D"; device[16] = "2.20261206.00.00"; device[17] = "X11"; device[18] = ""
        device[61] = listOf("CONFIGINFO", "APPINSTALL"); device[79] = "Europe/Rome"
        device[86] = "Chrome"; device[87] = "131.0.0.0"; device[103] = "EXPID"; device[107] = "ROLLOUT"
        fun enc(v: Any?): String = when (v) {
            null -> "null"
            is String -> "\"$v\""
            is List<*> -> v.joinToString(",", "[", "]") { enc(it) }
            else -> v.toString()
        }
        ")]}'\n" + enc(listOf(listOf("yt.sw.adr", null, listOf(listOf(device), "AIzaKEY"))))
    }

    private fun fetcher(sent: MutableList<Sent>, configBody: String): Fetcher {
        val counter = AtomicInteger()
        val client = OkHttpClient.Builder().addInterceptor(Interceptor { chain ->
            val req = chain.request()
            val buf = Buffer()
            req.body?.writeTo(buf)
            sent += Sent(req.method, req.url.toString(), req.headers.toMultimap().mapValues { it.value.first() }, buf.readUtf8())
            counter.incrementAndGet()
            val text = when {
                req.url.encodedPath == "/sw.js_data" -> swData
                req.url.encodedPath.endsWith("/config") -> configBody
                else -> """{"playabilityStatus":{"status":"OK"}}"""
            }
            Response.Builder().request(req).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                .body(text.toResponseBody("application/json".toMediaType())).build()
        }).build()
        return DirectFetcher(client)
    }

    @Test
    fun `a session asks sw js_data, then config, then the player, like YouTube JS`() {
        val sent = ArrayList<Sent>()
        val yt = Innertube(fetcher(sent, """{"responseContext":{"globalConfigGroup":{"rawColdConfigGroup":{"configData":"COLD"},"coldHashData":"CH","hotHashData":"HH"}}}"""))
        val session = yt.createSession()
        yt.playerResponseText(session, "VID12345678", 20794)

        assertEquals(listOf("GET /sw.js_data", "POST /youtubei/v1/config", "POST /youtubei/v1/player"), sent.map { "${it.method} ${java.net.URI(it.url).path}" })
        assertEquals("prettyPrint=false&alt=json", java.net.URI(sent[2].url).query)

        val sw = sent[0].headers
        assertEquals("PREF=tz=Europe.Rome;VISITOR_INFO1_LIVE=" + sw.getValue("cookie").substringAfter("VISITOR_INFO1_LIVE=").trimEnd(';') + ";", sw.getValue("cookie"))
        assertEquals("https://www.youtube.com/sw.js", sw.getValue("referer"))

        val player = sent[2]
        assertEquals("VISITORDATA%3D", player.headers.getValue("x-goog-visitor-id"))
        assertEquals("1", player.headers.getValue("x-youtube-client-name"))
        assertEquals("2.20261206.00.00", player.headers.getValue("x-youtube-client-version"))
        assertEquals("*", player.headers.getValue("accept-language"))
        assertEquals("https://www.youtube.com", player.headers.getValue("origin"))
        assertTrue("no cookie on the player request", !player.headers.containsKey("cookie"))

        val body = Json.parseToJsonElement(player.body).jsonObject
        assertEquals(listOf("videoId", "racyCheckOk", "contentCheckOk", "playbackContext", "context"), body.keys.toList())
        assertEquals("20794", body["playbackContext"]!!.jsonObject["contentPlaybackContext"]!!.jsonObject["signatureTimestamp"]!!.jsonPrimitive.content)
        val client = body["context"]!!.jsonObject["client"]!!.jsonObject
        assertEquals(
            listOf(
                "hl", "gl", "remoteHost", "screenDensityFloat", "screenHeightPoints", "screenPixelDensity", "screenWidthPoints",
                "visitorData", "clientName", "clientVersion", "osName", "osVersion", "userAgent", "platform", "clientFormFactor",
                "userInterfaceTheme", "timeZone", "originalUrl", "deviceMake", "deviceModel", "browserName", "browserVersion",
                "utcOffsetMinutes", "memoryTotalKbytes", "rolloutToken", "deviceExperimentId", "mainAppWebInfo", "configInfo",
            ),
            client.keys.toList(),
        )
        assertEquals("it", client["hl"]!!.jsonPrimitive.content)
        // The config call's hash groups end up in configInfo, after appInstallData.
        val info = client["configInfo"]!!.jsonObject
        assertEquals(listOf("appInstallData", "coldConfigData", "coldHashData", "hotHashData"), info.keys.toList())
        assertEquals("APPINSTALL", info["appInstallData"]!!.jsonPrimitive.content)
        assertEquals("COLD", info["coldConfigData"]!!.jsonPrimitive.content)
    }

    @Test
    fun `a failed config call leaves the context as it was`() {
        val sent = ArrayList<Sent>()
        val yt = Innertube(fetcher(sent, "not json"))
        val client = yt.createSession().context["client"]!!.jsonObject
        assertEquals(listOf("appInstallData"), client["configInfo"]!!.jsonObject.keys.toList())
        assertEquals(3, Json.parseToJsonElement("[1,2,3]").jsonArray.size)
    }
}
