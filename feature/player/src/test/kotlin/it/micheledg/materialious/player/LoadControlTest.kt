package it.micheledg.materialious.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LoadControlTest {
    @Test
    fun `the buffer is capped in bytes, lower on a small heap`() {
        assertEquals(128 shl 20, targetBufferBytes(512L shl 20))
        assertEquals((256 shl 20) / 3, targetBufferBytes(256L shl 20))
    }

    @Test
    fun `the back buffer leaves most of the cap for what is ahead, even at 1440p60`() {
        val bytesPerSecond = 16_000_000 / 8
        assertTrue(LOAD_BACK_BUFFER_MS / 1000 * bytesPerSecond < targetBufferBytes(512L shl 20) / 2)
    }
}
