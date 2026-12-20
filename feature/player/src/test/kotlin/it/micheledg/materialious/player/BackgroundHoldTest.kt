package it.micheledg.materialious.player

import org.junit.Assert.assertEquals
import org.junit.Test

class BackgroundHoldTest {
    @Test fun `without a hold a load starts at once`() {
        assertEquals(true, BackgroundHold().requestPlay())
    }

    @Test fun `a load that ends while held waits and starts on return`() {
        val h = BackgroundHold()
        h.hold(loading = true)
        assertEquals(false, h.requestPlay())
        assertEquals(true, h.release())
        assertEquals(false, h.release())
    }

    @Test fun `holding while paused starts nothing on return`() {
        val h = BackgroundHold()
        h.hold(loading = false)
        assertEquals(false, h.release())
    }

    @Test fun `a new video drops what was waiting`() {
        val h = BackgroundHold()
        h.hold(loading = true)
        h.reset()
        assertEquals(false, h.release())
    }
}
