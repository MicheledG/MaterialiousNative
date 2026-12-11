package it.micheledg.materialious.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.ConcurrentHashMap

/** What the community replaced a video's title and thumbnail with; either may be absent. */
data class DeArrowBranding(val title: String?, val thumbnailUrl: String?) {
    val isEmpty: Boolean get() = title == null && thumbnailUrl == null
}

/**
 * DeArrow (`/api/branding`), asked the way the web client asks: a title or thumbnail counts when it is locked, has
 * positive votes, or is not the original. The answers are kept for the session, failures included, so a list scrolling
 * back does not ask again.
 */
class DeArrowClient(
    private val http: OkHttpClient,
    private val instance: String,
    private val thumbnailInstance: String,
    /** False: titles only, the thumbnail is left as it is. */
    private val thumbnails: Boolean,
) {
    // A ConcurrentHashMap takes no null values, so "nothing found" is kept as an empty branding.
    private val cache = ConcurrentHashMap<String, DeArrowBranding>()
    private val gate = Semaphore(4)

    suspend fun branding(videoId: String): DeArrowBranding? {
        cache[videoId]?.let { return it.takeUnless { b -> b.isEmpty } }
        val result = gate.withPermit { withContext(Dispatchers.IO) { fetch(videoId) } }
        cache[videoId] = result ?: DeArrowBranding(null, null)
        return result
    }

    private fun fetch(videoId: String): DeArrowBranding? = runCatching {
        val url = "${instance.trimEnd('/')}/api/branding".toHttpUrl().newBuilder().addQueryParameter("videoID", videoId).build()
        http.newCall(Request.Builder().url(url).build()).execute().use { r ->
            if (!r.isSuccessful) null else parse(r.body.string(), videoId, thumbnailInstance, thumbnails)
        }
    }.getOrNull()

    companion object {
        fun parse(body: String, videoId: String, thumbnailInstance: String, thumbnails: Boolean): DeArrowBranding? {
            val o = runCatching { Json.parseToJsonElement(body).jsonObject }.getOrNull() ?: return null
            fun accepted(e: JsonObject): Boolean =
                e["locked"]?.jsonPrimitive?.booleanOrNull == true || (e["votes"]?.jsonPrimitive?.intOrNull ?: 0) > 0 || e["original"]?.jsonPrimitive?.booleanOrNull == false
            val title = (o["titles"] as? JsonArray).orEmpty().firstNotNullOfOrNull { t ->
                val x = t as? JsonObject ?: return@firstNotNullOfOrNull null
                if (accepted(x)) x["title"]?.jsonPrimitive?.contentOrNull?.replace(">", "")?.trim()?.takeIf { it.isNotEmpty() } else null
            }
            val thumbnail = if (!thumbnails) null else (o["thumbnails"] as? JsonArray).orEmpty().firstNotNullOfOrNull { t ->
                val x = t as? JsonObject ?: return@firstNotNullOfOrNull null
                val time = x["timestamp"]?.jsonPrimitive?.doubleOrNull
                if (time != null && accepted(x)) {
                    "${thumbnailInstance.trimEnd('/')}/api/v1/getThumbnail".toHttpUrl().newBuilder()
                        .addQueryParameter("videoID", videoId).addQueryParameter("time", time.toString()).build().toString()
                } else null
            }
            return DeArrowBranding(title, thumbnail).takeUnless { it.isEmpty }
        }
    }
}
