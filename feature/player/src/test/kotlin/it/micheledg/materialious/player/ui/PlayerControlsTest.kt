package it.micheledg.materialious.player.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.doubleClick
import androidx.compose.ui.test.click
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import it.micheledg.materialious.player.Phase
import it.micheledg.materialious.player.PlayerUiState
import it.micheledg.materialious.player.captions.CaptionEvent
import it.micheledg.materialious.player.captions.CaptionSegment
import it.micheledg.materialious.player.captions.CaptionTimeline
import it.micheledg.materialious.player.captions.CaptionTrackInfo
import it.micheledg.materialious.player.chapters.Chapter
import it.micheledg.materialious.player.chapters.Chapters
import it.micheledg.materialious.player.playback.PlayerFailure
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w400dp-h800dp-xxhdpi")
class PlayerControlsTest {
    @get:Rule
    val rule = createComposeRule()

    private val chapters = Chapters(listOf(Chapter(0, "Introduction"), Chapter(60_000, "What are neurons?"), Chapter(180_000, "Layers"), Chapter(400_000, "Outro")))
    private val tracks = listOf(
        CaptionTrackInfo("https://t/?lang=en", "en", "English", false, true),
        CaptionTrackInfo("https://t/?lang=en&kind=asr", "en", "English (auto-generated)", true, true),
    )
    private fun ready(extra: PlayerUiState.() -> PlayerUiState = { this }) = PlayerUiState(
        videoId = "v", phase = Phase.READY, title = "But what is a neural network?", durationMs = 600_000, chapters = chapters,
        heights = listOf(1080, 720, 480), playingHeight = 720, captionTracks = tracks,
    ).extra()

    /** Lets the player's posted events and the animations run. */
    private fun settle(ms: Long = 300) {
        shadowOf(android.os.Looper.getMainLooper()).idle()
        rule.mainClock.advanceTimeBy(ms)
        shadowOf(android.os.Looper.getMainLooper()).idle()
        rule.mainClock.advanceTimeBy(ms)
    }

    private fun show(
        player: TestPlayer,
        state: PlayerUiState = ready(),
        captions: CaptionTimeline? = null,
        actions: PlayerActions = PlayerActions(onFullscreen = {}, onPictureInPicture = {}, onBack = {}),
        visible: Boolean = true,
    ) {
        rule.mainClock.autoAdvance = false
        rule.setContent {
            MaterialTheme {
                PlayerContent(
                    player, state, captions, actions,
                    modifier = Modifier.fillMaxWidth().height(225.dp),
                    controlsInitiallyVisible = visible,
                )
            }
        }
        settle(100)
    }

    @Test
    fun `the controls show the title, the time, the chapter and pause while playing`() {
        show(TestPlayer(positionMs = 75_000))
        rule.onNodeWithText("But what is a neural network?").assertIsDisplayed()
        rule.onNodeWithText("1:15 / 10:00").assertIsDisplayed()
        rule.onNodeWithText("What are neurons?").assertIsDisplayed()
        rule.onNodeWithContentDescription("Pause").assertIsDisplayed()
    }

    @Test
    fun `a tap on the video hides the controls and another one shows them`() {
        show(TestPlayer())
        rule.onNodeWithContentDescription("Video player").performTouchInput { click(Offset(width / 2f, height / 2f - 60f)) }
        settle(400)
        rule.onNodeWithContentDescription("Pause").assertDoesNotExist()
        rule.onNodeWithContentDescription("Video player").performTouchInput { click(Offset(width / 2f, height / 2f - 60f)) }
        settle(400)
        rule.onNodeWithContentDescription("Pause").assertIsDisplayed()
    }

    @Test
    fun `the controls hide by themselves after a few seconds of playing`() {
        show(TestPlayer())
        rule.mainClock.advanceTimeBy(4_000)
        rule.onNodeWithContentDescription("Pause").assertDoesNotExist()
    }

    @Test
    fun `a double tap on the right jumps forward 10 seconds, on the left back`() {
        val player = TestPlayer(positionMs = 100_000, playing = false)
        show(player, visible = false)
        rule.onNodeWithContentDescription("Video player").performTouchInput { doubleClick(Offset(width * 0.8f, height * 0.5f)) }
        settle(100)
        assertEquals(110_000, player.positionMs)
        rule.onNodeWithText("+10 s").assertIsDisplayed()
        rule.onNodeWithContentDescription("Video player").performTouchInput { doubleClick(Offset(width * 0.2f, height * 0.5f)) }
        settle(100)
        assertEquals(100_000, player.positionMs)
        rule.onNodeWithText("-10 s").assertIsDisplayed()
    }

    @Test
    fun `a jump never leaves the video`() {
        val player = TestPlayer(positionMs = 4_000, playing = false)
        show(player, visible = false)
        rule.onNodeWithContentDescription("Video player").performTouchInput { doubleClick(Offset(width * 0.2f, height * 0.5f)) }
        settle(100)
        assertEquals(0, player.positionMs)
    }

    @Test
    fun `holding plays at 2x and letting go restores the speed`() {
        val player = TestPlayer(speed = 1.25f)
        show(player, visible = false)
        rule.onNodeWithContentDescription("Video player").performTouchInput { down(Offset(width / 2f, height / 2f)) }
        settle(1_000)
        assertEquals(2f, player.speed, 0f)
        rule.onNodeWithText("2x").assertIsDisplayed()
        rule.onNodeWithContentDescription("Video player").performTouchInput { up() }
        settle(100)
        assertEquals(1.25f, player.speed, 0f)
    }

