package it.micheledg.materialious.app.data

import it.micheledg.materialious.data.Subscription
import it.micheledg.materialious.data.VideoItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException
import java.util.concurrent.ConcurrentLinkedQueue

class AccountFeedTest {
    @get:Rule val folder = TemporaryFolder()

    private var now = 1_800_000_000_000L
    private var followed = listOf("UC1", "UC2")
    private val asked = ConcurrentLinkedQueue<String>()
    private val broken = HashSet<String>()

    private fun entry(id: String, at: String, short: Boolean = false, title: String = "RSS $id") =
        """<entry><id>yt:video:$id</id><yt:videoId>$id</yt:videoId><title>$title</title>
           <link rel="alternate" href="https://www.youtube.com/${if (short) "shorts/$id" else "watch?v=$id"}"/><published>$at</published>
           <media:group><media:community><media:statistics views="42"/></media:community></media:group></entry>"""

    private fun feed(rss: (String) -> String = { "" }, file: File? = null) = AccountFeed(
        subscriptions = { followed.map { Subscription(it, it) } },
        videos = { id ->
            asked += id
            if (id in broken) throw IOException("down")
            listOf(VideoItem(videoId = "$id-new", title = "New", author = "Name $id", lengthSeconds = 60, publishedText = if (id == "UC1") "2 days ago" else "1 day ago"))
        },
        rss = rss, file = file, now = { now },
    )

    @Test fun `the RSS gives exact times, view counts and the Shorts`() {
        val entries = ChannelRss.parse("<feed><title>Canale</title>" + entry("a", "2026-12-24T10:00:00+00:00", title = "Uno &amp; due &#39;tre&#39;") + entry("b", "2026-12-23T10:00:00+00:00", short = true) + "<entry></entry></feed>")
        assertEquals(listOf("a", "b"), entries.map { it.videoId })
        assertEquals("Uno & due 'tre'", entries[0].title)
        assertEquals(java.time.Instant.parse("2026-12-24T10:00:00Z").epochSecond, entries[0].published)
        assertEquals(42L, entries[0].views)
        assertEquals(listOf(false, true), entries.map { it.short })
    }

    @Test fun `the channels are one list, newest first, by the words when there is no exact time`() {
        val page = feed().page(1)
        assertEquals(listOf("UC2-new", "UC1-new"), page.map { it.videoId })
        assertEquals(now / 1000 - 2 * 86_400, page[1].published)
        assertEquals("UC1", page[1].authorId)
        assertTrue(feed().page(2).isEmpty())
    }

    @Test fun `an exact time wins and Shorts come from the RSS`() {
        val page = feed(rss = { if (it == "UC1") entry("UC1-new", "2027-01-15T07:00:00+00:00") + entry("s1", "2027-01-14T00:00:00+00:00", short = true) else throw IOException("no rss") }).page(1)
        assertEquals(java.time.Instant.parse("2027-01-15T07:00:00Z").epochSecond, page.first { it.videoId == "UC1-new" }.published)
        val short = page.first { it.videoId == "s1" }
        assertTrue(short.isShort)
        assertEquals("Name UC1", short.author)
        assertFalse(page.first { it.videoId == "UC2-new" }.isShort)
    }

    @Test fun `a channel is read again only after a while, also by the next process`() {
        val file = File(folder.root, "feed.json")
        feed(file = file).page(1)
        assertEquals(2, asked.size)
        assertEquals(2, feed(file = file).page(1).size)
        assertEquals(2, asked.size)
        now += AccountFeed.FRESH_MS + 1
        feed(file = file).page(1)
        assertEquals(4, asked.size)
    }

    @Test fun `a channel that fails keeps what it had, one not followed any more leaves`() {
        val feed = feed()
        feed.page(1)
        now += AccountFeed.FRESH_MS + 1
        broken += "UC1"
        assertEquals(2, feed.page(1).size)
        followed = listOf("UC1")
        assertEquals(listOf("UC1-new"), feed.page(1).map { it.videoId })
    }

    @Test fun `nothing followed is an empty feed, nothing answered is a failure`() {
        broken += listOf("UC1", "UC2")
        assertThrows(IOException::class.java) { feed().page(1) }
        followed = emptyList()
        assertTrue(feed().page(1).isEmpty())
    }
}
