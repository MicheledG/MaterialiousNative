package it.micheledg.materialious.player.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.down
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.moveBy
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.advanceEventTime
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.printToString
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.up
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import it.micheledg.materialious.player.Phase
import it.micheledg.materialious.player.PlayerUiState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * The player sheet: a finger moves it continuously between the page and the bar, a release settles it by position and
 * velocity, the bar's own controls work, and what is in the video slot is one composition throughout.
 * The window is 400 x 800 dp at 3x, with the bar docked on the bottom edge.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w400dp-h800dp-xxhdpi")
class PlayerSheetTest {
    @get:Rule val rule = createComposeRule()
    private val state = PlayerUiState(videoId = "v", phase = Phase.READY, title = "A video", author = "A channel", durationMs = 600_000)
    private val dock = SheetDock(0f, 1200f, 2400f)
    private lateinit var sheet: PlayerSheetState
    private var closed = 0
    private var videoCompositions = 0

    @Composable
    private fun Host(player: TestPlayer) {
        sheet = rememberPlayerSheetState(initialPosition)
        MaterialTheme {
            PlayerSheet(
                state = sheet, dock = dock, videoAspect = 16f / 9, full = false, onClose = { closed++ },
                miniBar = { MiniPlayerBar(player, state, onClose = { closed++ }) },
                below = { Text("Watch details") },
            ) {
                androidx.compose.runtime.LaunchedEffect(Unit) { videoCompositions++ }
                Box(Modifier.fillMaxSize().testTag("video"))
            }
        }
    }

    private var initialPosition = PlayerPosition.Expanded

    private fun show(position: PlayerPosition, player: TestPlayer = TestPlayer(playing = true)) {
        initialPosition = position
        rule.setContent { Host(player) }
        settle()
    }

    private fun settle() {
        shadowOf(android.os.Looper.getMainLooper()).idle()
        rule.waitForIdle()
    }

    /** The sheet rests where it was sent once its animation is done. */
    private fun assertRestsAt(position: PlayerPosition) {
        rule.waitUntil(3_000) { sheet.position == position }
        settle()
        assertEquals(position, sheet.position)
    }

    private fun videoWidth(): Dp = rule.onNodeWithTag("video").getBoundsInRoot().let { it.right - it.left }
    private fun videoTop(): Dp = rule.onNodeWithTag("video").getBoundsInRoot().top

    @Test
    fun `expanded the video is as wide as the window and the details are under it`() {
        show(PlayerPosition.Expanded)
        assertEquals(400f, videoWidth().value, 0.5f)
        rule.onNodeWithText("Watch details").assertIsDisplayed()
        assertEquals(1f, sheet.progress, 0f)
    }

    @Test
    fun `minimised the video is the thumbnail of the bar`() {
        show(PlayerPosition.Minimized)
        assertEquals(112f, videoWidth().value, 0.5f)
        rule.onNodeWithText("A video").assertIsDisplayed()
        assertEquals(0f, sheet.progress, 0f)
    }

    private fun dragDownHeld(by: Float): Float {
        show(PlayerPosition.Expanded)
        rule.onNodeWithTag("video").performTouchInput { down(center); moveBy(Offset(0f, by / 2)); moveBy(Offset(0f, by / 2)) }
        settle()
        return sheet.progress
    }

    @Test
    fun `dragging the video down shrinks it with the finger instead of jumping`() {
        val progress = dragDownHeld(by = 600f)
        // Still held: it has not settled anywhere, and it is part way (600 px of the 2199 px to the bar, less the touch slop).
        assertEquals(PlayerPosition.Expanded, sheet.position)
        assertTrue("part way: $progress", progress > 0.65f && progress < 0.8f)
        // The picture is where the finger left it: its width is the thumbnail's plus the share of the way still to go.
        assertEquals(112f + (400f - 112f) * progress, videoWidth().value, 2f)
        assertTrue("it moved down with the finger", videoTop().value > 20f)
        rule.onNodeWithTag("video").performTouchInput { up() }
        settle()
    }

    @Test
    fun `dragging further shrinks it further`() {
        val progress = dragDownHeld(by = 1_200f)
        assertTrue("further: $progress", progress > 0.35f && progress < 0.5f)
        assertEquals(112f + (400f - 112f) * progress, videoWidth().value, 2f)
        rule.onNodeWithTag("video").performTouchInput { up() }
        settle()
    }