    @Test
    fun `a short press does not change the speed`() {
        val player = TestPlayer()
        show(player, visible = false)
        rule.onNodeWithContentDescription("Video player").performTouchInput { click() }
        settle(1_000)
        assertEquals(1f, player.speed, 0f)
    }

    @Test
    fun `pause and play buttons drive the player`() {
        val player = TestPlayer()
        show(player)
        rule.onNodeWithContentDescription("Pause").performClick()
        settle(100)
        assertTrue(!player.playing)
        rule.onNodeWithContentDescription("Play").performClick()
        settle(100)
        assertTrue(player.playing)
    }

    @Test
    fun `next chapter goes to the next start, previous restarts and then goes back`() {
        val player = TestPlayer(positionMs = 75_000, playing = false)
        show(player)
        rule.onNodeWithContentDescription("Next chapter").performClick()
        settle(100)
        assertEquals(180_000, player.positionMs)
        // Right after a chapter start, previous goes to the chapter before.
        player.moveTo(181_000)
        settle(600)
        rule.onNodeWithContentDescription("Previous chapter").performClick()
        settle(100)
        assertEquals(60_000, player.positionMs)
        // Later in a chapter it restarts that chapter.
        player.moveTo(100_000)
        settle(600)
        rule.onNodeWithContentDescription("Previous chapter").performClick()
        settle(100)
        assertEquals(60_000, player.positionMs)
    }

    @Test
    fun `tapping the chapter title opens the list and a chapter seeks`() {
        val player = TestPlayer(positionMs = 75_000, playing = false)
        show(player)
        rule.onNodeWithText("What are neurons?").performClick()
        settle(1000)
        rule.onNodeWithText("Layers").assertIsDisplayed()
        rule.onNodeWithText("3:00").assertIsDisplayed()
        rule.onNodeWithText("Layers").performClick()
        settle(1000)
        assertEquals(180_000, player.positionMs)
        rule.onNodeWithText("Outro").assertDoesNotExist()
    }

    @Test
    fun `no chapter buttons when the video has none`() {
        show(TestPlayer(), ready { copy(chapters = Chapters(emptyList())) })
        rule.onNodeWithContentDescription("Next chapter").assertDoesNotExist()
        rule.onNodeWithContentDescription("Previous chapter").assertDoesNotExist()
    }

    @Test
    fun `the caption button asks to switch captions and the lines give way to the controls`() {
        var asked: Boolean? = null
        val timeline = CaptionTimeline(listOf(CaptionEvent(70_000, 74_000, listOf(CaptionSegment(70_000, "so"), CaptionSegment(70_300, "now")))))
        show(TestPlayer(positionMs = 70_500), ready { copy(captionsOn = true, activeCaption = tracks[0]) }, timeline, PlayerActions(onCaptionsOn = { asked = it }))
        rule.onNodeWithText("so now").assertDoesNotExist()
        rule.onNodeWithContentDescription("Turn captions off").performClick()
        assertEquals(false, asked)
    }

    @Test
    fun `settings offer quality, speed and captions`() {
        var quality: Int? = -1
        val player = TestPlayer()
        show(player, actions = PlayerActions(onQuality = { quality = it }))
        rule.onNodeWithContentDescription("Settings").performClick()
        settle(1000)
        rule.onNodeWithText("Auto (720p)").assertIsDisplayed()
        rule.onNodeWithText("Quality").performClick()
        settle(500)
        rule.onNodeWithText("480p").performClick()
        settle(500)
        assertEquals(480, quality)

        rule.onNodeWithContentDescription("Settings").performClick()
        settle(1000)
        rule.onNodeWithText("Playback speed").performClick()
        settle(500)
        rule.onNodeWithText("1.5x").performClick()
        settle(500)
        assertEquals(1.5f, player.speed, 0f)
    }

    @Test
    fun `a failure shows what happened and a retry button`() {
        var retried = false
        val state = PlayerUiState(videoId = "v", phase = Phase.FAILED, failure = PlayerFailure(PlayerFailure.Kind.BOT_CHECK, "Sign in to confirm you're not a bot"))
        show(TestPlayer(), state, actions = PlayerActions(onRetry = { retried = true }))
        rule.onNodeWithText("YouTube is checking this connection").assertIsDisplayed()
        rule.onNodeWithText("Try again").performClick()
        assertTrue(retried)
    }

    @Test
    fun `an unavailable video has no retry button`() {
        val state = PlayerUiState(videoId = "v", phase = Phase.FAILED, failure = PlayerFailure(PlayerFailure.Kind.UNAVAILABLE, "Video unavailable"))
        show(TestPlayer(), state)
        rule.onNodeWithText("This video can't be played").assertIsDisplayed()
        rule.onNodeWithText("Try again").assertDoesNotExist()
    }

    @Test
    fun `nothing but the video shows in picture in picture`() {
        rule.mainClock.autoAdvance = false
        rule.setContent {
            MaterialTheme { PlayerContent(TestPlayer(), ready(), null, PlayerActions(), inPictureInPicture = true, modifier = Modifier.height(120.dp)) }
        }
        settle(100)
        rule.onNodeWithContentDescription("Pause").assertDoesNotExist()
    }
}
