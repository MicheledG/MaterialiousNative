package it.micheledg.materialious.player.ui

import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.TestMonotonicFrameClock
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The settle rule of the sheet (two anchors, a third of the way or a fling decides) and the geometry of every point between. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
@OptIn(ExperimentalTestApi::class, ExperimentalCoroutinesApi::class)
class PlayerSheetStateTest {
    private fun sheet(initial: PlayerPosition = PlayerPosition.Expanded) =
        PlayerSheetState(initial, velocityThresholdPx = { 300f }).also { it.setDistance(1_000f) }

    private suspend fun kotlinx.coroutines.test.TestScope.drag(sheet: PlayerSheetState, by: Float, velocity: Float) {
        withContext(TestMonotonicFrameClock(this)) {
            sheet.draggable.dispatchRawDelta(by)
            sheet.settle(velocity)
        }
    }

    @Test
    fun `progress is the share of the way from the bar to the page`() {
        assertEquals(1f, sheetProgress(0f, 1_000f, expanded = true), 0f)
        assertEquals(0.75f, sheetProgress(250f, 1_000f, expanded = true), 0.0001f)
        assertEquals(0f, sheetProgress(1_000f, 1_000f, expanded = false), 0f)
        // Before the anchors exist it is whole in the position it goes to; past the ends it is clamped.
        assertEquals(1f, sheetProgress(Float.NaN, Float.NaN, expanded = true), 0f)
        assertEquals(0f, sheetProgress(Float.NaN, Float.NaN, expanded = false), 0f)
        assertEquals(0f, sheetProgress(1_500f, 1_000f, expanded = true), 0f)
    }

    @Test
    fun `a release short of a third of the way, without speed, goes back to the page`() = runTest {
        val s = sheet()
        drag(s, 250f, 0f)
        assertEquals(PlayerPosition.Expanded, s.position)
        assertEquals(1f, s.progress, 0f)
    }

    @Test
    fun `a release past a third of the way, without speed, settles on the bar`() = runTest {
        val s = sheet()
        drag(s, 350f, 0f)
        assertEquals(PlayerPosition.Minimized, s.position)
        assertEquals(0f, s.progress, 0f)
    }

    @Test
    fun `a fast flick down from the top settles on the bar though it is short`() = runTest {
        val s = sheet()
        drag(s, 150f, 2_500f)
        assertEquals(PlayerPosition.Minimized, s.position)
    }

    @Test
    fun `a fast flick up from the bar opens the page though it is short`() = runTest {
        val s = sheet(PlayerPosition.Minimized)
        drag(s, -150f, -2_500f)
        assertEquals(PlayerPosition.Expanded, s.position)
    }

    @Test
    fun `a flick against the move wins over the position`() = runTest {
        val s = sheet()
        // Dragged 80 percent of the way down, then flicked up: back to the page.
        drag(s, 800f, -2_500f)
        assertEquals(PlayerPosition.Expanded, s.position)
    }

    @Test
    fun `expand and minimize are animations to the anchors`() = runTest {
        val s = sheet()
        withContext(TestMonotonicFrameClock(this)) {
            s.minimize()
            assertEquals(PlayerPosition.Minimized, s.position)
            s.expand()
            assertEquals(PlayerPosition.Expanded, s.position)
        }
    }

    private val window = Size(1_200f, 2_400f)
    private val dock = SheetDock(0f, 1_200f, 2_400f)
    private val miniVideo = Size(336f, 189f)

    private fun geometry(p: Float, full: Boolean = false) = sheetGeometry(p, window, dock, 201f, miniVideo, statusTop = 72f, expandedVideoHeight = 675f, full = full)

    @Test
    fun `a window too short for the video and its details makes the video smaller`() {
        // Half of a split phone, 412 by 380: a vertical video would run off the bottom, a wide one just fits.
        assertEquals(260f, pageVideoHeight(412f, 9f / 16f, available = 356f, detailsMin = 96f), 0.01f)
        assertEquals(412f * 9f / 16f, pageVideoHeight(412f, 16f / 9f, available = 356f, detailsMin = 96f), 0.01f)
        // Too short even for that: half each.
        assertEquals(60f, pageVideoHeight(412f, 16f / 9f, available = 120f, detailsMin = 96f), 0.01f)
        // A whole phone upright changes nothing.
        assertEquals(412f / inlineAspect(9f / 16f), pageVideoHeight(412f, 9f / 16f, available = 880f, detailsMin = 96f), 0.01f)
    }

