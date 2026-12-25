package it.micheledg.materialious.player

import android.app.Application
import androidx.media3.common.Player
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class SessionPlayerTest {
    private val player get() = PlaybackController.get(ApplicationProvider.getApplicationContext<Application>()).player

    @Test
    fun `previous and next are offered although a video is a single item`() {
        val session = SessionPlayer(player) { null }
        assertTrue(session.isCommandAvailable(Player.COMMAND_SEEK_TO_NEXT))
        assertTrue(session.isCommandAvailable(Player.COMMAND_SEEK_TO_PREVIOUS))
    }

    @Test
    fun `next and previous call what the screen set`() {
        val calls = mutableListOf<String>()
        val session = SessionPlayer(player) { MediaSkips(previous = { calls += "previous" }, next = { calls += "next" }) }
        session.seekToNext()
        session.seekToPrevious()
        assertEquals(listOf("next", "previous"), calls)
    }

    @Test
    fun `previous without a handler restarts the video`() {
        val session = SessionPlayer(player) { null }
        session.seekToPrevious()
        assertEquals(0L, session.currentPosition)
    }

    @Test
    fun `a chapter becomes the session title and the listeners hear of it`() {
        var chapter: String? = null
        val session = SessionPlayer(player, { chapter }) { null }
        val heard = mutableListOf<String?>()
        session.addListener(object : Player.Listener {
            override fun onMediaMetadataChanged(mediaMetadata: androidx.media3.common.MediaMetadata) { heard += mediaMetadata.title?.toString() }
        })
        assertEquals(null, session.mediaMetadata.title)
        chapter = "Intro"
        session.chapterChanged()
        assertEquals("Intro", session.mediaMetadata.title.toString())
        assertEquals(listOf<String?>("Intro"), heard)
    }

    @Test
    fun `while the next video loads previous goes back a video and seeks leave the old one alone`() {
        val calls = mutableListOf<String>()
        var loading = false
        player.setMediaItem(androidx.media3.common.MediaItem.fromUri("https://example.org/old.mp4"), 240_000)
        val session = SessionPlayer(player, replacing = { loading }) { MediaSkips(previous = { calls += "previous" }, next = {}) }
        session.seekToPrevious()
        assertEquals("over the restart mark it restarts", emptyList<String>(), calls)
        player.seekTo(240_000)
        loading = true
        session.seekTo(10_000)
        session.seekForward()
        session.seekToPrevious()
        assertEquals(listOf("previous"), calls)
        assertEquals(240_000L, player.currentPosition)
        player.clearMediaItems()
    }

    @Test
    fun `play and pause through the session are told before the player hears them`() {
        val calls = mutableListOf<Boolean>()
        val session = SessionPlayer(player, onPlayPause = { calls += it }) { null }
        session.pause()
        session.play()
        session.playWhenReady = false
        assertEquals(listOf(false, true, false), calls)
    }
}
