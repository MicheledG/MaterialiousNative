package it.micheledg.materialious.player.chapters

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ChaptersTest {
    private val chapters = Chapters(listOf(Chapter(0, "Intro"), Chapter(60_000, "Neurons"), Chapter(180_000, "Layers"), Chapter(600_000, "Outro")))

    @Test
    fun `the chapter at a position`() {
        assertEquals("Intro", chapters.at(0)?.title)
        assertEquals("Intro", chapters.at(59_999)?.title)
        assertEquals("Neurons", chapters.at(60_000)?.title)
        assertEquals("Outro", chapters.at(9_999_999)?.title)
    }

    @Test
    fun `next goes to the following chapter and stops at the last`() {
        assertEquals(60_000L, chapters.next(10_000))
        assertEquals(180_000L, chapters.next(60_000))
        assertNull(chapters.next(700_000))
    }

    @Test
    fun `previous restarts the chapter after a few seconds, else goes back one`() {
        assertEquals(60_000L, chapters.previous(70_000))
        assertEquals(0L, chapters.previous(61_000))
        assertEquals(0L, chapters.previous(1_000))
        assertEquals(60_000L, chapters.previous(181_000))
    }

    @Test
    fun `chapters are read from a description like YouTube does`() {
        val description = """
            Neural networks, explained.
            Timestamps:
            0:00 - Introduction
            0:35 Series preview
            1:15 - What are neurons?
            1:02:03 Last words
        """.trimIndent()
        val c = Chapters.fromDescription(description)
        assertEquals(listOf("Introduction", "Series preview", "What are neurons?", "Last words"), c.list.map { it.title })
        assertEquals(listOf(0L, 35_000L, 75_000L, 3_723_000L), c.list.map { it.startMs })
    }

    @Test
    fun `a description that breaks YouTube's rules gives no chapters`() {
        assertTrue(Chapters.fromDescription("0:00 a\n0:30 b").isEmpty)
        assertTrue(Chapters.fromDescription("0:10 a\n0:30 b\n1:00 c").isEmpty)
        assertTrue(Chapters.fromDescription("0:00 a\n0:05 b\n1:00 c").isEmpty)
        assertTrue(Chapters.fromDescription(null).isEmpty)
    }

    @Test
    fun `chapters beyond the video's end are dropped`() {
        val c = Chapters.fromDescription("0:00 a\n0:30 b\n1:00 c\n5:00 d", durationMs = 120_000)
        assertEquals(3, c.list.size)
    }
}
