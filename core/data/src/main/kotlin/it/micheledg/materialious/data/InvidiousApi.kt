package it.micheledg.materialious.data

import it.micheledg.materialious.network.BackendClient
import it.micheledg.materialious.network.BackendException
import it.micheledg.materialious.network.Storyboard
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

/** The Invidious account linked to the profile (the `authToken` setting): a `SID=` cookie value or a bearer token. */
data class InvidiousAuth(val token: String, val instance: String? = null)

/**
 * Where and as whom Invidious is asked. [instance] is the Invidious origin; when it is the backend's own
 * origin (the household gate) the Materialious session goes along as a bearer, and only then.
 */
data class InvidiousConfig(
    val instance: String,
    val backendOrigin: String,
    val sessionToken: String?,
    val link: InvidiousAuth? = null,
    /** Content region (`region` query), null for the instance default. */
    val region: String? = null,
    /** Language tag for translated text (`hl` query), null for the instance default. */
    val language: String? = null,
)

/** Everything a browsing screen reads from or writes to Invidious. Every call may throw [BackendException] or an IOException. */
interface InvidiousApi {
    suspend fun search(query: String, filters: SearchFilters, page: Int): List<SearchItem>
    suspend fun suggestions(query: String): List<String>
    suspend fun channel(channelId: String): ChannelDetails

    /** The channel id behind a YouTube path such as `@handle`, `c/name` or `user/name`; `null` when unknown. Throws when the server was not reached. */
    suspend fun resolveChannel(path: String): String? = null
    suspend fun channelVideos(channelId: String, tab: ChannelTab, sort: ChannelSort, continuation: String?): Paged<VideoItem>
    suspend fun channelPlaylists(channelId: String, continuation: String?): Paged<PlaylistItem>
    suspend fun video(videoId: String): VideoDetails

    /** The instance's popular list; Invidious may have it switched off (403), and an old fake has none. */
    suspend fun popular(): List<VideoItem> = emptyList()

    /** The instance's trending list. */
    suspend fun trending(): List<VideoItem> = emptyList()

    /** The sprite sheets of small frames the seek preview is cut from; empty when the video has none. */
    suspend fun storyboards(videoId: String): List<Storyboard> = emptyList()
    suspend fun comments(videoId: String, sort: CommentSort, continuation: String?): CommentsPage
    suspend fun playlist(playlistId: String, page: Int): PlaylistDetails

    /** Needs the link. */
    suspend fun personalPlaylists(): List<PlaylistDetails>
    suspend fun createPlaylist(title: String, privacy: PlaylistPrivacy): String
    /** [privacy] and [description] left null stay as they are on the server. */
    suspend fun renamePlaylist(playlistId: String, title: String, privacy: PlaylistPrivacy? = null, description: String? = null)
    suspend fun deletePlaylist(playlistId: String)
    suspend fun addToPlaylist(playlistId: String, videoId: String)
    suspend fun removeFromPlaylist(playlistId: String, indexId: String)
    suspend fun subscriptions(): List<Subscription>
    suspend fun subscribe(channelId: String)
    suspend fun unsubscribe(channelId: String)
}

