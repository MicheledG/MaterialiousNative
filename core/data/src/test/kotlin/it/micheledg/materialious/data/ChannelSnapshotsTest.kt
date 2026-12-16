package it.micheledg.materialious.data

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class ChannelSnapshotsTest {
    @get:Rule val tmp = TemporaryFolder()

    private fun store(name: String = "channels.json") = FileChannelSnapshots(File(tmp.root, name))
    private fun details(id: String) = ChannelDetails(author = "Author $id", authorId = id)
    private fun videos(n: Int) = List(n) { VideoItem(videoId = "v$it", title = "t$it") }

    @Test fun `a saved channel reads back after a new store opens the same file`() = runTest {
        store().save("UC1", details("UC1"), videos(3))
        val back = store().read("UC1")
        assertNotNull(back)
        assertEquals("Author UC1", back!!.details.author)
        assertEquals(listOf("v0", "v1", "v2"), back.videos.map { it.videoId })
    }

    @Test fun `an empty list never replaces a saved one`() = runTest {
        val s = store()
        s.save("UC1", details("UC1"), videos(2))
        s.save("UC1", details("UC1"), emptyList())
        assertEquals(2, s.read("UC1")!!.videos.size)
    }

    @Test fun `at most sixty videos and twenty channels, the oldest visit goes first`() = runTest {
        val s = store()
        s.save("UC0", details("UC0"), videos(100))
        assertEquals(60, s.read("UC0")!!.videos.size)
        for (i in 1..20) s.save("UC$i", details("UC$i"), videos(1))
        assertNull(s.read("UC0"))
        assertNotNull(s.read("UC1"))
        assertNotNull(s.read("UC20"))
    }

    @Test fun `a damaged file is no snapshot and the next save repairs it`() = runTest {
        val file = File(tmp.root, "bad.json").apply { writeText("{not json") }
        val s = FileChannelSnapshots(file)
        assertNull(s.read("UC1"))
        s.save("UC1", details("UC1"), videos(1))
        assertNotNull(s.read("UC1"))
    }
}
