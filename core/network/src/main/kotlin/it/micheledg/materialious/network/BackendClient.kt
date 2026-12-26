package it.micheledg.materialious.network

import java.io.IOException
import java.util.Base64
import java.util.concurrent.TimeUnit
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

/** What `/api/nsig` answers: each asked value with its solution, and the player's signature timestamp. */
class NsigResult(val solved: Map<String, String>, val signatureTimestamp: Int?)

/** Solves the `n` challenge of one player script; the backend does it for the phone. */
fun interface NsigSolver {
    fun solve(playerId: String, values: List<String>): NsigResult
}

class BackendException(message: String, val code: Int = 0) : IOException(message)

/** libsodium's `to_base64`/`from_base64` default alphabet: URL-safe, no padding. */
object SodiumBase64 {
    fun encode(bytes: ByteArray): String = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
    fun decode(text: String): ByteArray = Base64.getUrlDecoder().decode(text)
}

/**
 * The Materialious backend's JSON API, as far as a playback client needs it: sign in (or reuse a
 * session token), mint a playback token, reach YouTube through `/api/proxy`.
 *
 * The bearer token goes to this origin only (see `src/lib/api/sessionBearer.ts`).
 */
class BackendClient(
    baseUrl: String,
    var sessionToken: String? = null,
    val http: OkHttpClient = defaultHttpClient(),
    private val json: Json = Json { ignoreUnknownKeys = true },
) {
    val baseUrl: String = baseUrl.trimEnd('/')

    private fun builder(path: String): Request.Builder {
        val b = Request.Builder().url(baseUrl + path)
        sessionToken?.let { b.header("Authorization", "Bearer $it") }
        return b
    }

    private fun send(request: Request): String =
        http.newCall(request).execute().use { r ->
            val text = r.body.string()
            if (!r.isSuccessful) {
                val reason = runCatching { json.parseToJsonElement(text).jsonObject["message"]?.jsonPrimitive?.contentOrNull }.getOrNull()
                throw BackendException("${request.method} ${request.url.encodedPath} answered ${r.code}${reason?.let { ": $it" } ?: ""}", r.code)
            }
            text
        }

    /** `GET /api/config`: the first-run probe. */
    fun config(): JsonObject = json.parseToJsonElement(send(builder("/api/config").get().build())).jsonObject

    /**
     * The device's default network changed (wifi to mobile and back): sockets opened on the old one
     * are dead but look alive, so a request on one would wait for its timeout. Drops them and
     * cancels the proxied requests under way; their callers retry on the new network at once.
     */
    fun onNetworkChanged() {
        http.dispatcher.runningCalls()
            .filter { call -> call.request().url.encodedPath.startsWith("/api/proxy") && sameOrigin(call.request().url.toString(), baseUrl) }
            .forEach { it.cancel() }
        // Closing a TLS socket writes its close alert, which Android refuses on the main thread
        // (the network callback runs there): evict from a thread of its own.
        Thread({ http.connectionPool.evictAll() }, "backend-evict").apply { isDaemon = true }.start()
    }

    /** Whether the session token is still accepted. */
    fun isLoggedIn(): Boolean = try {
        send(builder("/api/user/isLoggedIn").get().build())
        true
    } catch (e: BackendException) {
        if (e.code == 401 || e.code == 403) false else throw e
    }

    /** Signs in with a password and keeps the session token. Returns it. */
    fun login(username: String, password: CharArray, twoFactorToken: String? = null): String {
        val salts = json.parseToJsonElement(
            send(builder("/api/user/${java.net.URLEncoder.encode(username, "UTF-8").replace("+", "%20")}/public").get().build()),
        ).jsonObject
        val salt = SodiumBase64.decode(salts.getValue("passwordSalt").jsonPrimitive.content)
        val hash = LoginCrypto.derivePasswordHash(password, salt)
        val captcha = solveCaptchaIfEnabled()
        val body = buildJsonObject {
            put("username", username)
            put("passwordHash", SodiumBase64.encode(hash))
            put("captchaPayload", captcha as JsonElement? ?: kotlinx.serialization.json.JsonNull)
            if (twoFactorToken != null) put("twoFactorToken", twoFactorToken)
        }.toString()
        val request = builder("/api/user/login")
            .removeHeader("Authorization")
            .post(body.toRequestBody("application/json".toMediaType()))
            .build()
        val response = json.parseToJsonElement(send(request)).jsonObject
        val token = response["token"]?.jsonPrimitive?.contentOrNull
            ?: throw BackendException("Sign-in needs a second factor or answered without a token")
        sessionToken = token
        return token
    }

    /** The sign-in proof of work, solved, or null when the server has captchas off. */
    fun solveCaptchaIfEnabled(): JsonObject? {
        if (config()["captchaDisabled"]?.jsonPrimitive?.contentOrNull == "true") return null
        val challenge = json.parseToJsonElement(send(builder("/api/captcha").get().build())).jsonObject
        if (challenge.isEmpty()) return null
        return Altcha.payload(challenge, Altcha.solve(challenge))
    }

    /** `POST /api/poToken`: a playback token bound to [videoId]; base64 text. */
    fun poToken(videoId: String, forceRefresh: Boolean = false): String {
        val body = buildJsonObject {
            put("requestKey", PO_TOKEN_REQUEST_KEY)
            put("contextData", videoId)
            put("forceRefresh", forceRefresh)
        }.toString()
        val client = http.newBuilder().readTimeout(60, TimeUnit.SECONDS).build()
        val request = builder("/api/poToken").post(body.toRequestBody("application/json".toMediaType())).build()
        val text = client.newCall(request).execute().use { r ->
            val t = r.body.string()
            if (!r.isSuccessful) throw BackendException("POST /api/poToken answered ${r.code}", r.code)
            t
        }
        if (text.isEmpty()) throw BackendException("The backend returned an empty playback token")
        return text
    }

    /**
     * `POST /api/nsig`: YouTube's `n` challenge solved by the backend, which already carries the
     * JavaScript stack a phone lacks. [values] may be empty to learn only the signature timestamp.
     */
    fun nsig(playerId: String, values: List<String>): NsigResult {
        val body = buildJsonObject {
            put("playerId", playerId)
            put("n", kotlinx.serialization.json.JsonArray(values.map { kotlinx.serialization.json.JsonPrimitive(it) }))
        }.toString()
        val client = http.newBuilder().readTimeout(60, TimeUnit.SECONDS).build()
        val request = Request.Builder().url("$baseUrl/api/nsig")
            .also { b -> sessionToken?.let { b.header("Authorization", "Bearer $it") } }
            .post(body.toRequestBody("application/json".toMediaType())).build()
        val text = client.newCall(request).execute().use { r ->
            val t = r.body.string()
            if (!r.isSuccessful) throw BackendException("POST /api/nsig answered ${r.code}", r.code)
            t
        }
        val o = json.parseToJsonElement(text).jsonObject
        val solved = o.getValue("solved").jsonObject.mapValues { it.value.jsonPrimitive.content }
        return NsigResult(solved, o["signatureTimestamp"]?.jsonPrimitive?.contentOrNull?.toIntOrNull())
    }

    /**
     * `POST /api/plainPlayer`: the backend asks YouTube through the plain-URL clients and answers with
     * stream addresses, or says the video should play over SABR. Throws when the route is missing
     * (an older backend) or the call fails; the caller then plays over SABR.
     */
    fun plainPlayer(videoId: String): PlainAnswer {
        val body = buildJsonObject { put("videoId", videoId) }.toString()
        val client = http.newBuilder().readTimeout(40, TimeUnit.SECONDS).build()
        val request = builder("/api/plainPlayer").post(body.toRequestBody("application/json".toMediaType())).build()
        val text = client.newCall(request).execute().use { r ->
            val t = r.body.string()
            if (!r.isSuccessful) throw BackendException("POST /api/plainPlayer answered ${r.code}", r.code)
            t
        }
        return PlainAnswer.parse(text)
    }

    /**
     * `POST /api/originalTitles`: the titles the authors of [videoIds] (at most 50) wrote, by video id; a video YouTube does not
     * name is left out. Throws with the code 404 on a backend that has no such route.
     */
    fun originalTitles(videoIds: List<String>): Map<String, String> {
        val body = buildJsonObject {
            put("videoIds", kotlinx.serialization.json.JsonArray(videoIds.map { kotlinx.serialization.json.JsonPrimitive(it) }))
        }.toString()
        val answer = send(builder("/api/originalTitles").post(body.toRequestBody("application/json".toMediaType())).build())
        return json.parseToJsonElement(answer).jsonObject.getValue("titles").jsonObject.mapValues { it.value.jsonPrimitive.content }
    }

    /** `POST /api/plainPlayer/report`: a plain stream was cut off part way (`cutoff`), or the bot wall showed on our own request (`wall`). */
    fun reportPlain(videoId: String, kind: String) {
        val body = buildJsonObject { put("videoId", videoId); put("kind", kind) }.toString()
        runCatching { send(builder("/api/plainPlayer/report").post(body.toRequestBody("application/json".toMediaType())).build()) }
    }

    /** The address a request to [target] has through `/api/proxy`: the target percent-encoded as one path segment. */
    fun proxyUrl(target: String): String =
        "$baseUrl/api/proxy/" + java.net.URLEncoder.encode(target, "UTF-8").replace("+", "%20")

    /** What [proxyUrl] was given for [url]; [url] itself when it is not such an address. */
    fun proxyTarget(url: String): String =
        url.removePrefix("$baseUrl/api/proxy/").let { if (it == url) url else java.net.URLDecoder.decode(it, "UTF-8") }

    companion object {
        /** The fixed request key of the web client's PO token mint (`src/lib/api/youtubejs/video.ts`). */
        const val PO_TOKEN_REQUEST_KEY = "O43z0dpjhgX20SCx4KAo"

        fun defaultHttpClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(45, TimeUnit.SECONDS)
            .followRedirects(true)
            .build()

        /** Parses the origin so the bearer rule can check it. */
        fun sameOrigin(a: String, b: String): Boolean {
            val x = a.toHttpUrl()
            val y = b.toHttpUrl()
            return x.scheme == y.scheme && x.host == y.host && x.port == y.port
        }
    }
}