class HttpInvidiousApi(
    private val config: InvidiousConfig,
    private val http: OkHttpClient = BackendClient.defaultHttpClient(),
    private val json: Json = Json { ignoreUnknownKeys = true; coerceInputValues = true },
) : InvidiousApi {
    private val instance = config.instance.trimEnd('/')
    private val bearerToBackend = BackendClient.sameOrigin(instance, config.backendOrigin)

    private fun url(path: String, params: List<Pair<String, String>> = emptyList()) =
        "$instance/api/v1/$path".toHttpUrl().newBuilder().apply {
            params.forEach { (k, v) -> addQueryParameter(k, v) }
            config.region?.let { addQueryParameter("region", it) }
            config.language?.let { addQueryParameter("hl", it) }
        }.build()

    private fun request(path: String, params: List<Pair<String, String>> = emptyList(), authed: Boolean = false, method: String = "GET", body: JsonObject? = null): Request {
        val b = Request.Builder().url(url(path, params))
        val link = if (authed) config.link ?: throw BackendException("No Invidious account is linked", 0) else null
        val sid = link != null && link.token.startsWith("SID=")
        // The gate hands `Authorization` on to Invidious for `/api/v1/auth/`, which would read the Materialious
        // session as an API token and answer 401: with a SID the session bearer stays home (as in InvidiousClient.feed).
        if (bearerToBackend && !sid) config.sessionToken?.let { b.header("Authorization", "Bearer $it") }
        if (link != null) {
            if (sid) b.header("X-Invidious-SID", link.token) else b.header("Authorization", "Bearer ${link.token}")
        }
        b.method(method, body?.toString()?.toRequestBody("application/json".toMediaType()) ?: if (method == "GET" || method == "HEAD") null else ByteArray(0).toRequestBody("application/json".toMediaType()))
        return b.build()
    }

    private suspend fun text(req: Request): String = withContext(Dispatchers.IO) {
        http.newCall(req).execute().use { r ->
            val t = r.body.string()
            if (!r.isSuccessful) throw BackendException("${req.method} ${req.url.encodedPath} answered ${r.code}", r.code)
            t
        }
    }

    /** Parsing runs off the caller's thread, which is the screen's. */
    private suspend fun element(req: Request): JsonElement = text(req).let { withContext(Dispatchers.Default) { json.parseToJsonElement(it) } }

    private suspend fun <T> parsed(req: Request, parse: (JsonElement) -> T): T {
        val body = text(req)
        return withContext(Dispatchers.Default) { parse(json.parseToJsonElement(body)) }
    }

    override suspend fun search(query: String, filters: SearchFilters, page: Int): List<SearchItem> {
        val params = buildList {
            add("q" to query)
            add("page" to page.toString())
            add("type" to filters.type.query)
            if (filters.date != SearchDate.Any) add("date" to filters.date.query)
            if (filters.duration != SearchDuration.Any) add("duration" to filters.duration.query)
            if (filters.sort != SearchSort.Relevance) add("sort_by" to filters.sort.query)
        }
        return parsed(request("search", params)) { parseSearch(it.jsonArray) }
    }

    override suspend fun suggestions(query: String): List<String> =
        element(request("search/suggestions", listOf("q" to query))).jsonObject["suggestions"]?.jsonArray?.map { it.jsonPrimitive.content }.orEmpty()

    override suspend fun storyboards(videoId: String): List<Storyboard> =
        Storyboard.parse(element(request("storyboards/$videoId")))

    override suspend fun channel(channelId: String): ChannelDetails =
        parsed(request("channels/$channelId")) { json.decodeFromJsonElement(ChannelDetails.serializer(), it) }

    override suspend fun resolveChannel(path: String): String? =
        try {
            element(request("resolveurl", listOf("url" to "https://www.youtube.com/$path"))).jsonObject["ucid"]?.jsonPrimitive?.content
        } catch (e: Exception) {
            // A lookup given up is not one that found nothing: the blocking call may also end it as a failed one.
            currentCoroutineContext().ensureActive()
            // Invidious answers a name it does not know with several codes; these three come from the way there.
            if (if (e is BackendException) e.code in 502..504 else e is java.io.IOException) throw e
            null
        }

    override suspend fun channelVideos(channelId: String, tab: ChannelTab, sort: ChannelSort, continuation: String?): Paged<VideoItem> {
        val route = tab.route ?: throw IllegalArgumentException("$tab has no list")
        val params = buildList {
            continuation?.let { add("continuation" to it) }
            // Shorts and live streams take the same sort parameter the web client sends.
            if (sort != ChannelSort.Newest) add("sort_by" to sort.query)
        }
        return parsed(request("channels/$channelId/$route", params)) {
            val o = it.jsonObject
            Paged(parseVideos(o["videos"]), o["continuation"]?.jsonPrimitive?.contentOrNull?.takeIf { c -> c.isNotEmpty() })
        }
    }

    override suspend fun channelPlaylists(channelId: String, continuation: String?): Paged<PlaylistItem> {
        val params = continuation?.let { listOf("continuation" to it) }.orEmpty()
        val o = element(request("channels/$channelId/playlists", params)).jsonObject
        val items = o["playlists"]?.jsonArray.orEmpty().mapNotNull { runCatching { json.decodeFromJsonElement(PlaylistItem.serializer(), it) }.getOrNull() }
        return Paged(items, o["continuation"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotEmpty() })
    }

    override suspend fun video(videoId: String): VideoDetails {
        return parsed(request("videos/$videoId", listOf("local" to "false"))) {
            val o = it.jsonObject
            // One unreadable related item must not take the whole page down: read them one by one, like every list.
            val details = json.decodeFromJsonElement(VideoDetails.serializer(), JsonObject(o - "recommendedVideos"))
            details.copy(recommendedVideos = parseVideos(o["recommendedVideos"]))
        }
    }

    override suspend fun popular(): List<VideoItem> = parsed(request("popular")) { parseVideos(it) }

    override suspend fun trending(): List<VideoItem> = parsed(request("trending")) { parseVideos(it) }

    override suspend fun comments(videoId: String, sort: CommentSort, continuation: String?): CommentsPage {
        val params = buildList {
            add("sort_by" to sort.query)
            continuation?.let { add("continuation" to it) }
        }
        return parsed(request("comments/$videoId", params)) { commentsPage(it.jsonObject) }
    }

    private fun commentsPage(o: JsonObject): CommentsPage {
        return CommentsPage(
            commentCount = o["commentCount"]?.jsonPrimitive?.contentOrNull?.toLongOrNull() ?: 0,
            comments = o["comments"]?.jsonArray.orEmpty().mapNotNull { runCatching { json.decodeFromJsonElement(Comment.serializer(), it) }.getOrNull() },
            continuation = o["continuation"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotEmpty() },
        )
    }

    override suspend fun playlist(playlistId: String, page: Int): PlaylistDetails {
        val authed = config.link != null
        val route = if (authed) "auth/playlists/$playlistId" else "playlists/$playlistId"
        return parsed(request(route, listOf("page" to page.toString()), authed = authed)) { json.decodeFromJsonElement(PlaylistDetails.serializer(), it) }
    }

    override suspend fun personalPlaylists(): List<PlaylistDetails> =
        parsed(request("auth/playlists", authed = true)) { json.decodeFromJsonElement(ListSerializer(PlaylistDetails.serializer()), it) }

    override suspend fun createPlaylist(title: String, privacy: PlaylistPrivacy): String {
        val o = element(request("auth/playlists", authed = true, method = "POST", body = buildJsonObject { put("title", title); put("privacy", privacy.query) })).jsonObject
        return o["playlistId"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotEmpty() } ?: throw BackendException("Playlist creation returned no id", 0)
    }

    override suspend fun renamePlaylist(playlistId: String, title: String, privacy: PlaylistPrivacy?, description: String?) {
        text(request("auth/playlists/$playlistId", authed = true, method = "PATCH", body = buildJsonObject {
            put("title", title)
            privacy?.let { put("privacy", it.query) }
            description?.let { put("description", it) }
        }))
    }

    override suspend fun deletePlaylist(playlistId: String) {
        text(request("auth/playlists/$playlistId", authed = true, method = "DELETE"))
    }

    override suspend fun addToPlaylist(playlistId: String, videoId: String) {
        text(request("auth/playlists/$playlistId/videos", authed = true, method = "POST", body = buildJsonObject { put("videoId", videoId) }))
    }

    override suspend fun removeFromPlaylist(playlistId: String, indexId: String) {
        text(request("auth/playlists/$playlistId/videos/$indexId", authed = true, method = "DELETE"))
    }

    override suspend fun subscriptions(): List<Subscription> =
        parsed(request("auth/subscriptions", authed = true)) { json.decodeFromJsonElement(ListSerializer(Subscription.serializer()), it) }

    override suspend fun subscribe(channelId: String) {
        text(request("auth/subscriptions/$channelId", authed = true, method = "POST"))
    }

    override suspend fun unsubscribe(channelId: String) {
        text(request("auth/subscriptions/$channelId", authed = true, method = "DELETE"))
    }

    fun parseSearch(array: JsonArray): List<SearchItem> = array.mapNotNull { el ->
        val o = el as? JsonObject ?: return@mapNotNull null
        runCatching {
            when (o["type"]?.jsonPrimitive?.contentOrNull) {
                "video", "shortVideo", "stream" -> SearchItem.Video(json.decodeFromJsonElement(VideoItem.serializer(), o))
                "channel" -> SearchItem.Channel(json.decodeFromJsonElement(ChannelItem.serializer(), o))
                "playlist" -> SearchItem.Playlist(json.decodeFromJsonElement(PlaylistItem.serializer(), o))
                else -> null
            }
        }.getOrNull()
    }

    fun parseVideos(el: JsonElement?): List<VideoItem> = (el as? JsonArray).orEmpty().mapNotNull { v ->
        val o = v as? JsonObject ?: return@mapNotNull null
        if (o["type"]?.jsonPrimitive?.contentOrNull == "parse-error") return@mapNotNull null
        runCatching { json.decodeFromJsonElement(VideoItem.serializer(), o) }.getOrNull()
    }
}
