package it.micheledg.materialious.data

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException

@OptIn(ExperimentalCoroutinesApi::class)
class ChannelAvatarsTest {
    @get:Rule val folder = TemporaryFolder()

    private var now = 1_000 * ChannelAvatars.DAY_MS
    private val file by lazy { File(folder.root, "avatars.json") }

    private fun TestScope.store(file: File? = this@ChannelAvatarsTest.file) = ChannelAvatars(file, backgroundScope, { now }).also { runCurrent() }

    private fun picture(url: String) = listOf(Thumbnail(url = url, width = 88))

    @Test
    fun `what is learned is written once after a while and read back`() = runTest {
        val store = store()
        store.learn(listOf("a" to listOf(Thumbnail(url = "/big", width = 512), Thumbnail(url = "/small", width = 76))))
        store.learn(listOf("b" to picture("https://img/b")))
        assertFalse(file.exists())
        advanceTimeBy(ChannelAvatars.WRITE_AFTER_MS + 1)
        assertTrue(file.exists())
        assertEquals(mapOf("a" to "/small", "b" to "https://img/b"), store().urls.value)
    }

    @Test
    fun `an empty address never replaces a known one`() = runTest {
        val store = store()
        store.learn(listOf("a" to picture("/a")))
        store.learn(listOf("a" to picture(""), "a" to emptyList()))
        assertEquals("/a", store.urls.value["a"])
    }

    @Test
    fun `the oldest is dropped past the cap`() = runTest {
        val store = store()
        store.learn(listOf("first" to picture("/1"), "second" to picture("/2")))
        store.learn(listOf("first" to picture("/1")))
        store.learn((1 until ChannelAvatars.KEEP).map { "c$it" to picture("/c") })
        assertEquals(ChannelAvatars.KEEP, store.urls.value.size)
        assertTrue("first" in store.urls.value)
        assertFalse("second" in store.urls.value)
    }

    @Test
    fun `an old picture is still shown but asked for again`() = runTest {
        val store = store()
        store.learn(listOf("a" to picture("/a")))
        assertFalse(store.wants("a"))
        now += ChannelAvatars.STALE_MS + 1
        assertTrue(store.wants("a"))
        assertEquals("/a", store.urls.value["a"])
    }

    @Test
    fun `an unreadable file is an empty one`() = runTest {
        file.writeText("not json")
        val store = store()
        assertTrue(store.urls.value.isEmpty())
        store.learn(listOf("a" to picture("/a")))
        store.flush()
        assertEquals(mapOf("a" to "/a"), store().urls.value)
    }

    @Test
    fun `the decorator learns from the answers`() = runTest {
        val store = store()
        val api = AvatarLearningApi(FakeInvidiousApi(), store)
        api.channel("x")
        assertTrue("x" in store.urls.value)
    }

    private class Channels(private val store: ChannelAvatars, private val failAt: String? = null, private val time: () -> Long) {
        val asked = mutableListOf<Pair<String, Long>>()
        private val api = AvatarLearningApi(object : FakeInvidiousApi() {
            override suspend fun channel(channelId: String): ChannelDetails {
                asked += channelId to time()
                if (channelId == failAt) throw IOException("no")
                return ChannelDetails(authorId = channelId, authorThumbnails = listOf(Thumbnail(url = "/$channelId", width = 88)))
            }
        }, store)
        suspend fun fill(fill: ChannelAvatarFill, ids: List<String>) = fill.run(store, { ids }) { api.channel(it) }
        val ids get() = asked.map { it.first }
    }

    private val many = (1..60).map { "c$it" }

    @Test
    fun `the fill goes in order, three seconds apart, twelve a process, skipping the known`() = runTest {
        val store = store()
        store.learn(listOf("c2" to picture("/c2")))
        val channels = Channels(store) { currentTime }
        val fill = ChannelAvatarFill()
        channels.fill(fill, many)
        channels.fill(fill, many)
        assertEquals((listOf("c1") + (3..13).map { "c$it" }), channels.ids)
        assertEquals((1..12).map { it * ChannelAvatarFill.APART_MS }, channels.asked.map { it.second })
    }

    @Test
    fun `the fill stops for good at the first failure`() = runTest {
        val channels = Channels(store(), failAt = "c2") { currentTime }
        val fill = ChannelAvatarFill()
        channels.fill(fill, many)
        channels.fill(fill, many.drop(5))
        assertEquals(listOf("c1", "c2"), channels.ids)
    }

    @Test
    fun `the day's allowance is kept in the file`() = runTest {
        var asked = 0
        repeat(5) {
            val channels = Channels(store()) { currentTime }
            val job = launch { channels.fill(ChannelAvatarFill(), many.drop(it * 12)) }
            job.join()
            advanceTimeBy(ChannelAvatars.WRITE_AFTER_MS + 1)
            asked += channels.ids.size
        }
        assertEquals(ChannelAvatars.PER_DAY, asked)
        now += ChannelAvatars.DAY_MS
        val next = Channels(store()) { currentTime }
        next.fill(ChannelAvatarFill(), listOf("fresh"))
        assertEquals(listOf("fresh"), next.ids)
        advanceUntilIdle()
    }
}
