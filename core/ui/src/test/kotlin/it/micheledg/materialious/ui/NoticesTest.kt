package it.micheledg.materialious.ui

import androidx.compose.material3.SnackbarHostState
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class NoticesTest {
    @Test fun `a notice goes away on its own after four seconds`() = runTest {
        val host = SnackbarHostState()
        val shown = async { host.notice("Skipped sponsor", "Undo") }
        runCurrent()
        assertEquals("Skipped sponsor", host.currentSnackbarData?.visuals?.message)
        advanceTimeBy(3_900)
        assertEquals("Skipped sponsor", host.currentSnackbarData?.visuals?.message)
        advanceTimeBy(200)
        assertFalse(shown.await())
        assertNull(host.currentSnackbarData)
    }

    @Test fun `the action reports back and a new notice replaces the one showing`() = runTest {
        val host = SnackbarHostState()
        val first = async { host.notice("one", "Undo") }
        runCurrent()
        val second = async { host.notice("two", "Undo") }
        runCurrent()
        assertFalse(first.await())
        assertEquals("two", host.currentSnackbarData?.visuals?.message)
        host.currentSnackbarData?.performAction()
        assertTrue(second.await())
    }
}