    @Test
    fun `expanded the sheet is the window and the video is the full width box under the status bar`() {
        val g = geometry(1f)
        assertEquals(Rect(0f, 0f, 1_200f, 2_400f), g.sheet)
        assertEquals(Rect(0f, 0f, 1_200f, 747f), g.black)
        assertEquals(72f, g.videoTop, 0f)
    }

    @Test
    fun `minimised the sheet is the bar on the dock and the video is its thumbnail`() {
        val g = geometry(0f)
        assertEquals(Rect(0f, 2_199f, 1_200f, 2_400f), g.sheet)
        assertEquals(Rect(0f, 2_199f, 336f, 2_388f), g.black)
        assertEquals(2_199f, g.videoTop, 0f)
    }

    @Test
    fun `half way the video is half way in size and position, so it follows the finger`() {
        val g = geometry(0.5f)
        assertEquals(2_199f / 2, g.sheet.top, 0.5f)
        assertEquals((336f + 1_200f) / 2, g.black.width, 0.5f)
        val height = g.black.bottom - g.videoTop
        assertEquals((189f + 675f) / 2, height, 0.5f)
        assertTrue(geometry(0.25f).black.width < geometry(0.75f).black.width)
        assertTrue(geometry(0.25f).sheet.top > geometry(0.75f).sheet.top)
    }

    @Test
    fun `full screen and picture in picture are the video over the whole window`() {
        val g = geometry(0.3f, full = true)
        assertEquals(Rect(0f, 0f, 1_200f, 2_400f), g.black)
        assertEquals(g.sheet, g.black)
    }

    @Test
    fun `the bar docks on a rail's side too, not under it`() {
        val rail = SheetDock(240f, 1_200f, 2_400f)
        val g = sheetGeometry(0f, window, rail, 201f, miniVideo, 72f, 675f, false)
        assertEquals(240f, g.sheet.left, 0f)
        assertEquals(240f, g.black.left, 0f)
    }

    @Test
    fun `on a wide window the bar is a card at the right of the area, not a strip across it`() {
        val g = sheetGeometry(0f, window, SheetDock(240f, 1_200f, 2_400f), 201f, miniVideo, 72f, 675f, false, barMaxWidth = 500f)
        assertEquals(Rect(700f, 2_199f, 1_200f, 2_400f), g.sheet)
        assertEquals(700f, g.black.left, 0f)
        // Expanded it is still the whole window.
        assertEquals(Rect(0f, 0f, 1_200f, 2_400f), sheetGeometry(1f, window, SheetDock(240f, 1_200f, 2_400f), 201f, miniVideo, 72f, 675f, false, barMaxWidth = 500f).sheet)
    }

    @Test
    fun `with the details beside it the video is the left pane only`() {
        val g = sheetGeometry(1f, window, dock, 201f, miniVideo, 72f, 450f, false, videoWidth = 800f)
        assertEquals(Rect(0f, 0f, 1_200f, 2_400f), g.sheet)
        assertEquals(Rect(0f, 0f, 800f, 522f), g.black)
    }
}

class SettleTargetTest {
    private fun target(offset: Float, velocity: Float, from: PlayerPosition) = settleTarget(offset, 1_000f, velocity, from, velocityThreshold = 300f)

    @org.junit.Test fun `the page lets go a third of the way down`() {
        assertEquals(PlayerPosition.Expanded, target(290f, 0f, PlayerPosition.Expanded))
        assertEquals(PlayerPosition.Minimized, target(310f, 0f, PlayerPosition.Expanded))
    }

    @org.junit.Test fun `the bar opens a third of the way up`() {
        assertEquals(PlayerPosition.Minimized, target(720f, 0f, PlayerPosition.Minimized))
        assertEquals(PlayerPosition.Expanded, target(680f, 0f, PlayerPosition.Minimized))
    }

    @org.junit.Test fun `a fling decides whatever the distance`() {
        assertEquals(PlayerPosition.Minimized, target(50f, 400f, PlayerPosition.Expanded))
        assertEquals(PlayerPosition.Expanded, target(950f, -400f, PlayerPosition.Minimized))
        assertEquals(PlayerPosition.Expanded, target(900f, -400f, PlayerPosition.Expanded))
    }
}
