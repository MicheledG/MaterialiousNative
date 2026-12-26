package it.micheledg.materialious.player.playback

import kotlinx.coroutines.delay

/**
 * When a video load that YouTube or the network refused is asked for again. A bot check ("YouTube
 * is checking this connection") often passes on the next try with a fresh session, so the first
 * answer is not shown to the viewer; a video that is really unavailable, or a refused sign-in, is.
 *
 * Every try is a video load as far as YouTube counts them, so the number of tries is small and
 * the waits grow.
 */
class LoadRetryPolicy(
    /** Tries in all, the first one included. */
    val maxTries: Int = 3,
    private val waitsMs: List<Long> = listOf(1_500, 4_000),
) {
    /** How long to wait before try [nextTry] (2 for the first retry), or null to give up on [failure]. */
    fun waitBefore(nextTry: Int, failure: PlayerFailure): Long? {
        if (nextTry > maxTries || nextTry < 2) return null
        // A stream that has not started will not start in a few seconds: only the viewer asks again.
        if (!failure.retryable || failure.kind == PlayerFailure.Kind.UPCOMING) return null
        return waitsMs.getOrElse(nextTry - 2) { waitsMs.lastOrNull() ?: 0 }
    }
}

/**
 * Runs [load] until it succeeds or [policy] gives up, waiting between tries. [load] is told which
 * try it is (1 first) so a retry can mint a new playback token. The last failure is thrown.
 * [onRetry] is called before each wait, for the screen to say a retry is under way.
 */
suspend fun <T> loadWithRetry(
    policy: LoadRetryPolicy,
    onRetry: (nextTry: Int, failure: PlayerFailure, waitMs: Long) -> Unit = { _, _, _ -> },
    sleep: suspend (Long) -> Unit = { delay(it) },
    load: suspend (attempt: Int) -> T,
): T {
    var attempt = 1
    while (true) {
        try {
            return load(attempt)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Throwable) {
            val failure = PlayerFailure.from(e)
            val wait = policy.waitBefore(attempt + 1, failure) ?: throw failure
            onRetry(attempt + 1, failure, wait)
            sleep(wait)
            attempt++
        }
    }
}

/** What to do when ExoPlayer reports an error during playback. */
sealed interface Recovery {
    /** Prepare the same source again at the current position after [waitMs]: the session is intact. */
    data class Resume(val waitMs: Long) : Recovery

    /** Load the video anew (new addresses, a new session) at the current position. */
    data object Reload : Recovery

    data object GiveUp : Recovery
}

/**
 * Network trouble (the connection dropped, a wifi to mobile switch) is first answered by preparing
 * the player again, which costs no video load; only when that keeps failing, or the error is
 * something else, is the video loaded anew, and then at most once in [reloadCooldownMs].
 */
class RecoveryPolicy(
    private val maxResumes: Int = 3,
    private val resumeWaitsMs: List<Long> = listOf(1_000, 2_000, 4_000),
    private val reloadCooldownMs: Long = 120_000,
) {
    private var resumes = 0
    private var lastReloadAt = Long.MIN_VALUE / 2

    fun onError(isNetwork: Boolean, nowMs: Long): Recovery {
        if (isNetwork && resumes < maxResumes) {
            return Recovery.Resume(resumeWaitsMs.getOrElse(resumes++) { resumeWaitsMs.last() })
        }
        if (nowMs - lastReloadAt > reloadCooldownMs) {
            lastReloadAt = nowMs
            resumes = 0
            return Recovery.Reload
        }
        return Recovery.GiveUp
    }

    /** Playback ran again: the next network error starts from the first, shortest wait. */
    fun onPlaying() {
        resumes = 0
    }

    companion object {
        /** `PlaybackException.ERROR_CODE_IO_*` run from 2000 to 2999. */
        fun isNetworkError(errorCode: Int): Boolean = errorCode in 2000..2999

        /** A live left long enough that the position fell out of its window: nothing to load again, only the edge to go to. */
        fun isBehindLiveWindow(errorCode: Int): Boolean = errorCode == androidx.media3.common.PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW
    }
}

/**
 * Turns the platform's "default network" callbacks into one call per real change: the first
 * network seen is not a change; another network taking over is, and so is the same one coming back
 * after it was lost, because the sockets of the old connection are dead either way.
 */
class NetworkSwitchGuard(private val onSwitched: () -> Unit) {
    private var current: Any? = null
    private var lostWhileCurrent = false

    fun onAvailable(network: Any) {
        val switched = lostWhileCurrent || (current != null && current != network)
        current = network
        lostWhileCurrent = false
        if (switched) onSwitched()
    }

    fun onLost(network: Any) {
        // The old network is reported lost after the new one is available; only the current one counts.
        if (network == current) {
            current = null
            lostWhileCurrent = true
        }
    }
}
