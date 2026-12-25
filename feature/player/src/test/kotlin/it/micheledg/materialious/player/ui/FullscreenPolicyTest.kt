package it.micheledg.materialious.player.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FullscreenPolicyTest {
    @Test
    fun `a phone held in landscape is full screen with no orientation forced`() {
        val p = FullscreenPolicy()
        assertTrue(p.isFullscreen(configLandscape = true))
        assertFalse(p.isFullscreen(configLandscape = false))
        assertEquals(OrientationRequest.FREE, p.request)
    }

    @Test
    fun `the button in portrait forces landscape and the button again leaves`() {
        val p = FullscreenPolicy()
        p.toggle(configLandscape = false)
        assertEquals(OrientationRequest.LANDSCAPE, p.request)
        assertTrue(p.isFullscreen(configLandscape = false))
        p.toggle(configLandscape = true)
        assertFalse(p.isFullscreen(configLandscape = false))
    }

    @Test
    fun `turning the phone upright after it was on its side leaves full screen`() {
        val p = FullscreenPolicy()
        p.onSensor(0)
        p.toggle(false)
        // Still upright while the screen turns: not a way out.
        p.onSensor(0)
        assertEquals(OrientationRequest.LANDSCAPE, p.request)
        p.onSensor(90)
        p.onSensor(10)
        assertEquals(OrientationRequest.FREE, p.request)
        assertFalse(p.isFullscreen(configLandscape = false))
    }

    @Test
    fun `back leaves full screen and is not consumed outside it`() {
        val p = FullscreenPolicy()
        assertFalse(p.back(configLandscape = false))
        p.toggle(false)
        assertTrue(p.back(configLandscape = true))
        assertFalse(p.isFullscreen(configLandscape = false))
    }

    @Test
    fun `back in landscape forces portrait until the phone is upright`() {
        val p = FullscreenPolicy()
        p.onSensor(270)
        assertTrue(p.back(configLandscape = true))
        assertEquals(OrientationRequest.PORTRAIT, p.request)
        assertFalse(p.isFullscreen(configLandscape = true))
        p.onPortraitConfig()
        assertEquals("sensor says the phone is on its side", OrientationRequest.PORTRAIT, p.request)
        p.onSensor(5)
        assertEquals(OrientationRequest.FREE, p.request)
    }

    @Test
    fun `without a sensor reading a forced portrait is released once the window is portrait`() {
        val p = FullscreenPolicy()
        p.back(configLandscape = true)
        // No reading at all: the phone is not known to be upright, so portrait is forced first.
        assertEquals(OrientationRequest.PORTRAIT, p.request)
        p.onPortraitConfig()
        assertEquals(OrientationRequest.FREE, p.request)
    }

    @Test
    fun `a vertical video goes full screen upright and leaves the same way`() {
        val p = FullscreenPolicy()
        p.toggle(configLandscape = false, verticalVideo = true)
        assertEquals(OrientationRequest.VERTICAL_VIDEO, p.request)
        assertTrue(p.isFullscreen(configLandscape = false))
        p.toggle(configLandscape = false, verticalVideo = true)
        assertEquals(OrientationRequest.FREE, p.request)
        assertFalse(p.isFullscreen(configLandscape = false))
    }

    @Test
    fun `turning the phone hands a vertical video to the landscape view`() {
        val p = FullscreenPolicy()
        p.enterFullscreen(configLandscape = false, verticalVideo = true)
        p.onSensor(90)
        assertEquals(OrientationRequest.FREE, p.request)
        assertTrue(p.isFullscreen(configLandscape = true))
    }

    @Test
    fun `swipe up enters and swipe down leaves, and neither toggles back`() {
        val p = FullscreenPolicy()
        p.exitFullscreen(configLandscape = false)
        assertFalse(p.isFullscreen(configLandscape = false))
        p.enterFullscreen(configLandscape = false)
        p.enterFullscreen(configLandscape = false)
        assertEquals(OrientationRequest.LANDSCAPE, p.request)
        p.exitFullscreen(configLandscape = true)
        assertFalse(p.isFullscreen(configLandscape = false))
    }

    @Test
    fun `a player shrunk from full screen lets the app turn again`() {
        val p = FullscreenPolicy()
        p.enterFullscreen(configLandscape = false)
        p.onMinimised()
        assertEquals(OrientationRequest.FREE, p.request)
        assertFalse(p.isFullscreen(configLandscape = false))
    }

    @Test
    fun `shrinking keeps the portrait asked for on the way out of full screen`() {
        val p = FullscreenPolicy()
        p.onSensor(90)
        p.exitFullscreen(configLandscape = true)
        p.onMinimised()
        assertEquals(OrientationRequest.PORTRAIT, p.request)
    }
}
