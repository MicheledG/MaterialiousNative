package it.micheledg.materialious.app.ui

import it.micheledg.materialious.network.RemoteQueueItem
import it.micheledg.materialious.player.PlayerUiState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class FromPhoneTest {
    private val phone = PlayerUiState(videoId = "a", title = "Title", author = "Channel")
    private val offer = RemoteOffer(RemoteQueueItem("a"))

    @Test fun `the video open on the phone goes with its words and from where the phone is`() {
        val sent = fromPhone(offer, phone, 750_000, ended = false)
        assertEquals("Title", sent.item.title)
        assertEquals("Channel", sent.item.author)
        assertEquals(750.0, sent.startSeconds!!, 0.0)
    }

    @Test fun `another video, a queued one, a live one and a finished one carry no position`() {
        assertEquals(offer, fromPhone(offer, phone.copy(videoId = "b"), 750_000, ended = false))
        assertNull(fromPhone(offer.copy(queueOnly = true), phone, 750_000, ended = false).startSeconds)
        assertNull(fromPhone(offer, phone.copy(isLive = true), 750_000, ended = false).startSeconds)
        // Not even the second the player menu asked with.
        assertNull(fromPhone(offer.copy(startSeconds = 750.0), phone.copy(isLive = true), 750_000, ended = false).startSeconds)
        assertNull(fromPhone(offer, phone, 750_000, ended = true).startSeconds)
        // While it loads the player is still on the video before.
        assertNull(fromPhone(offer, phone.copy(phase = it.micheledg.materialious.player.Phase.LOADING), 750_000, ended = false).startSeconds)
    }
}
