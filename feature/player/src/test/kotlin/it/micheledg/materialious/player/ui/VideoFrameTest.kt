package it.micheledg.materialious.player.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VideoFrameTest {
    private val phone = 2400 to 1080 // fullscreen landscape, about 20:9

    @Test
    fun `fit keeps the shape of 16 by 9, 4 by 3, 21 by 9 and 9 by 16`() {
        assertEquals(1920 to 1080, frameSize(2400, 1080, 16f / 9, FrameMode.FIT))
        assertEquals(1440 to 1080, frameSize(2400, 1080, 4f / 3, FrameMode.FIT))
        assertEquals(2400 to 1029, frameSize(2400, 1080, 21f / 9, FrameMode.FIT))
        assertEquals(608 to 1080, frameSize(2400, 1080, 9f / 16, FrameMode.FIT))
    }

    @Test
    fun `fill covers the container whatever the shape`() {
        assertEquals(2400 to 1350, frameSize(2400, 1080, 16f / 9, FrameMode.FILL))
        assertEquals(2400 to 1800, frameSize(2400, 1080, 4f / 3, FrameMode.FILL))
        assertEquals(2520 to 1080, frameSize(2400, 1080, 21f / 9, FrameMode.FILL))
        assertEquals(2400 to 4267, frameSize(2400, 1080, 9f / 16, FrameMode.FILL))
    }

    @Test
    fun `an unknown shape is the container`() {
        assertEquals(phone, frameSize(2400, 1080, null, FrameMode.FIT))
    }

    @Test
    fun `a pinch out snaps to fill and a pinch in snaps back`() {
        assertEquals(Zoom.FILL, ZoomPolicy.target(1.3f, filled = false, canFill = true))
        assertNull(ZoomPolicy.target(1.05f, filled = false, canFill = true))
        assertEquals(Zoom.ORIGINAL, ZoomPolicy.target(0.7f, filled = true, canFill = true))
        assertNull(ZoomPolicy.target(0.95f, filled = true, canFill = true))
        assertNull(ZoomPolicy.target(0.7f, filled = false, canFill = true))
        assertNull(ZoomPolicy.target(1.3f, filled = true, canFill = true))
    }

    @Test
    fun `filling a picture that already covers the screen is not offered`() {
        assertFalse(ZoomPolicy.canFill(2400f / 1080, 2400f / 1080))
        assertTrue(ZoomPolicy.canFill(16f / 9, 2400f / 1080))
        assertFalse(ZoomPolicy.canFill(null, 2f))
        assertNull(ZoomPolicy.target(1.5f, filled = false, canFill = false))
    }

    @Test
    fun `the inline box is 16 by 9 except for vertical video`() {
        assertEquals(16f / 9, inlineAspect(16f / 9), 0.001f)
        assertEquals(16f / 9, inlineAspect(4f / 3), 0.001f)
        assertEquals(16f / 9, inlineAspect(21f / 9), 0.001f)
        assertEquals(16f / 9, inlineAspect(null), 0.001f)
        assertEquals(0.8f, inlineAspect(9f / 16), 0.001f)
        assertEquals(0.9f, inlineAspect(0.9f), 0.001f)
        assertTrue(isVertical(9f / 16))
        assertFalse(isVertical(1f))
    }

    @Test fun aShortIsNeverStretched() {
        assertEquals(FrameMode.FILL, shortFrame(9f / 16f))
        assertEquals(FrameMode.FIT, shortFrame(1f))
        assertEquals(FrameMode.FIT, shortFrame(16f / 9f))
        assertEquals(FrameMode.FIT, shortFrame(null))
    }
}
