package it.micheledg.materialious.app.ui

import it.micheledg.materialious.data.PlaylistVideo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class QueueTest {
    private val queue = QueueData("Road trip", listOf("a", "b", "c").map { PlaylistVideo(it, "Video $it", "Chan") })

    @Test fun `the next video is the one after, and none after the last`() {
        assertEquals("b", queue.after("a")?.videoId)
        assertEquals("c", queue.after("b")?.videoId)
        assertNull(queue.after("c"))
    }

    @Test fun `a video that is not in the queue has no next`() {
        assertNull(queue.after("zzz"))
        assertNull(queue.forPlayer("zzz", {}))
    }

    @Test fun `the player gets the position, and choosing an entry opens that video`() {
        val opened = mutableListOf<String>()
        val q = queue.forPlayer("b", { opened += it })!!
        assertEquals(1, q.index)
        assertEquals(listOf("a", "b", "c"), q.entries.map { it.videoId })
        assertEquals(true, q.hasPrevious)
        assertEquals(true, q.hasNext)
        q.onSelect(2)
        q.onSelect(9)
        assertEquals(listOf("c"), opened)
    }

    @Test fun `a playlist of one video has nothing to walk`() {
        assertNull(QueueData("Solo", listOf(PlaylistVideo("a"))).forPlayer("a", {}))
    }

    @Test fun `the title can be translated for the player`() {
        assertEquals("Più tardi", QueueData("Watch later", queue.videos).forPlayer("a", {}) { if (it == "Watch later") "Più tardi" else it }!!.title)
    }
}
