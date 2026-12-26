package it.micheledg.materialious.player.playback

import it.micheledg.materialious.network.BackendException
import java.io.IOException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlayerFailureTest {
    @Test
    fun `a bot check is retryable, an unavailable video is not`() {
        assertEquals(PlayerFailure.Kind.BOT_CHECK, PlayerFailure.fromPlayability("LOGIN_REQUIRED", "Sign in to confirm you're not a bot").kind)
        assertTrue(PlayerFailure.fromPlayability("LOGIN_REQUIRED", null).retryable)
        val gone = PlayerFailure.fromPlayability("UNPLAYABLE", "Video unavailable")
        assertEquals(PlayerFailure.Kind.UNAVAILABLE, gone.kind)
        assertFalse(gone.retryable)
        assertEquals(PlayerFailure.Kind.UNAVAILABLE, PlayerFailure.fromPlayability("LOGIN_REQUIRED", "This video may be inappropriate for some users, age").kind)
    }

    @Test
    fun `a stream that has not started says why and can be tried again`() {
        val soon = PlayerFailure.fromPlayability("LIVE_STREAM_OFFLINE", "This live event will begin in 2 hours.")
        assertEquals(PlayerFailure.Kind.UPCOMING, soon.kind)
        assertEquals("This live event will begin in 2 hours.", soon.userReason)
        assertTrue(soon.retryable)
    }

    @Test
    fun `backend refusals ask for a new sign-in, other trouble is the network`() {
        assertEquals(PlayerFailure.Kind.SIGN_IN, PlayerFailure.from(BackendException("x", 401)).kind)
        assertEquals(PlayerFailure.Kind.NETWORK, PlayerFailure.from(BackendException("x", 502)).kind)
        assertEquals(PlayerFailure.Kind.NETWORK, PlayerFailure.from(IOException("timeout")).kind)
        assertEquals(PlayerFailure.Kind.OTHER, PlayerFailure.from(IllegalStateException("boom")).kind)
    }
}
