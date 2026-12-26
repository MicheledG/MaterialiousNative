package it.micheledg.materialious.app.ui

import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createComposeRule
import it.micheledg.materialious.app.data.LocalPrefs
import it.micheledg.materialious.app.data.UserQueue
import it.micheledg.materialious.app.link.YouTubeLink
import it.micheledg.materialious.data.VideoRef
import it.micheledg.materialious.player.MediaSkips
import it.micheledg.materialious.player.PlayerEnvironment
import it.micheledg.materialious.player.ui.PlayerPosition
import it.micheledg.materialious.player.ui.PlayerSheetState
import it.micheledg.materialious.player.ui.rememberPlayerSheetState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class KeepOpenVideoTest {
    @get:Rule val rule = createComposeRule()

    private val io = CoroutineScope(Dispatchers.IO)
    private val queue = UserQueue(io, LocalPrefs.temporary(io))
    private val written = mutableListOf<String>()
    private var playWhenReady = false
    private val made = mutableListOf<NowPlaying>()
    private var link: YouTubeLink? = null
    private var sheet: PlayerSheetState? = null

    @After fun stop() { made.forEach { it.dispose() }; io.cancel() }

    private fun nowPlaying() = NowPlaying(
        object : PlayerPort {
            override val playWhenReady get() = this@KeepOpenVideoTest.playWhenReady
            override fun play(environment: PlayerEnvironment, videoId: String, startPositionMs: Long) = Unit
            override fun jumpTo(videoId: String, positionMs: Long, own: Boolean) = Unit
            override fun resumeAt(videoId: String, positionMs: Long) = false
            override fun flushProgress() { made.last().target?.let { made.last().onProgress(it.videoId, 60_000, 90_000) } }
            override fun restart() = Unit
            override fun repeatOne(on: Boolean) = Unit
            override var skips: MediaSkips? = null
        },
        queue, CoroutineScope(Dispatchers.Unconfined),
        readQueue = { null }, related = { null }, savedPosition = { 0 }, details = { null }, keepsPositions = { false },
        newRecorder = { id, _ -> object : WatchRecorder {
            override val hasDetails = false
            override fun known(ref: VideoRef) { written += "opened $id" }
            override fun onProgress(videoId: String, positionMs: Long, durationMs: Long, unlessNewerThan: Long) { written += "progress $id" }
            override fun finish() = Unit
        } },
    ).also { made += it }

    /** The app's part: a NowPlaying made anew with the composition, and the sheet as AppRoot makes it. */
    private fun app() = StateRestorationTester(rule).also { tester ->
        tester.setContent {
            val playing = remember { nowPlaying() }
            val state = rememberPlayerSheetState(
                initial = if (playing.target?.minimised == true) PlayerPosition.Minimized else PlayerPosition.Expanded,
                reset = playing.target == null,
            )
            sheet = state
            KeepOpenVideo(playing, state, ready = true, incoming = { link })
        }
        rule.waitForIdle()
    }

    private fun StateRestorationTester.kill() { emulateSavedInstanceStateRestore(); rule.waitForIdle() }

    private fun open(id: String) {
        rule.runOnIdle { made.last().open(id); made.last().queue = PlayQueue("pl", at = "a") }
        rule.waitForIdle()
    }

    @Test fun `the open video comes back paused with its playlist and writes nothing until played`() {
        val app = app()
        open("v")
        app.kill()

        assertEquals(2, made.size)
        val playing = made.last()
        assertEquals(WatchTarget("v", paused = true), playing.target)
        assertEquals("pl", playing.queue?.playlistId)
        assertEquals("a", playing.queue?.at)
        assertEquals(PlayerPosition.Expanded, sheet?.position)
        written.clear()
        playing.known(VideoRef("v", "Title", "Channel", "c", "", 90, 0))
        playing.onProgress("v", 30_000, 90_000)
        assertEquals(emptyList<String>(), written)
        playWhenReady = true
        playing.onProgress("v", 31_000, 90_000)
        assertEquals(listOf("opened v", "progress v"), written)
    }

    @Test fun `a restored video closed without playing leaves no trace, and stays closed`() {
        val app = app()
        open("v")
        app.kill()
        written.clear()
        rule.runOnIdle { made.last().known(VideoRef("v", "Title", "Channel", "c", "", 90, 0)); made.last().close() }
        rule.waitForIdle()
        app.kill()
        assertNull(made.last().target)
        assertEquals(emptyList<String>(), written)
    }

    @Test fun `the bar comes back as the bar, and again after a second kill`() {
        link = YouTubeLink.Search("words")
        val app = app()
        open("v")
        app.kill()
        assertEquals(PlayerPosition.Minimized, sheet?.position)
        link = null
        app.kill()
        assertEquals(WatchTarget("v", paused = true, minimised = true), made.last().target)
        assertEquals(PlayerPosition.Minimized, sheet?.position)
    }

    @Test fun `a link to a video takes its place`() {
        val app = app()
        open("v")
        link = YouTubeLink.Video("other")
        app.kill()
        assertNull(made.last().target)
    }
}
