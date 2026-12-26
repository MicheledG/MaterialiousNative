package it.micheledg.materialious.data

import it.micheledg.materialious.network.BackendClient
import it.micheledg.materialious.network.BackendException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.net.URLEncoder
import java.time.Instant

/** A field sealed with the account's master key: libsodium `secretbox` text, both parts URL-safe base64. */
data class Sealed(val cipher: String, val nonce: String)

/**
 * The master-key operations the encrypted account routes need. The app builds one per profile from the
 * profile's master key (libsodium `crypto_secretbox_easy`, a fresh nonce per field, and `crypto_generichash`
 * keyed with the master key for row ids). See `docs/NATIVE-ANDROID.md`, M2.
 */
interface FieldCipher {
    fun seal(text: String): Sealed
    fun open(cipher: String, nonce: String): String?

    /** The row id for [value]: `to_base64(crypto_generichash(32, value, masterKey))`. */
    fun rowKey(value: String): String
}

/** Playlists, subscriptions and watch history the Materialious backend keeps for the account. */
interface AccountApi {
    suspend fun history(page: Int): List<HistoryEntry>
    suspend fun historyOf(videoIds: List<String>): List<HistoryEntry>
    /** [watched] is when the position was reached, epoch milliseconds. */
    suspend fun saveHistory(video: VideoRef, progressSeconds: Int, watched: Long = System.currentTimeMillis())
    suspend fun updateProgress(videoId: String, progressSeconds: Int, watched: Long = System.currentTimeMillis())
    suspend fun deleteHistoryItem(videoId: String)
    suspend fun clearHistory()

    suspend fun playlists(): List<PlaylistDetails>
    suspend fun playlist(playlistId: String, page: Int): PlaylistDetails
    suspend fun createPlaylist(title: String): String
    suspend fun deletePlaylist(playlistId: String)
    suspend fun addToPlaylist(playlistId: String, video: VideoRef)
    suspend fun removeFromPlaylist(playlistId: String, indexId: String)

    suspend fun subscriptions(): List<Subscription>
    suspend fun isSubscribed(channelId: String): Boolean
    suspend fun subscribe(channelId: String, channelName: String)
    suspend fun unsubscribe(channelId: String)
}