    @Test
    fun `letting go past the middle settles on the bar`() {
        show(PlayerPosition.Expanded)
        rule.onNodeWithTag("video").performTouchInput { down(center); moveBy(Offset(0f, 700f), 100); moveBy(Offset(0f, 700f), 100); moveBy(Offset(0f, 300f), 100); advanceEventTime(400); up() }
        assertRestsAt(PlayerPosition.Minimized)
        assertEquals(0f, sheet.progress, 0f)
        assertEquals(112f, videoWidth().value, 0.5f)
    }

    @Test
    fun `letting go short of the middle goes back to the page`() {
        show(PlayerPosition.Expanded)
        rule.onNodeWithTag("video").performTouchInput { down(center); moveBy(Offset(0f, 300f), 100); moveBy(Offset(0f, 300f), 100); advanceEventTime(400); up() }
        assertRestsAt(PlayerPosition.Expanded)
        assertEquals(400f, videoWidth().value, 0.5f)
    }

    @Test
    fun `from the bar a short drag up stays and a long one opens the page`() {
        show(PlayerPosition.Minimized)
        rule.onNodeWithText("A video").performTouchInput { down(center); moveBy(Offset(0f, -60f), 100); moveBy(Offset(0f, -60f), 100); advanceEventTime(400); up() }
        settle()
        assertEquals(PlayerPosition.Minimized, sheet.position)
    }

    @Test
    fun `from the bar a long drag up opens the page`() {
        show(PlayerPosition.Minimized)
        rule.onNodeWithText("A video").performTouchInput { down(center); moveBy(Offset(0f, -600f), 100); moveBy(Offset(0f, -600f), 100); moveBy(Offset(0f, -600f), 100); advanceEventTime(400) }
        settle()
        rule.onNodeWithText("A video").performTouchInput { up() }
        assertRestsAt(PlayerPosition.Expanded)
        assertEquals(400f, videoWidth().value, 0.5f)
    }

    @Test
    fun `dragging up from the bar grows the video with the finger`() {
        show(PlayerPosition.Minimized)
        rule.onNodeWithText("A video").performTouchInput { down(center); moveBy(Offset(0f, -400f)); moveBy(Offset(0f, -400f)) }
        settle()
        val progress = sheet.progress
        assertTrue("part way: $progress", progress > 0.1f && progress < 0.9f)
        assertTrue("grown while held: ${videoWidth()}", videoWidth().value > 112f + 20f)
        rule.onNodeWithText("A video").performTouchInput { up() }
        settle()
    }

    @Test
    fun `a tap on the bar opens the page and the picture is the same composition`() {
        show(PlayerPosition.Minimized)
        rule.onNodeWithText("A video").performClick()
        assertRestsAt(PlayerPosition.Expanded)
        assertEquals(400f, videoWidth().value, 0.5f)
        // Minimising and expanding moved the picture; it was composed once.
        assertEquals(1, videoCompositions)
    }

    @Test
    fun `the bar play button pauses without opening the page`() {
        val player = TestPlayer(playing = true)
        show(PlayerPosition.Minimized, player)
        rule.onNodeWithContentDescription("Pause").performClick()
        settle()
        assertTrue(!player.playing)
        assertEquals(PlayerPosition.Minimized, sheet.position)
    }

    @Test
    fun `close and a sideways swipe on the bar close the player`() {
        show(PlayerPosition.Minimized)
        rule.onNodeWithContentDescription("Close").performClick()
        assertEquals(1, closed)
        rule.onNodeWithText("A video").performTouchInput { swipeLeft() }
        settle()
        assertEquals(2, closed)
    }

    @Test
    fun `the details are not touchable once the sheet is a bar`() {
        show(PlayerPosition.Minimized)
        rule.onNodeWithText("Watch details").assertDoesNotExistOrHidden()
    }

    private fun androidx.compose.ui.test.SemanticsNodeInteraction.assertDoesNotExistOrHidden() {
        val nodes = rule.onAllNodesWithTextCount("Watch details")
        assertEquals(0, nodes)
    }

    private fun androidx.compose.ui.test.junit4.ComposeContentTestRule.onAllNodesWithTextCount(text: String) =
        onAllNodes(androidx.compose.ui.test.hasText(text)).fetchSemanticsNodes().count { it.layoutInfo.isPlaced }
}
