package it.micheledg.materialious.player.playback

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SleepTimerTest {
    @Test
    fun `a timed choice pauses once, at its time, and goes back to off`() = runTest {
        var fired = 0
        val timer = SleepTimer(TestScope(StandardTestDispatcher(testScheduler))) { fired++ }
        timer.set(Sleep.After(15))
        assertEquals(Sleep.After(15), timer.state.value)
        advanceTimeBy(15 * 60_000L - 1)
        assertEquals(0, fired)
        advanceTimeBy(2)
        assertEquals(1, fired)
        assertEquals(Sleep.Off, timer.state.value)
    }

    @Test
    fun `a new choice replaces the old one and off cancels it`() = runTest {
        var fired = 0
        val timer = SleepTimer(TestScope(StandardTestDispatcher(testScheduler))) { fired++ }
        timer.set(Sleep.After(5))
        timer.set(Sleep.After(30))
        advanceTimeBy(6 * 60_000L)
        assertEquals(0, fired)
        timer.set(Sleep.Off)
        advanceTimeBy(60 * 60_000L)
        assertEquals(0, fired)
        assertEquals(Sleep.Off, timer.state.value)
    }

    @Test
    fun `end of video fires when the video ends, and only then`() = runTest {
        var fired = 0
        val timer = SleepTimer(TestScope(StandardTestDispatcher(testScheduler))) { fired++ }
        assertFalse(timer.videoEnded())
        timer.set(Sleep.EndOfVideo)
        advanceTimeBy(3 * 60 * 60_000L)
        assertEquals(0, fired)
        assertTrue(timer.videoEnded())
        assertEquals(1, fired)
        assertEquals(Sleep.Off, timer.state.value)
        assertFalse(timer.videoEnded())
    }

    @Test
    fun `the list offers off, six times and the end of the video`() {
        assertEquals(listOf(Sleep.Off, Sleep.After(5), Sleep.After(10), Sleep.After(15), Sleep.After(30), Sleep.After(45), Sleep.After(60), Sleep.EndOfVideo), Sleep.choices)
    }
}
