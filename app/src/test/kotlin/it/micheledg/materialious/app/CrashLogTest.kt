package it.micheledg.materialious.app

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CrashLogTest {
    @Test
    fun `the trace has class names and frames but not the exception messages`() {
        val error = IllegalStateException("token=SECRET at https://yt.example.org", UnsatisfiedLinkError("user alice"))
        val text = CrashLog.render("main", error, 0L)
        assertTrue(text.contains("java.lang.IllegalStateException"))
        assertTrue(text.contains("Caused by java.lang.UnsatisfiedLinkError"))
        assertTrue(text.contains("CrashLogTest"))
        assertFalse(text.contains("SECRET"))
        assertFalse(text.contains("alice"))
    }

    @Test
    fun `the trace is capped`() {
        assertTrue(CrashLog.render("main", RuntimeException(), 0L).length <= 6_000)
    }
}
