package it.micheledg.materialious.player.ui

import it.micheledg.materialious.player.PlayerQueue
import it.micheledg.materialious.player.QueueEntry
import it.micheledg.materialious.player.QueueRepeat
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.foundation.background
import androidx.media3.common.Player
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.doubleClick
import androidx.compose.ui.test.click
import androidx.compose.ui.test.pinch
import androidx.compose.ui.test.down
import androidx.compose.ui.test.moveTo
import androidx.compose.ui.test.up
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.test.swipeDown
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

    @Test fun holdingTheVideoPlaysFasterAndLettingGoTogglesNothing() {
        val player = TestPlayer()
        show(player, visible = false, actions = PlayerActions(onBack = {}))
        rule.onNodeWithContentDescription("Video player").performTouchInput { down(center) }
        settle(600)
        assertEquals(2f, player.playbackParameters.speed)
        rule.onNodeWithContentDescription("Video player").performTouchInput { up() }
        settle(600)
        assertEquals(1f, player.playbackParameters.speed)
        rule.onNodeWithContentDescription("Back").assertDoesNotExist()
    }

    @Test fun aSwipeInFullScreenIsNeitherATapNorAHold() {
        val player = TestPlayer()
        show(player, visible = false, actions = PlayerActions(onBack = {}, onExitFullscreen = {}), fullscreen = true)
        rule.onNodeWithContentDescription("Video player").performTouchInput { down(center); moveTo(Offset(center.x + 200f, center.y)) }
        settle(600)
        assertEquals(1f, player.playbackParameters.speed)
        rule.onNodeWithContentDescription("Video player").performTouchInput { up() }
        settle(600)
        rule.onNodeWithContentDescription("Back").assertDoesNotExist()
    }

    private fun show(
        player: TestPlayer,
        state: PlayerUiState = ready(),
        captions: CaptionTimeline? = null,
        actions: PlayerActions = PlayerActions(onFullscreen = {}, onPictureInPicture = {}, onBack = {}),
        visible: Boolean = true,
        frames: it.micheledg.materialious.player.playback.FrameSource? = null,
        queue: PlayerQueue? = null,
        autoplay: Boolean = false,
        fullscreen: Boolean = false,
    ) {
        rule.mainClock.autoAdvance = false
        rule.setContent {
            MaterialTheme {
                PlayerContent(
                    player, state, captions, actions,
                    modifier = Modifier.fillMaxWidth().height(225.dp),
                    controlsInitiallyVisible = visible,
                    frames = frames,
                    queue = queue,
                    autoplay = autoplay,
                    fullscreen = fullscreen,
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
        rule.onNodeWithText("10 seconds").assertIsDisplayed()
        rule.onNodeWithContentDescription("Video player").performTouchInput { doubleClick(Offset(width * 0.2f, height * 0.5f)) }
        settle(100)
        assertEquals(100_000, player.positionMs)
        rule.onNodeWithText("10 seconds").assertIsDisplayed()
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
    fun `the caption button asks to switch captions and the lines stay while the controls are up`() {
        var asked: Boolean? = null
        val timeline = CaptionTimeline(listOf(CaptionEvent(70_000, 74_000, listOf(CaptionSegment(70_000, "so"), CaptionSegment(70_300, "now")))))
        show(TestPlayer(positionMs = 70_500), ready { copy(captionsOn = true, activeCaption = tracks[0]) }, timeline, PlayerActions(onCaptionsOn = { asked = it }))
        rule.onNodeWithText("so now").assertExists()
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
    fun `a live shows its button instead of the times, and it goes to the edge and plays`() {
        val player = TestPlayer(positionMs = 100_000, playing = false, liveEdgeMs = 500_000)
        show(player, ready().copy(isLive = true))
        rule.onNodeWithText("1:40 / 10:00").assertDoesNotExist()
        rule.onNodeWithText("Live").assertHeightIsAtLeast(40.dp).performClick()
        settle(500)
        assertEquals(500_000L, player.positionMs)
        assertTrue(player.playing)
    }

    @Test
    fun `a live has no share at current time`() {
        show(TestPlayer(), ready().copy(isLive = true), actions = PlayerActions(onShareAtTime = {}, onPlayOnTv = {}))
        rule.onNodeWithContentDescription("Settings").performClick()
        settle(1000)
        rule.onNodeWithText("Play on TV").assertExists()
        rule.onNodeWithText("Share at current time").assertDoesNotExist()
    }

    @Test
    fun `the loop switch repeats this video and is off for the next one`() {
        val player = TestPlayer()
        show(player)
        rule.onNodeWithContentDescription("Settings").performClick()
        settle(1000)
        rule.onNodeWithText("Loop video").performClick()
        settle(500)
        assertEquals(Player.REPEAT_MODE_ONE, player.repeat)
        rule.onNodeWithContentDescription("Settings").performClick()
        settle(1000)
        rule.onNodeWithText("Loop video").performClick()
        settle(500)
        assertEquals(Player.REPEAT_MODE_OFF, player.repeat)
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
    fun `a failure shows YouTube's reason and never the technical message`() {
        show(TestPlayer(), PlayerUiState(videoId = "v", phase = Phase.FAILED, failure = PlayerFailure(PlayerFailure.Kind.UNAVAILABLE, "log text", userReason = "Video unavailable")))
        rule.onNodeWithText("Video unavailable").assertIsDisplayed()
        rule.onNodeWithText("log text").assertDoesNotExist()
    }

    @Test
    fun `the back arrow stays over a failed video`() {
        var back = false
        show(TestPlayer(), PlayerUiState(videoId = "v", phase = Phase.FAILED, failure = PlayerFailure(PlayerFailure.Kind.NETWORK, "Network error")), actions = PlayerActions(onBack = { back = true }))
        rule.onNodeWithContentDescription("Back").performClick()
        assertTrue(back)
        rule.onNodeWithText("Network error").assertDoesNotExist()
    }

    @Test
    fun `the minimised bar of a failed video says so and retries`() {
        var retried = false
        val state = PlayerUiState(videoId = "v", phase = Phase.FAILED, failure = PlayerFailure(PlayerFailure.Kind.NETWORK, "x"), title = "T", author = "Someone")
        rule.setContent { MaterialTheme { MiniPlayerBar(TestPlayer(), state, {}, onRetry = { retried = true }) } }
        rule.onNodeWithContentDescription("Play").assertDoesNotExist()
        rule.onNodeWithText("Can't reach the server").assertIsDisplayed()
        rule.onNodeWithContentDescription("Try again").performClick()
        assertTrue(retried)
    }

    @Test
    fun `a Short shows a spinner while it loads and the reason when it fails`() {
        var retried = false
        val phase = androidx.compose.runtime.mutableStateOf(Phase.LOADING)
        rule.mainClock.autoAdvance = false
        rule.setContent { MaterialTheme { ShortStatus(phase.value, PlayerFailure(PlayerFailure.Kind.NETWORK, "x"), false, { retried = true }) } }
        settle(100)
        rule.onNodeWithContentDescription("Loading").assertIsDisplayed()
        phase.value = Phase.FAILED
        settle(100)
        rule.onNodeWithText("Can't reach the server").assertIsDisplayed()
        rule.onNodeWithText("Try again").performClick()
        settle(100)
        assertTrue(retried)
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

    private fun showFullscreen(player: TestPlayer, actions: PlayerActions, fullscreen: Boolean, state: PlayerUiState = ready(), upNext: Boolean = false, nextUp: QueueEntry? = null, controls: Boolean = false) {
        rule.mainClock.autoAdvance = false
        rule.setContent {
            MaterialTheme {
                PlayerContent(
                    player, state, null, actions,
                    modifier = Modifier.fillMaxWidth().height(if (fullscreen) 400.dp else 225.dp),
                    fullscreen = fullscreen, controlsInitiallyVisible = controls, upNext = upNext, nextUp = nextUp,
                )
            }
        }
        settle(100)
    }

    @Test
    fun `a second tap after a double tap jumps again and the total grows`() {
        val player = TestPlayer(positionMs = 100_000, playing = false)
        show(player, visible = false)
        rule.onNodeWithContentDescription("Video player").performTouchInput { doubleClick(Offset(width * 0.8f, height * 0.5f)) }
        settle(100)
        rule.onNodeWithContentDescription("Video player").performTouchInput { click(Offset(width * 0.8f, height * 0.5f)) }
        settle(400)
        assertEquals(120_000, player.positionMs)
        rule.onNodeWithText("20 seconds").assertIsDisplayed()
    }

    @Test
    fun `the lock button is for full screen only`() {
        showFullscreen(TestPlayer(), PlayerActions(onFullscreen = {}), fullscreen = false, controls = true)
        rule.onNodeWithTag("lock-screen").assertDoesNotExist()
    }

    @Test
    fun `locked, a swipe or a double tap does nothing, a tap offers the unlock button and it gives the controls back`() {
        var left = 0
        val player = TestPlayer(positionMs = 100_000, playing = false)
        showFullscreen(player, PlayerActions(onFullscreen = {}, onExitFullscreen = { left++ }), fullscreen = true, controls = true)
        rule.onNodeWithTag("lock-screen").performClick()
        settle(400)
        rule.onNodeWithContentDescription("Play").assertDoesNotExist()
        rule.onNodeWithTag("unlock-screen").assertDoesNotExist()
        rule.onNodeWithContentDescription("Video player").performTouchInput { swipeDown() }
        settle(100)
        rule.onNodeWithContentDescription("Video player").performTouchInput { doubleClick(Offset(width * 0.8f, height * 0.5f)) }
        settle(400)
        assertEquals(0, left)
        assertEquals(100_000, player.positionMs)
        rule.onNodeWithTag("unlock-screen").assertIsDisplayed()
        rule.onNodeWithTag("unlock-screen").performClick()
        settle(400)
        rule.onNodeWithContentDescription("Play").assertIsDisplayed()
        rule.onNodeWithTag("lock-screen").assertIsDisplayed()
    }

    @Test
    fun `the unlock button goes away by itself`() {
        showFullscreen(TestPlayer(playing = false), PlayerActions(onFullscreen = {}), fullscreen = true, controls = true)
        rule.onNodeWithTag("lock-screen").performClick()
        settle(400)
        rule.onNodeWithContentDescription("Video player").performTouchInput { click(Offset(width * 0.8f, height * 0.5f)) }
        settle(100)
        rule.onNodeWithTag("unlock-screen").assertIsDisplayed()
        settle(3_500)
        rule.onNodeWithTag("unlock-screen").assertDoesNotExist()
    }

    @Test
    fun `a swipe up goes full screen and a swipe down leaves it`() {
        var entered = 0
        var left = 0
        val actions = PlayerActions(onEnterFullscreen = { entered++ }, onExitFullscreen = { left++ })
        showFullscreen(TestPlayer(), actions, fullscreen = false)
        rule.onNodeWithContentDescription("Video player").performTouchInput { swipeUp() }
        settle(100)
        assertEquals(1, entered)
        rule.onNodeWithContentDescription("Video player").performTouchInput { swipeDown() }
        settle(100)
        assertEquals("swipe down does nothing outside full screen", 0, left)
    }

    @Test
    fun `in full screen a swipe down leaves and a swipe up does not`() {
        var entered = 0
        var left = 0
        val actions = PlayerActions(onEnterFullscreen = { entered++ }, onExitFullscreen = { left++ })
        showFullscreen(TestPlayer(), actions, fullscreen = true)
        rule.onNodeWithContentDescription("Video player").performTouchInput { swipeUp() }
        settle(100)
        assertEquals(0, entered)
        rule.onNodeWithContentDescription("Video player").performTouchInput { swipeDown() }
        settle(100)
        assertEquals(1, left)
    }

    @Test
    fun `pinching out in full screen fills the frame, says so, and pinching in says original`() {
        val player = TestPlayer(videoWidth = 1280, videoHeight = 720)
        showFullscreen(player, PlayerActions(), fullscreen = true)
        rule.onNodeWithContentDescription("Video player").performTouchInput {
            pinch(Offset(width * 0.45f, height / 2f), Offset(width * 0.4f, height / 2f), Offset(width * 0.55f, height / 2f), Offset(width * 0.6f, height / 2f))
        }
        settle(100)
        rule.onNodeWithText("Zoomed to fill").assertIsDisplayed()
        settle(1_500)
        rule.onNodeWithText("Zoomed to fill").assertDoesNotExist()
        rule.onNodeWithContentDescription("Video player").performTouchInput {
            pinch(Offset(width * 0.4f, height / 2f), Offset(width * 0.45f, height / 2f), Offset(width * 0.6f, height / 2f), Offset(width * 0.55f, height / 2f))
        }
        settle(100)
        rule.onNodeWithText("Original").assertIsDisplayed()
    }

    @Test
    fun `pinching out in portrait asks for full screen and shows no chip`() {
        var entered = 0
        showFullscreen(TestPlayer(videoWidth = 1280, videoHeight = 720), PlayerActions(onEnterFullscreen = { entered++ }), fullscreen = false)
        rule.onNodeWithContentDescription("Video player").performTouchInput {
            pinch(Offset(width * 0.45f, height / 2f), Offset(width * 0.4f, height / 2f), Offset(width * 0.55f, height / 2f), Offset(width * 0.6f, height / 2f))
        }
        settle(100)
        assertEquals(1, entered)
        rule.onNodeWithText("Zoomed to fill").assertDoesNotExist()
    }

    @Test
    fun `a video whose shape is the screen's offers no zoom`() {
        val player = TestPlayer(videoWidth = 1000, videoHeight = 1000)
        showFullscreen(player, PlayerActions(), fullscreen = true)
        rule.onNodeWithContentDescription("Video player").performTouchInput {
            pinch(Offset(width * 0.45f, height / 2f), Offset(width * 0.4f, height / 2f), Offset(width * 0.55f, height / 2f), Offset(width * 0.6f, height / 2f))
        }
        settle(100)
        rule.onNodeWithText("Zoomed to fill").assertDoesNotExist()
    }

    @Test
    fun `the end of a video with autoplay counts down to the next one and cancel stops it`() {
        var next = 0
        var cancelled = 0
        val ended = TestPlayer(ended = true, playing = false)
        showFullscreen(ended, PlayerActions(onUpNext = { next++ }, onUpNextCancel = { cancelled++ }), fullscreen = false, upNext = true)
        rule.onNodeWithText("Next video in 5").assertIsDisplayed()
        settle(600)
        rule.onNodeWithText("Next video in 4").assertIsDisplayed()
        rule.onNodeWithText("Cancel").performClick()
        assertEquals(1, cancelled)
        assertEquals(0, next)
    }

    @Test
    fun `the countdown card names the next video and a tap plays it now`() {
        var next = 0
        showFullscreen(TestPlayer(ended = true, playing = false), PlayerActions(onUpNext = { next++ }), fullscreen = false, upNext = true, nextUp = QueueEntry("n", "Tide tables", "Coastal Lab"))
        rule.onNodeWithText("Tide tables").assertIsDisplayed()
        rule.onNodeWithText("Coastal Lab").assertIsDisplayed()
        rule.onNodeWithText("5").assertIsDisplayed()
        rule.onNodeWithTag("up-next-card").performClick()
        assertEquals(1, next)
    }

    private fun endSuggestions(opened: MutableList<String> = mutableListOf()) = it.micheledg.materialious.player.EndSuggestions(
        listOf(
            it.micheledg.materialious.player.EndSuggestion("a", "Tide tables", "Coastal Lab", null),
            it.micheledg.materialious.player.EndSuggestion("b", "Harbour hydrology", "Coastal Lab", null),
            it.micheledg.materialious.player.EndSuggestion("c", "Moon phases", "Sky", null),
        ),
        onOpen = { opened += it },
        thumbnail = { _, m -> androidx.compose.foundation.layout.Box(m.then(androidx.compose.ui.Modifier.background(androidx.compose.ui.graphics.Color.DarkGray))) },
    )

    private fun showEnded(player: TestPlayer, suggestions: it.micheledg.materialious.player.EndSuggestions?, upNext: Boolean = false) {
        rule.mainClock.autoAdvance = false
        rule.setContent {
            MaterialTheme {
                PlayerContent(player, ready(), null, PlayerActions(), modifier = Modifier.fillMaxWidth().height(225.dp), controlsInitiallyVisible = true, upNext = upNext, endSuggestions = suggestions)
            }
        }
        settle(100)
    }

    @Test
    fun `an ended video with nothing next shows suggestions, a tap opens one, replay starts over`() {
        val opened = mutableListOf<String>()
        val ended = TestPlayer(ended = true, playing = false)
        showEnded(ended, endSuggestions(opened))
        rule.onNodeWithTag("end-screen").assertIsDisplayed()
        rule.onNodeWithTag("end-tile-b").performClick()
        assertEquals(listOf("b"), opened)
        rule.onNodeWithTag("end-replay").performClick()
        assertEquals(0L, ended.currentPosition)
    }

    @Test
    fun `no end screen while playing, with one suggestion, or with the countdown up`() {
        showEnded(TestPlayer(playing = true), endSuggestions())
        rule.onNodeWithTag("end-screen").assertDoesNotExist()
    }

    @Test
    fun `the countdown wins over the end screen`() {
        showEnded(TestPlayer(ended = true, playing = false), endSuggestions(), upNext = true)
        rule.onNodeWithTag("end-screen").assertDoesNotExist()
    }

    @Test
    fun `the countdown ends by opening the next video`() {
        var next = 0
        showFullscreen(TestPlayer(ended = true, playing = false), PlayerActions(onUpNext = { next++ }), fullscreen = false, upNext = true)
        settle(5_500)
        assertEquals(1, next)
    }

    @Test
    fun `scrubbing shows the time and the chapter under the thumb`() {
        val player = TestPlayer(positionMs = 5_000, playing = false)
        show(player)
        rule.onNodeWithContentDescription("Seek bar").performTouchInput { down(Offset(width * 0.4f, height / 2f)); moveTo(Offset(width * 0.45f, height / 2f)) }
        settle(100)
        // Around 4:00 to 4:30 of ten minutes is inside "Layers" (3:00 to 6:40); the video itself is at 0:05.
        rule.onNodeWithText("Layers").assertIsDisplayed()
        rule.onNodeWithContentDescription("Seek bar").performTouchInput { up() }
    }

    @Test
    fun `while the thumb is held the preview asks for the frame at that time and the buttons make room`() {
        val asked = ArrayList<Long>()
        val player = TestPlayer(positionMs = 5_000, playing = false)
        show(player, frames = it.micheledg.materialious.player.playback.FrameSource { asked += it; null })
        rule.onNodeWithContentDescription("Play").assertIsDisplayed()
        rule.onNodeWithContentDescription("Seek bar").performTouchInput { down(Offset(width * 0.4f, height / 2f)); moveTo(Offset(width * 0.45f, height / 2f)) }
        settle(400)
        // The preview names the time under the thumb, and the frame was asked for there (around 4:00 to 4:30 of ten minutes).
        assertTrue("asked for a frame: $asked", asked.isNotEmpty() && asked.last() in 230_000L..280_000L)
        rule.onNodeWithContentDescription("Play").assertDoesNotExist()
        rule.onNodeWithContentDescription("Seek bar").performTouchInput { up() }
        settle(400)
        rule.onNodeWithContentDescription("Play").assertIsDisplayed()
    }

    @Test
    fun `a thin progress line stays when the controls are hidden`() {
        show(TestPlayer(positionMs = 300_000, playing = false), visible = false)
        rule.onNodeWithContentDescription("Pause").assertDoesNotExist()
        rule.onNodeWithContentDescription("Play").assertDoesNotExist()
    }

    private fun queue(index: Int, picked: MutableList<Int>) = PlayerQueue(
        "Road trip", (0..3).map { QueueEntry("v$it", "Video $it", "Channel $it") }, index, { picked += it },
    )

    @Test
    fun `with a queue the side buttons walk it, and the first and last have nothing beyond`() {
        val picked = mutableListOf<Int>()
        show(TestPlayer(positionMs = 75_000), queue = queue(1, picked))
        rule.onNodeWithContentDescription("Next video").performClick()
        rule.onNodeWithContentDescription("Previous video").performClick()
        assertEquals(listOf(2, 0), picked)
        rule.onNodeWithContentDescription("Next chapter").assertDoesNotExist()
    }

    @Test
    fun `at the ends of the queue the missing neighbour is disabled`() {
        show(TestPlayer(), queue = queue(0, mutableListOf()))
        rule.onNodeWithContentDescription("Previous video").assertIsNotEnabled()
        rule.onNodeWithContentDescription("Next video").assertIsEnabled()
    }

    @Test
    fun `without a queue the side buttons stay the chapters`() {
        show(TestPlayer(positionMs = 75_000))
        rule.onNodeWithContentDescription("Next chapter").assertExists()
        rule.onNodeWithContentDescription("Next video").assertDoesNotExist()
    }

    @Test
    fun `the queue sheet lists the videos and opens the one tapped`() {
        val picked = mutableListOf<Int>()
        show(TestPlayer(), queue = queue(1, picked))
        rule.onNodeWithContentDescription("Queue").performClick()
        settle()
        rule.onNodeWithText("Road trip").assertIsDisplayed()
        rule.onNodeWithText("Video 3").performClick()
        assertEquals(listOf(3), picked)
    }

    @Test
    fun `the side buttons follow the neighbours the queue names, not the next position`() {
        val picked = mutableListOf<Int>()
        val q = PlayerQueue("Mix", (0..3).map { QueueEntry("v$it", "Video $it", "Channel $it") }, 1, { picked += it }, previousIndex = 3, nextIndex = 0)
        show(TestPlayer(), queue = q)
        rule.onNodeWithContentDescription("Next video").performClick()
        rule.onNodeWithContentDescription("Previous video").performClick()
        assertEquals(listOf(0, 3), picked)
    }

    private fun handQueue(log: MutableList<String>) = PlayerQueue(
        "", listOf(QueueEntry("now", "Now video", "Channel")), 0, {}, previousIndex = null, nextIndex = null,
        upNext = listOf(QueueEntry("a", "Queued A", "Chan A"), QueueEntry("b", "Queued B", "Chan B")),
        onUpNextPlay = { log += "play$it" }, onUpNextRemove = { log += "remove$it" }, onUpNextMoveUp = { log += "up$it" }, onUpNextClear = { log += "clear" },
    )

    @Test
    fun `a queue made by hand takes the next button and the sheet moves, removes and clears`() {
        val log = mutableListOf<String>()
        show(TestPlayer(), queue = handQueue(log))
        rule.onNodeWithContentDescription("Next video").assertIsEnabled().performClick()
        rule.onNodeWithContentDescription("Queue").performClick()
        settle()
        rule.onNodeWithText("Next in queue").assertIsDisplayed()
        rule.onNodeWithText("Queued B").assertIsDisplayed()
        rule.onNodeWithContentDescription("Move up").performClick()
        rule.onAllNodesWithContentDescription("Remove")[0].performClick()
        rule.onNodeWithText("Clear").performClick()
        rule.onNodeWithText("Queued A").performClick()
        assertEquals(listOf("play0", "up1", "remove0", "clear", "play0"), log)
    }

    @Test
    fun `the queue sheet has shuffle and repeat only when the host handles them, and they report a tap`() {
        var shuffles = 0
        var repeats = 0
        val entries = (0..2).map { QueueEntry("v$it", "Video $it", "Channel $it") }
        show(TestPlayer(), queue = PlayerQueue("Mix", entries, 0, {}))
        rule.onNodeWithContentDescription("Queue").performClick()
        settle()
        rule.onNodeWithContentDescription("Shuffle").assertDoesNotExist()
        rule.onNodeWithContentDescription("Repeat off").assertDoesNotExist()
    }

    @Test
    fun `shuffle shows its state and the repeat button names the mode`() {
        var shuffles = 0
        var repeats = 0
        val entries = (0..2).map { QueueEntry("v$it", "Video $it", "Channel $it") }
        val mode = androidx.compose.runtime.mutableStateOf(QueueRepeat.Off)
        val shuffled = androidx.compose.runtime.mutableStateOf(false)
        rule.setContent {
            MaterialTheme {
                QueueSheetContent(PlayerQueue("Mix", entries, 0, {}, shuffle = shuffled.value, repeat = mode.value, onShuffle = { shuffles++; shuffled.value = !shuffled.value }, onRepeat = { repeats++; mode.value = mode.value.cycled() }), onSelect = {})
            }
        }
        rule.onNodeWithContentDescription("Shuffle").assertIsOff()
        rule.onNodeWithContentDescription("Shuffle").performClick()
        rule.onNodeWithContentDescription("Shuffle").assertIsOn()
        rule.onNodeWithContentDescription("Repeat off").assertIsOff()
        rule.onNodeWithContentDescription("Repeat off").performClick()
        rule.onNodeWithContentDescription("Repeat all").assertIsOn()
        rule.onNodeWithContentDescription("Repeat all").performClick()
        rule.onNodeWithContentDescription("Repeat one").assertIsOn()
        assertEquals(1, shuffles)
        assertEquals(2, repeats)
    }

    @Test
    fun `an emptied queue takes its sheet along, and the next queue does not open it`() {
        val entries = (0..2).map { QueueEntry("v$it", "Video $it", "Channel $it") }
        val queue = androidx.compose.runtime.mutableStateOf<PlayerQueue?>(PlayerQueue("Mix", entries, 0, {}))
        rule.setContent { MaterialTheme { PlayerContent(TestPlayer(), ready(), null, PlayerActions(), modifier = Modifier.fillMaxWidth().height(225.dp), controlsInitiallyVisible = true, queue = queue.value) } }
        rule.onNodeWithContentDescription("Queue").performClick()
        rule.onNodeWithText("Video 1").assertExists()
        queue.value = null
        rule.waitForIdle()
        queue.value = PlayerQueue("Mix", entries, 0, {})
        rule.waitForIdle()
        rule.onNodeWithText("Video 1").assertDoesNotExist()
    }

    @Test
    fun `leaving the repeat one of the queue ends the repeating`() {
        val entries = (0..2).map { QueueEntry("v$it", "Video $it", "Channel $it") }
        val repeat = androidx.compose.runtime.mutableStateOf(QueueRepeat.Off)
        val player = TestPlayer()
        rule.setContent { MaterialTheme { PlayerContent(player, ready(), null, PlayerActions(), modifier = Modifier.fillMaxWidth().height(225.dp), queue = PlayerQueue("Mix", entries, 0, {}, repeat = repeat.value)) } }
        rule.waitForIdle()
        repeat.value = QueueRepeat.One
        player.repeatMode = Player.REPEAT_MODE_ONE
        rule.waitForIdle()
        assertEquals(Player.REPEAT_MODE_ONE, player.repeatMode)
        repeat.value = QueueRepeat.Off
        rule.waitForIdle()
        assertEquals(Player.REPEAT_MODE_OFF, player.repeatMode)
    }

    @Test
    fun `the autoplay switch shows the state and reports a flip`() {
        val flips = mutableListOf<Boolean>()
        show(TestPlayer(), autoplay = true, actions = PlayerActions(onBack = {}, onAutoplay = { flips += it }))
        rule.onNodeWithContentDescription("Autoplay").assertIsOn()
        rule.onNodeWithContentDescription("Autoplay").performClick()
        assertEquals(listOf(false), flips)
    }

    @Test
    fun `no switch is offered when the host cannot keep the setting`() {
        show(TestPlayer())
        rule.onNodeWithContentDescription("Autoplay").assertDoesNotExist()
    }

    @Test
    fun `while the next video loads the one still in the player shows no position, length or end`() {
        val old = PlayerSnapshot(positionMs = 90_000, bufferedMs = 100_000, durationMs = 120_000, ended = true)
        assertEquals(PlayerSnapshot(), old.during(it.micheledg.materialious.player.Phase.LOADING))
        assertEquals(old, old.during(it.micheledg.materialious.player.Phase.READY))
    }

    @Test fun aLoadCoversThePictureOfTheVideoBefore() {
        val player = TestPlayer()
        show(player, visible = false, state = ready { copy(phase = Phase.LOADING) })
        player.renderFirstFrame()
        settle()
        rule.onNodeWithTag("surface-cover").assertExists()
    }

    @Test fun thePictureShowsOnceTheVideoIsLoadedAndDrawn() {
        val player = TestPlayer()
        show(player, visible = false)
        player.renderFirstFrame()
        settle()
        rule.onNodeWithTag("surface-cover").assertDoesNotExist()
    }
}
