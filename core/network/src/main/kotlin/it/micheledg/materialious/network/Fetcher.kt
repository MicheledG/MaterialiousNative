package it.micheledg.materialious.network

import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response

/** Where requests to YouTube and googlevideo go from: this device, or the backend's `/api/proxy`. */
interface Fetcher {
    /** Opens [url]; the caller closes the response. [body] makes it a POST. */
    fun open(url: String, headers: Map<String, String> = emptyMap(), body: ByteArray? = null, method: String? = null): Response
}

const val BROWSER_USER_AGENT =
    "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"

class DirectFetcher(private val http: OkHttpClient = BackendClient.defaultHttpClient()) : Fetcher {
    override fun open(url: String, headers: Map<String, String>, body: ByteArray?, method: String?): Response {
        val b = Request.Builder().url(url)
        headers.forEach { (k, v) -> b.header(k, v) }
        if (!headers.keys.any { it.equals("user-agent", true) }) b.header("User-Agent", BROWSER_USER_AGENT)
        val contentType = headers.entries.firstOrNull { it.key.equals("content-type", true) }?.value
        if (body != null) b.method(method ?: "POST", body.toRequestBody(contentType?.toMediaTypeOrNull()))
        else b.method(method ?: "GET", null)
        return http.newCall(b.build()).execute()
    }
}

/**
 * Sends every request through the backend's proxy, which keeps method, headers and body and
 * streams the answer back; the session bearer goes to the backend only.
 */
class ProxyFetcher(private val backend: BackendClient) : Fetcher {
    override fun open(url: String, headers: Map<String, String>, body: ByteArray?, method: String?): Response {
        val b = Request.Builder().url(backend.proxyUrl(url))
        headers.forEach { (k, v) -> b.header(k, v) }
        backend.sessionToken?.let { b.header("Authorization", "Bearer $it") }
        val contentType = headers.entries.firstOrNull { it.key.equals("content-type", true) }?.value
        if (body != null) b.method(method ?: "POST", body.toRequestBody(contentType?.toMediaTypeOrNull()))
        else b.method(method ?: "GET", null)
        return backend.http.newCall(b.build()).execute()
    }
}
