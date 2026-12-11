package it.micheledg.materialious.network.update

import it.micheledg.materialious.network.BackendClient
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException

/** What one look at the project's releases found. */
sealed interface UpdateFetch {
    data class Found(val latest: UpdateCheck.Latest) : UpdateFetch

    /** No usable release is published (yet). */
    data object None : UpdateFetch

    /** GitHub's anonymous rate limit; try again later. */
    data object RateLimited : UpdateFetch

    data object Failed : UpdateFetch
}

/** `GET` of the latest GitHub release, anonymous: no token, no cookie, nothing but the release list leaves the phone. */
class UpdateClient(
    private val http: OkHttpClient = BackendClient.defaultHttpClient(),
    private val url: String = UpdateCheck.LATEST_API,
) {
    fun fetch(): UpdateFetch = try {
        val request = Request.Builder().url(url)
            .header("Accept", "application/vnd.github+json")
            .header("User-Agent", "MaterialiousNative-update-check")
            .get().build()
        http.newCall(request).execute().use { r ->
            when {
                r.code == 404 -> UpdateFetch.None
                r.code == 403 || r.code == 429 -> UpdateFetch.RateLimited
                !r.isSuccessful -> UpdateFetch.Failed
                else -> UpdateCheck.parse(r.body.string())?.let(UpdateFetch::Found) ?: UpdateFetch.None
            }
        }
    } catch (_: IOException) {
        UpdateFetch.Failed
    }
}
