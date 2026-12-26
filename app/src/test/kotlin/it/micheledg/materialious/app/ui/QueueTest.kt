package it.micheledg.materialious.app.ui

import it.micheledg.materialious.data.PlaylistVideo
import it.micheledg.materialious.player.QueueRepeat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class QueueTest {
    private val queue = QueueData("Road trip", listOf("a", "b", "c").map { PlaylistVideo(it, "Video $it", "Chan") })

    @Test fun `the next video is the one after, and none after the last`() {
        assertEquals("b", queue.next("a", null)?.videoId)
        assertEquals("c", queue.next("b", null)?.videoId)
        assertNull(queue.next("c", null))
    }

    @Test fun `a video that is not in the queue has no next`() {
        assertNull(queue.next("zzz", null))
        assertNull(queue.forPlayer("zzz", {}))
    }

    @Test fun `a video the playlist holds twice plays once and does not lead back`() {
        val twice = QueueData("P", listOf("a", "a", "b", "a", "c").map { PlaylistVideo(it) })
        assertEquals("b", twice.next("a", null)?.videoId)
        assertEquals("c", twice.next("b", null)?.videoId)
        assertEquals("b", twice.previous("c", null)?.videoId)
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

    @Test fun aVideoOutsideTheListKeepsThePlaceItWasLeftAt() {
        val play = PlayQueue("pl", at = queue.videos[0].videoId)
        assertEquals(queue.videos[1].videoId, queue.next("zzz", play)?.videoId)
        assertEquals(queue.videos[0].videoId, queue.previous("zzz", play)?.videoId)
        val shown = queue.forPlayer("zzz", {}, play)!!
        assertEquals(0, shown.previousIndex)
        assertEquals(1, shown.nextIndex)
        assertEquals(false, shown.current)
    }

    private val four = QueueData("Mix", listOf("a", "b", "c", "d").map { PlaylistVideo(it, "Video $it", "Chan") })

    @Test fun `a shuffled order has every video once and the one on screen first`() {
        val order = shuffledOrder(listOf("a", "b", "c", "d", "c"), "c", kotlin.random.Random(7))
        assertEquals("c", order.first())
        assertEquals(listOf("a", "b", "c", "d"), order.sorted())
    }

    @Test fun `the order of the playlist is kept when shuffle is off`() {
        assertEquals(listOf("a", "b", "c", "d"), four.sequence(PlayQueue("p")).map { it.videoId })
        assertEquals("b", four.next("a", PlayQueue("p"))?.videoId)
        assertEquals("a", four.previous("b", PlayQueue("p"))?.videoId)
    }

    @Test fun `with shuffle on next and previous follow the shuffled order`() {
        val play = PlayQueue("p", shuffle = true, order = listOf("c", "a", "d", "b"))
        assertEquals("a", four.next("c", play)?.videoId)
        assertEquals("d", four.next("a", play)?.videoId)
        assertEquals("c", four.previous("a", play)?.videoId)
        assertNull(four.previous("c", play))
        assertNull(four.next("b", play))
    }

    @Test fun `a video the shuffled order does not know plays after the rest`() {
        val play = PlayQueue("p", shuffle = true, order = listOf("b", "a"))
        assertEquals(listOf("b", "a", "c", "d"), four.sequence(play).map { it.videoId })
    }

    @Test fun `repeat all wraps at both ends and repeat off or one does not`() {
        val all = PlayQueue("p", repeat = QueueRepeat.All)
        assertEquals("a", four.next("d", all)?.videoId)
        assertEquals("d", four.previous("a", all)?.videoId)
        assertNull(four.next("d", PlayQueue("p")))
        assertNull(four.next("d", PlayQueue("p", repeat = QueueRepeat.One)))
        assertNull(QueueData("Solo", listOf(PlaylistVideo("a"))).next("a", all))
    }

    @Test fun `the repeat button goes off, all, one, off`() {
        var play = PlayQueue("p")
        val seen = (1..4).map { play = play.cycleRepeat(); play.repeat }
        assertEquals(listOf(QueueRepeat.All, QueueRepeat.One, QueueRepeat.Off, QueueRepeat.All), seen)
    }

    @Test fun `shuffle on makes an order from the current video and off drops it`() {
        val on = PlayQueue("p").toggleShuffle(listOf("a", "b", "c", "d"), "b", kotlin.random.Random(1))
        assertEquals(true, on.shuffle)
        assertEquals("b", on.order!!.first())
        val off = on.toggleShuffle(listOf("a", "b", "c", "d"), "b")
        assertEquals(false, off.shuffle)
        assertNull(off.order)
    }

    @Test fun `the player gets the neighbours of the shuffled order as positions in the list`() {
        val play = PlayQueue("p", shuffle = true, order = listOf("c", "a", "d", "b"))
        val q = four.forPlayer("a", {}, play)!!
        assertEquals(2, q.previousIndex)
        assertEquals(3, q.nextIndex)
        assertEquals(true, q.shuffle)
        val end = four.forPlayer("b", {}, play)!!
        assertEquals(false, end.hasNext)
        val wrap = four.forPlayer("b", {}, play.copy(repeat = QueueRepeat.All))!!
        assertEquals(2, wrap.nextIndex)
    }
}

class PlayAllTest {
    @org.junit.Test fun `Play all starts at the first video in the playlist's order`() {
        val start = playAll("PL1", listOf("a", "b", "c"), shuffle = false)!!
        assertEquals("a", start.first)
        assertEquals(PlayQueue("PL1"), start.queue)
    }

    @org.junit.Test fun `Shuffle starts at the first of a random order that holds every video once`() {
        val start = playAll("PL1", listOf("a", "b", "c", "d", "a"), shuffle = true, random = kotlin.random.Random(7))!!
        assertEquals(true, start.queue.shuffle)
        assertEquals(start.first, start.queue.order!!.first())
        assertEquals(listOf("a", "b", "c", "d"), start.queue.order!!.sorted())
    }

    @org.junit.Test fun `an empty playlist starts nothing`() {
        assertNull(playAll("PL1", emptyList(), shuffle = true))
    }

    @Test
    fun `a channel's uploads list is its id with UU for UC`() {
        org.junit.Assert.assertEquals("UUabc123", uploadsPlaylistId("UCabc123"))
        org.junit.Assert.assertNull(uploadsPlaylistId("@handle"))
        org.junit.Assert.assertNull(uploadsPlaylistId("UC"))
    }

    @Test
    fun `the queue of a channel follows the sort chip`() {
        org.junit.Assert.assertEquals("UUabc123", channelQueueId("UCabc123", it.micheledg.materialious.data.ChannelSort.Newest))
        org.junit.Assert.assertEquals("channel:popular:UCabc123", channelQueueId("UCabc123", it.micheledg.materialious.data.ChannelSort.Popular))
        org.junit.Assert.assertEquals("channel:oldest:UCabc123", channelQueueId("UCabc123", it.micheledg.materialious.data.ChannelSort.Oldest))
        org.junit.Assert.assertNull(channelQueueId("@handle", it.micheledg.materialious.data.ChannelSort.Popular))
    }

    @Test
    fun `a sorted channel queue reads the Videos tab in that order`() = kotlinx.coroutines.test.runTest {
        // Plain items and no fixtures: the fixtures start an OkHttp client, which a JVM test of this module cannot (no android.util.Log).
        fun item(id: String) = it.micheledg.materialious.data.VideoItem(videoId = id, title = id, author = "A")
        val asked = mutableListOf<String>()
        val api = object : it.micheledg.materialious.data.InvidiousApi by it.micheledg.materialious.data.FakeInvidiousApi() {
            override suspend fun channelVideos(channelId: String, tab: it.micheledg.materialious.data.ChannelTab, sort: it.micheledg.materialious.data.ChannelSort, continuation: String?): it.micheledg.materialious.data.Paged<it.micheledg.materialious.data.VideoItem> {
                asked += "$channelId $tab $sort $continuation"
                return if (continuation == null) it.micheledg.materialious.data.Paged(listOf(item("a"), item("b")), "t2")
                else it.micheledg.materialious.data.Paged(listOf(item("b"), item("c")), null)
            }
        }
        val services = it.micheledg.materialious.data.DataServices(api, null, it.micheledg.materialious.data.DataSettings(), "https://yt.example")
        val data = loadQueueOf(services, "channel:popular:UC1")!!
        org.junit.Assert.assertEquals(listOf("a", "b", "c"), data.videos.map { it.videoId })
        org.junit.Assert.assertEquals(listOf("UC1 Videos Popular null", "UC1 Videos Popular t2"), asked)
    }
}
