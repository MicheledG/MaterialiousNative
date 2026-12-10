package it.micheledg.materialious.app.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class ResumeTest {
    @Test fun `a video left in the middle resumes there`() = assertEquals(480_000L, resumeMillis(480, 612))
    @Test fun `near either end it starts over`() {
        assertEquals(0L, resumeMillis(3, 612))
        assertEquals(0L, resumeMillis(605, 612))
        assertEquals(0L, resumeMillis(0, 0))
    }
    @Test fun `an unknown length still resumes`() = assertEquals(90_000L, resumeMillis(90, 0))
}