class HttpAccountApi(
    baseUrl: String,
    private val sessionToken: String?,
    private val cipher: FieldCipher,
    private val http: OkHttpClient = BackendClient.defaultHttpClient(),
    private val json: Json = Json { ignoreUnknownKeys = true },
    private val crypto: CoroutineDispatcher = Dispatchers.Default,
) : AccountApi {
    private val base = baseUrl.trimEnd('/')

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8").replace("+", "%20")

    private suspend fun call(path: String, method: String = "GET", body: JsonObject? = null): Pair<Int, String> = withContext(Dispatchers.IO) {
        val b = Request.Builder().url(base + path)
        sessionToken?.let { b.header("Authorization", "Bearer $it") }
        b.method(method, body?.toString()?.toRequestBody("application/json".toMediaType()) ?: if (method == "GET" || method == "HEAD") null else ByteArray(0).toRequestBody("application/json".toMediaType()))
        http.newCall(b.build()).execute().use { it.code to it.body.string() }
    }

    private suspend fun ok(path: String, method: String = "GET", body: JsonObject? = null): String {
        val (code, text) = call(path, method, body)
        if (code !in 200..299) throw BackendException("$method ${path.substringBefore('?')} answered $code", code)
        return text
    }

    private fun field(o: JsonObject, name: String): String? {
        val c = o["${name}Cipher"]?.jsonPrimitive?.contentOrNull ?: return null
        val n = o["${name}Nonce"]?.jsonPrimitive?.contentOrNull ?: return null
        return cipher.open(c, n)
    }


    // ---- history ----

    private fun entry(o: JsonObject): HistoryEntry? {
        val videoId = field(o, "videoId") ?: return null
        return HistoryEntry(
            videoId = videoId,
            title = field(o, "title").orEmpty(),
            author = field(o, "author").orEmpty(),
            authorId = field(o, "authorId"),
            thumbnail = field(o, "thumbnail").orEmpty(),
            lengthSeconds = o["lengthSeconds"]?.jsonPrimitive?.contentOrNull?.toDoubleOrNull()?.toInt() ?: 0,
            progress = o["progress"]?.jsonPrimitive?.contentOrNull?.toDoubleOrNull()?.toInt() ?: 0,
            watched = o["watched"]?.jsonPrimitive?.contentOrNull?.let { runCatching { Instant.parse(it).toEpochMilli() }.getOrNull() } ?: 0,
        )
    }

    /** Every row is sealed: parsing and opening them runs off the caller's thread, which is the screen's. */
    private suspend fun <T> opened(body: String, read: (JsonElement) -> T): T = withContext(crypto) { read(json.parseToJsonElement(body)) }

    private fun entries(rows: JsonElement) = rows.jsonArray.mapNotNull { (it as? JsonObject)?.let(::entry) }

    override suspend fun history(page: Int): List<HistoryEntry> = opened(ok("/api/user/history?page=$page"), ::entries)

    override suspend fun historyOf(videoIds: List<String>): List<HistoryEntry> {
        if (videoIds.isEmpty()) return emptyList()
        val hashes = withContext(crypto) { videoIds.joinToString(",") { cipher.rowKey(it) } }
        return opened(ok("/api/user/history?videoHashes=${enc(hashes)}"), ::entries)
    }

    override suspend fun saveHistory(video: VideoRef, progressSeconds: Int, watched: Long) {
        val body = buildJsonObject {
            put("id", cipher.rowKey(video.videoId))
            put("watched", Instant.ofEpochMilli(watched).toString())
            put("progress", progressSeconds)
            put("lengthSeconds", video.lengthSeconds)
            sealed(this, "title", video.title)
            sealed(this, "author", video.author)
            if (video.authorId.isNotEmpty()) sealed(this, "authorId", video.authorId)
            sealed(this, "thumbnail", video.thumbnail)
            sealed(this, "videoId", video.videoId)
        }
        ok("/api/user/history", "POST", body)
    }

    /** The web client nests `{cipher, nonce}` for history; the playlist and subscription routes use flat names. */
    private fun sealed(b: kotlinx.serialization.json.JsonObjectBuilder, name: String, value: String) {
        val s = cipher.seal(value)
        b.put(name, buildJsonObject { put("cipher", s.cipher); put("nonce", s.nonce) })
    }

    override suspend fun updateProgress(videoId: String, progressSeconds: Int, watched: Long) {
        ok("/api/user/history/${enc(cipher.rowKey(videoId))}", "POST", buildJsonObject { put("watched", Instant.ofEpochMilli(watched).toString()); put("progress", progressSeconds) })
    }

    override suspend fun deleteHistoryItem(videoId: String) {
        ok("/api/user/history/${enc(cipher.rowKey(videoId))}", "DELETE")
    }

    override suspend fun clearHistory() {
        ok("/api/user/history", "DELETE")
    }

    // ---- playlists ----

    private fun playlistOf(o: JsonObject): PlaylistDetails {
        val id = o["id"]?.jsonPrimitive?.content.orEmpty()
        val videos = o["videos"]?.jsonArray.orEmpty().mapIndexedNotNull { index, el ->
            val v = el as? JsonObject ?: return@mapIndexedNotNull null
            val videoId = field(v, "videoId") ?: return@mapIndexedNotNull null
            PlaylistVideo(
                videoId = videoId,
                title = field(v, "title").orEmpty(),
                author = field(v, "author").orEmpty(),
                authorId = field(v, "authorId").orEmpty(),
                videoThumbnails = listOf(Thumbnail(url = field(v, "thumbnail").orEmpty(), width = 0, height = 0)),
                lengthSeconds = v["lengthSeconds"]?.jsonPrimitive?.contentOrNull?.toIntOrNull() ?: 0,
                viewCount = v["viewCount"]?.jsonPrimitive?.contentOrNull?.toLongOrNull(),
                index = index,
                indexId = v["id"]?.jsonPrimitive?.content.orEmpty(),
            )
        }
        return PlaylistDetails(
            playlistId = BACKEND_PLAYLIST_PREFIX + id,
            title = field(o, "title").orEmpty(),
            author = o["owner"]?.jsonObject?.get("username")?.jsonPrimitive?.contentOrNull.orEmpty(),
            playlistThumbnail = videos.firstOrNull()?.videoThumbnails?.firstOrNull()?.url.orEmpty(),
            videoCount = videos.size,
            updated = o["updatedAt"]?.jsonPrimitive?.contentOrNull?.let { runCatching { Instant.parse(it).epochSecond }.getOrNull() } ?: 0,
            isListed = false,
            videos = videos,
        )
    }

    private fun idOf(playlistId: String): String {
        require(playlistId.startsWith(BACKEND_PLAYLIST_PREFIX)) { "Not a Materialious playlist: $playlistId" }
        return enc(playlistId.removePrefix(BACKEND_PLAYLIST_PREFIX))
    }

    override suspend fun playlists(): List<PlaylistDetails> =
        opened(ok("/api/user/playlists")) { rows -> rows.jsonArray.mapNotNull { (it as? JsonObject)?.let(::playlistOf) } }

    override suspend fun playlist(playlistId: String, page: Int): PlaylistDetails {
        val all = opened(ok("/api/user/playlists/${idOf(playlistId)}")) { playlistOf(it.jsonObject) }
        // The backend returns the whole list; the page is cut here like the web client does (100 per page).
        return all.copy(videos = all.videos.drop((page - 1) * PLAYLIST_PAGE).take(PLAYLIST_PAGE))
    }

    override suspend fun createPlaylist(title: String): String {
        val s = cipher.seal(title)
        val o = json.parseToJsonElement(ok("/api/user/playlists", "POST", buildJsonObject { put("titleCipher", s.cipher); put("titleNonce", s.nonce) })).jsonObject
        val id = o["id"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotEmpty() } ?: throw BackendException("Playlist creation returned no id", 0)
        return BACKEND_PLAYLIST_PREFIX + id
    }

    override suspend fun deletePlaylist(playlistId: String) {
        ok("/api/user/playlists/${idOf(playlistId)}", "DELETE")
    }

    override suspend fun addToPlaylist(playlistId: String, video: VideoRef) {
        val body = buildJsonObject {
            flat(this, "videoId", video.videoId)
            flat(this, "title", video.title)
            flat(this, "author", video.author)
            flat(this, "authorId", video.authorId)
            flat(this, "thumbnail", video.thumbnail)
            put("lengthSeconds", video.lengthSeconds)
            put("viewCount", video.viewCount ?: 0)
        }
        ok("/api/user/playlists/${idOf(playlistId)}/videos", "POST", body)
    }

    private fun flat(b: kotlinx.serialization.json.JsonObjectBuilder, name: String, value: String) {
        val s = cipher.seal(value)
        b.put("${name}Cipher", s.cipher)
        b.put("${name}Nonce", s.nonce)
    }

    override suspend fun removeFromPlaylist(playlistId: String, indexId: String) {
        ok("/api/user/playlists/${idOf(playlistId)}/videos/${enc(indexId)}", "DELETE")
    }

    // ---- subscriptions ----

    override suspend fun subscriptions(): List<Subscription> {
        return opened(ok("/api/user/subscriptions")) { body ->
            body.jsonObject["subscriptions"]?.jsonArray.orEmpty().mapNotNull { el ->
                val o = el as? JsonObject ?: return@mapNotNull null
                val id = field(o, "channelId") ?: return@mapNotNull null
                Subscription(field(o, "channelName").orEmpty(), id)
            }
        }
    }

    override suspend fun isSubscribed(channelId: String): Boolean {
        val text = ok("/api/user/subscriptions/${enc(cipher.rowKey(channelId))}")
        return json.parseToJsonElement(text).jsonObject["amSubscribed"]?.jsonPrimitive?.contentOrNull == "true"
    }

    override suspend fun subscribe(channelId: String, channelName: String) {
        val body = buildJsonObject {
            flat(this, "channelId", channelId)
            flat(this, "channelName", channelName)
        }
        ok("/api/user/subscriptions/${enc(cipher.rowKey(channelId))}", "POST", body)
    }

    override suspend fun unsubscribe(channelId: String) {
        ok("/api/user/subscriptions/${enc(cipher.rowKey(channelId))}", "DELETE")
    }

    companion object {
        const val PLAYLIST_PAGE = 100
    }
}
