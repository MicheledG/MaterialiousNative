package it.micheledg.materialious.player.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SeekAccumulatorTest {
    @Test
    fun `taps on the same side within a second add up`() {
        val a = SeekAccumulator()
        assertFalse(a.isActive(0))
        assertEquals(10, a.add(Side.FORWARD, 0))
        assertTrue(a.isActive(500))
        assertEquals(20, a.add(Side.FORWARD, 500))
        assertEquals(30, a.add(Side.FORWARD, 1_400))
    }

    @Test
    fun `the other side or a pause starts again`() {
        val a = SeekAccumulator()
        a.add(Side.FORWARD, 0)
        a.add(Side.FORWARD, 300)
        assertEquals(10, a.add(Side.BACK, 600))
        assertEquals(10, a.add(Side.BACK, 5_000))
        assertFalse(a.isActive(7_000))
    }

    @Test
    fun `a step is ten seconds either way`() {
        val a = SeekAccumulator()
        assertEquals(-10_000L, a.stepMs(Side.BACK))
        assertEquals(10_000L, a.stepMs(Side.FORWARD))
    }
}
