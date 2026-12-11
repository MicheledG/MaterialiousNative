package it.micheledg.materialious.network

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request

@Serializable
data class Thumbnail(val quality: String? = null, val url: String = "", val width: Int = 0, val height: Int = 0)

/** One video of an Invidious list (feed, popular, search); the fields the cards need. */
@Serializable
data class FeedVideo(
    val type: String = "video",
    val videoId: String,
    val title: String = "",
    val author: String = "",
    val authorId: String = "",
    val authorThumbnails: List<Thumbnail> = emptyList(),
    val videoThumbnails: List<Thumbnail> = emptyList(),
    val lengthSeconds: Int = 0,
    val viewCount: Long? = null,
    val published: Long = 0,
    val publishedText: String = "",
    val liveNow: Boolean = false,
    val isUpcoming: Boolean = false,
    val premiereTimestamp: Long? = null,
) {
    /** This instance labels every feed item `shortVideo`, long ones included, so the length decides too. */
    val isShort: Boolean
        get() = ShortRule.isShort(type, title, lengthSeconds, liveNow, isUpcoming, premiereTimestamp)
}

/**
 * The web's `isShortItem` (`src/lib/filtering/shorts.ts`): no length, or `shortVideo` up to a minute, or
 * `#shorts` in the title up to three minutes. Live, upcoming and premiere items never count.
 */
object ShortRule {
    const val MAX_SECONDS = 60
    const val HASHTAG_MAX_SECONDS = 180
    private val HASHTAG = Regex("""(^|[\s(\[])#shorts?(?![\p{L}\p{N}_])""", RegexOption.IGNORE_CASE)

    fun isShort(type: String, title: String, lengthSeconds: Int, liveNow: Boolean = false, isUpcoming: Boolean = false, premiereTimestamp: Long? = null): Boolean {
        if (type == "stream" || liveNow || isUpcoming || (premiereTimestamp ?: 0L) != 0L) return false
        if (lengthSeconds == 0) return true
        if (type == "shortVideo" && lengthSeconds <= MAX_SECONDS) return true
        return lengthSeconds <= HASHTAG_MAX_SECONDS && HASHTAG.containsMatchIn(title)
    }
}

@Serializable
data class FeedResponse(val notifications: List<FeedVideo> = emptyList(), val videos: List<FeedVideo> = emptyList())

/**
 * Invidious as the household instance serves it: `/api/v1/auth/feed` answers a linked account's SID
 * (the gate turns `X-Invidious-SID` into the cookie Invidious reads), the other `/api/v1/` routes need
 * the Materialious session, sent as a bearer to this origin only (`src/lib/api/sessionBearer.ts`).
 */
class InvidiousClient(
    instance: String,
    private val backendOrigin: String,
    private val sessionToken: String?,
    private val link: InvidiousLink?,
    private val http: OkHttpClient = BackendClient.defaultHttpClient(),
    private val json: Json = Json { ignoreUnknownKeys = true; coerceInputValues = true },
) {
    val instance: String = instance.trimEnd('/')

    private fun request(path: String, params: Map<String, String>, authed: Boolean): Request {
        val url = "$instance/api/v1/$path".toHttpUrl().newBuilder().also { b -> params.forEach { (k, v) -> b.addQueryParameter(k, v) } }.build()
        val b = Request.Builder().url(url)
        val sid = authed && link != null && link.token.startsWith("SID=")
        // The gate hands `Authorization` on to Invidious for `/api/v1/auth/`, which would read the
        // Materialious session as an API token and refuse it: with a SID the bearer stays home.
        if (!sid && BackendClient.sameOrigin(instance, backendOrigin)) sessionToken?.let { b.header("Authorization", "Bearer $it") }
        if (sid) b.header("X-Invidious-SID", link!!.token)
        else if (authed && link != null) b.header("Authorization", "Bearer ${link.token}")
        return b.build()
    }

    /** One page of the linked account's subscriptions feed. Throws [BackendException] on a refusal. */
    fun feed(page: Int, maxResults: Int = 30): List<FeedVideo> {
        if (link == null) throw BackendException("No Invidious account is linked", 0)
        val req = request("auth/feed", mapOf("max_results" to maxResults.toString(), "page" to page.toString()), authed = true)
        http.newCall(req).execute().use { r ->
            val text = r.body.string()
            if (!r.isSuccessful) throw BackendException("GET /api/v1/auth/feed answered ${r.code}", r.code)
            val f = json.decodeFromString(FeedResponse.serializer(), text)
            // Invidious puts the unwatched videos under `notifications` and the rest under `videos`.
            return (f.notifications + f.videos).distinctBy { it.videoId }
        }
    }
}
