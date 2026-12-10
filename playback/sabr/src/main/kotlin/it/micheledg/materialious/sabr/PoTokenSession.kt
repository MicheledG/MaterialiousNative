package it.micheledg.materialious.sabr

/** Mints a playback token bound to a video id; the token is base64 text, as the backend returns it. */
fun interface PoTokenMinter {
    fun mint(videoId: String, forceRefresh: Boolean): String
}

/** Wall clock and sleeping, replaceable so tests run without waiting. */
interface SabrClock {
    fun nowMs(): Long
    fun sleep(ms: Long)

    object System : SabrClock {
        override fun nowMs(): Long = java.lang.System.currentTimeMillis()
        override fun sleep(ms: Long) {
            if (ms > 0) Thread.sleep(ms)
        }
    }
}

data class PoTokenDiagnostics(
    val videoId: String,
    val tokenGeneration: Int,
    val requestsWithToken: Int,
    val mintFailures: Int,
    val refreshes: Int,
    val firstStatusAtMs: Map<Int, Long>,
    val lastStatus: Int?,
    val segmentsDelivered: Int,
    val bytesDelivered: Long,
    val segmentsBeforeRejection: Int?,
)

/**
 * The playback token of one SABR session: what a request carries, and when it is minted again.
 * Port of `src/lib/player/sabr/poTokenSession.ts`, blocking instead of promise based.
 *
 * Status 3 (rejected) always asks for a new token; status 2 (pending) only once per token, because
 * minting again on every pending answer would only hide a token that was invalid from the start.
 */
class PoTokenSession(
    private val videoId: String,
    private val minter: PoTokenMinter,
    initialToken: String? = null,
    private val clock: SabrClock = SabrClock.System,
    private val refreshCooldownMs: Long = 15_000,
    private val log: (String) -> Unit = {},
    /** The first token is minted anew instead of taken from the backend's cache: a retry after a bot check. */
    private val freshFirstToken: Boolean = false,
) {
    private var token: ByteArray? = initialToken?.let(::decodeBase64Lenient)
    private var generation = if (initialToken != null) 0 else -1
    private var lastRefreshAt = Long.MIN_VALUE / 2
    private val startedAt = clock.nowMs()
    private var pendingRefreshForGeneration = -1
    private var requestsWithToken = 0
    private var mintFailures = 0
    private var refreshes = 0
    private val firstStatusAt = HashMap<Int, Long>()
    private var lastStatus: Int? = null
    private var segments = 0
    private var bytes = 0L
    private var segmentsBeforeRejection: Int? = null

    /** The token for the next request, minting the first one when there is none. */
    fun tokenForRequest(): ByteArray {
        val current = token ?: mint(forceRefresh = freshFirstToken)
        requestsWithToken++
        return current
    }

    private fun mint(forceRefresh: Boolean): ByteArray {
        generation++
        // A token that is being replaced must not keep going out on requests.
        token = null
        try {
            val text = minter.mint(videoId, forceRefresh)
            require(text.isNotEmpty()) { "Minted an empty playback token" }
            token = decodeBase64Lenient(text)
        } catch (e: Exception) {
            mintFailures++
            throw e
        }
        return token!!
    }

    /** Mints a replacement, rate limited unless [force]. */
    fun refresh(force: Boolean = false) {
        if (!force && clock.nowMs() - lastRefreshAt < refreshCooldownMs) return
        refreshes++
        mint(forceRefresh = true)
        lastRefreshAt = clock.nowMs()
        log("Playback token refreshed (generation $generation)")
    }

    fun onStreamProtectionStatus(status: Int) {
        if (status !in 1..3) return
        firstStatusAt.putIfAbsent(status, clock.nowMs() - startedAt)
        if (status != lastStatus) {
            lastStatus = status
            if (status == 3 && segmentsBeforeRejection == null) segmentsBeforeRejection = segments
            log("Stream protection status $status after ${clock.nowMs() - startedAt} ms, $segments segments")
        }
        if (status == 3) {
            refresh()
        } else if (
            status == 2 &&
            clock.nowMs() - lastRefreshAt >= refreshCooldownMs &&
            pendingRefreshForGeneration != generation
        ) {
            // Keyed on the installed token, so late answers to requests that carried an older
            // token cannot use up the new token's refresh.
            pendingRefreshForGeneration = generation
            try {
                refresh()
            } catch (_: Exception) {
                // The status keeps being judged; a failed mint is counted in the diagnostics.
            }
        }
    }

    fun onMediaDelivered(byteCount: Int) {
        segments++
        bytes += byteCount
    }

    val diagnostics: PoTokenDiagnostics
        get() = PoTokenDiagnostics(
            videoId, generation, requestsWithToken, mintFailures, refreshes,
            firstStatusAt.toMap(), lastStatus, segments, bytes, segmentsBeforeRejection,
        )
}
