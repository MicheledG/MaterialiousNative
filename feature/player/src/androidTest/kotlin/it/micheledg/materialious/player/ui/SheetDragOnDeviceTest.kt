package it.micheledg.materialious.player.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.test.swipeUp
import androidx.compose.runtime.snapshotFlow
import androidx.test.ext.junit.runners.AndroidJUnit4
import it.micheledg.materialious.player.Phase
import it.micheledg.materialious.player.PlayerUiState
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.GlobalScope
import kotlinx.coroutines.launch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.util.Collections

/**
 * The drag on a real device: while a finger moves the video down the sheet follows it through many in-between steps (it is
 * not a jump at the end), and the same going up from the bar. Needs an emulator or a phone.
 */
@RunWith(AndroidJUnit4::class)
class SheetDragOnDeviceTest {
    @get:Rule val rule = createComposeRule()
    private val state = PlayerUiState(videoId = "v", phase = Phase.READY, title = "A video", author = "A channel", durationMs = 600_000)
    private lateinit var sheet: PlayerSheetState

    private fun show(position: PlayerPosition) {
        rule.setContent {
            sheet = rememberPlayerSheetState(position)
            val density = LocalDensity.current
            MaterialTheme {
                androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxSize()) {
                    val w = with(density) { maxWidth.toPx() }
                    val h = with(density) { maxHeight.toPx() }
                    PlayerSheet(
                        sheet, SheetDock(0f, w, h), 16f / 9, false, {},
                        miniBar = { MiniPlayerBar(TestPlayer(), state, {}) },
                        below = { Text("Details") },
                    ) { Box(Modifier.fillMaxSize().testTag("video")) }
                }
            }
        }
        rule.waitForIdle()
    }

    private fun watch(): MutableList<Float> {
        val seen = Collections.synchronizedList(ArrayList<Float>())
        @Suppress("OPT_IN_USAGE")
        GlobalScope.launch(start = CoroutineStart.UNDISPATCHED) { snapshotFlow { sheet.progress }.collect { seen += it } }
        return seen
    }

    @Test
    fun draggingDownMovesThroughManyStepsNotOneJump() {
        show(PlayerPosition.Expanded)
        val seen = watch()
        // A drag of about 30 percent of the way, held: the sheet is part way and went there step by step.
        rule.onNodeWithTag("video").performTouchInput { swipeDown(startY = top + 10f, endY = top + 700f, durationMillis = 2_000) }
        // The device may be slow: give the settle all the time it needs.
        Thread.sleep(3_000)
        rule.waitForIdle()
        val steps = seen.toList().distinct()
        val between = steps.filter { it in 0.05f..0.95f }
        assertTrue("many in-between positions, saw ${steps.size}: $steps", between.size >= 8)
        // Going down only grows the distance: the progress never goes up on the way (before the spring settles).
        val firstLow = steps.indexOfFirst { it < 0.5f }
        assertTrue(firstLow >= 0)
        val biggestStep = steps.zipWithNext { a, b -> kotlin.math.abs(a - b) }.maxOrNull() ?: 0f
        assertTrue("no single jump: $biggestStep", biggestStep < 0.35f)
    }

    @Test
    fun draggingUpFromTheBarGrowsThePictureStepByStep() {
        show(PlayerPosition.Minimized)
        val seen = watch()
        rule.onNodeWithTag("video").performTouchInput { swipeUp(startY = bottom - 5f, endY = bottom - 5f - 900f, durationMillis = 2_000) }
        Thread.sleep(3_000)
        rule.waitForIdle()
        val all = seen.toList().distinct()
        val between = all.filter { it in 0.05f..0.95f }
        assertTrue("many in-between positions (all values: $all, end ${sheet.progress} ${sheet.position}): $between", between.size >= 8)
        assertEquals(PlayerPosition.Expanded, sheet.position)
    }
}
