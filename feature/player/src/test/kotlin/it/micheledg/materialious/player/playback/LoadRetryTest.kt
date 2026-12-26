package it.micheledg.materialious.player.playback

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LoadRetryTest {
    private fun botCheck() = PlayerFailure(PlayerFailure.Kind.BOT_CHECK, "YouTube asked for a sign-in check")

    @Test
    fun `a bot check is tried again, up to three tries in all, with growing waits`() = runBlocking {
        val waits = mutableListOf<Long>()
        val tries = mutableListOf<Int>()
        val result = runCatching {
            loadWithRetry(LoadRetryPolicy(), sleep = { waits += it }) { attempt -> tries += attempt; throw botCheck() }
        }
        assertEquals(listOf(1, 2, 3), tries)
        assertEquals(listOf(1_500L, 4_000L), waits)
        assertEquals(PlayerFailure.Kind.BOT_CHECK, (result.exceptionOrNull() as PlayerFailure).kind)
    }

    @Test
    fun `the second try that works ends the retries and is told its number`() = runBlocking {
        val retries = mutableListOf<Int>()
        val value = loadWithRetry(LoadRetryPolicy(), onRetry = { next, _, _ -> retries += next }, sleep = {}) { attempt ->
            if (attempt == 1) throw botCheck() else "loaded on $attempt"
        }
        assertEquals("loaded on 2", value)
        assertEquals(listOf(2), retries)
    }

    @Test
    fun `a video that is unavailable, not started or a refused session is shown at once`() = runBlocking {
        for (kind in listOf(PlayerFailure.Kind.UNAVAILABLE, PlayerFailure.Kind.UPCOMING, PlayerFailure.Kind.SIGN_IN)) {
            var tries = 0
            runCatching { loadWithRetry(LoadRetryPolicy(), sleep = {}) { tries++; throw PlayerFailure(kind, "no") } }
            assertEquals("$kind", 1, tries)
        }
    }

    @Test
    fun `a network failure and an unusable answer are tried again too`() = runBlocking {
        var tries = 0
        val value = loadWithRetry(LoadRetryPolicy(), sleep = {}) { attempt ->
            tries++
            when (attempt) {
                1 -> throw java.io.IOException("timeout")
                2 -> throw PlayerFailure(PlayerFailure.Kind.OTHER, "no streams")
                else -> "ok"
            }
        }
        assertEquals("ok", value)
        assertEquals(3, tries)
    }

    @Test
    fun `no try beyond the limit`() {
        val policy = LoadRetryPolicy(maxTries = 2)
        assertEquals(1_500L, policy.waitBefore(2, botCheck()))
        assertNull(policy.waitBefore(3, botCheck()))
        assertNull(policy.waitBefore(1, botCheck()))
    }

    @Test
    fun `network errors are resumed three times with growing waits, then the video is loaded again once`() {
        val policy = RecoveryPolicy()
        assertEquals(Recovery.Resume(1_000), policy.onError(isNetwork = true, nowMs = 0))
        assertEquals(Recovery.Resume(2_000), policy.onError(true, 10))
        assertEquals(Recovery.Resume(4_000), policy.onError(true, 20))
        assertEquals(Recovery.Reload, policy.onError(true, 30))
        assertEquals(Recovery.Resume(1_000), policy.onError(true, 40))
    }

    @Test
    fun `a reload is not repeated within two minutes and playing again resets the resumes`() {
        val policy = RecoveryPolicy(maxResumes = 0)
        assertEquals(Recovery.Reload, policy.onError(false, 1_000))
        assertEquals(Recovery.GiveUp, policy.onError(false, 60_000))
        assertEquals(Recovery.Reload, policy.onError(false, 130_000))
        val resuming = RecoveryPolicy()
        resuming.onError(true, 0)
        resuming.onPlaying()
        assertEquals(Recovery.Resume(1_000), resuming.onError(true, 5))
    }

    @Test
    fun `only io error codes count as network errors`() {
        assertTrue(RecoveryPolicy.isNetworkError(2001))
        assertTrue(RecoveryPolicy.isNetworkError(2002))
        assertTrue(!RecoveryPolicy.isNetworkError(4003))
    }

    @Test
    fun `a network switch is reported once, the first network never`() {
        var switches = 0
        val guard = NetworkSwitchGuard { switches++ }
        guard.onAvailable("wifi")
        assertEquals(0, switches)
        guard.onAvailable("wifi")
        assertEquals(0, switches)
        guard.onAvailable("mobile")
        assertEquals(1, switches)
        guard.onLost("wifi") // reported after the switch: not current any more
        assertEquals(1, switches)
        guard.onAvailable("mobile")
        assertEquals(1, switches)
    }

    @Test
    fun `losing the network and getting it back is a switch even on the same network`() {
        var switches = 0
        val guard = NetworkSwitchGuard { switches++ }
        guard.onAvailable("wifi")
        guard.onLost("wifi")
        assertEquals(0, switches)
        guard.onAvailable("wifi")
        assertEquals(1, switches)
    }

    @org.junit.Test
    fun `only falling out of the live window goes to the edge instead of loading again`() {
        org.junit.Assert.assertTrue(RecoveryPolicy.isBehindLiveWindow(androidx.media3.common.PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW))
        org.junit.Assert.assertFalse(RecoveryPolicy.isBehindLiveWindow(androidx.media3.common.PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED))
        org.junit.Assert.assertFalse(RecoveryPolicy.isBehindLiveWindow(androidx.media3.common.PlaybackException.ERROR_CODE_DECODING_FAILED))
    }
}
