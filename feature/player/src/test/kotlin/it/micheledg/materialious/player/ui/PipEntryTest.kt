package it.micheledg.materialious.player.ui

import android.os.Build
import org.junit.Assert.assertEquals
import org.junit.Test

/** Which signal asks for the picture-in-picture window, and when the answer is to do nothing. */
class PipEntryTest {
    @Test
    fun `android 12 and later ask when the activity stops being on top`() {
        assertEquals(PipSignal.TopResumedLost, pipSignal(Build.VERSION_CODES.S, notifier = true))
        assertEquals(PipSignal.TopResumedLost, pipSignal(Build.VERSION_CODES.BAKLAVA, notifier = true))
    }

    @Test
    fun `android 11 and earlier ask on the leave hint`() {
        assertEquals(PipSignal.UserLeaveHint, pipSignal(Build.VERSION_CODES.R, notifier = true))
        assertEquals(PipSignal.UserLeaveHint, pipSignal(Build.VERSION_CODES.O, notifier = false))
    }

    @Test
    fun `an activity that cannot report the loss falls back to the leave hint`() {
        assertEquals(PipSignal.UserLeaveHint, pipSignal(Build.VERSION_CODES.BAKLAVA, notifier = false))
    }

    @Test
    fun `the window is entered only for a wanted, interactive, not yet pinned screen`() {
        assertEquals(true, shouldEnterPip(wanted = true, inPip = false, interactive = true))
        assertEquals(false, shouldEnterPip(wanted = false, inPip = false, interactive = true))
        assertEquals(false, shouldEnterPip(wanted = true, inPip = true, interactive = true))
        assertEquals(false, shouldEnterPip(wanted = true, inPip = false, interactive = false))
    }

    @Test
    fun `an own launch just before the loss is not the viewer leaving`() {
        assertEquals(false, shouldEnterPip(true, false, true, sinceOwnLaunchMs = 200))
        assertEquals(false, shouldEnterPip(true, false, true, sinceOwnLaunchMs = OWN_LAUNCH_WINDOW_MS))
        assertEquals(true, shouldEnterPip(true, false, true, sinceOwnLaunchMs = OWN_LAUNCH_WINDOW_MS + 1))
        assertEquals(true, shouldEnterPip(true, false, true, sinceOwnLaunchMs = null))
    }

    @Test
    fun `split screen focus changes never enter the window`() {
        assertEquals(false, shouldEnterPip(true, false, true, multiWindow = true))
    }
}
