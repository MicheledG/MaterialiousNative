package it.micheledg.materialious.app.data

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class UserQueueTest {
    private val scope = CoroutineScope(Dispatchers.IO)
    private val prefs = LocalPrefs.temporary(scope)

    @After fun stop() { scope.cancel() }

    private fun v(id: String) = QueuedVideo(id, "title $id", "author", "UC$id")
    private fun ids(q: UserQueue) = q.items.value.map { it.videoId }

    private suspend fun settled(q: UserQueue = UserQueue(scope, prefs)): UserQueue { delay(300); return q }

    @Test fun `play next goes to the front, add to the back, and a repeat does not double`() = runBlocking {
        val q = settled()
        q.add(v("a")); q.add(v("b")); q.playNext(v("c"))
        assertEquals(listOf("c", "a", "b"), ids(q))
        q.playNext(v("b")); q.add(v("c"))
        assertEquals(listOf("b", "c", "a"), ids(q))
    }

    @Test fun `pop hands out the front and the rest wait`() = runBlocking {
        val q = settled()
        q.add(v("a")); q.add(v("b"))
        assertEquals("a", q.pop()?.videoId)
        assertEquals(listOf("b"), ids(q))
        q.pop()
        assertNull(q.pop())
    }

    @Test fun `playing one in the middle drops what is before it`() = runBlocking {
        val q = settled()
        listOf("a", "b", "c", "d").forEach { q.add(v(it)) }
        assertEquals("c", q.takeThrough(2)?.videoId)
        assertEquals(listOf("d"), ids(q))
    }

    @Test fun `move up swaps with the one before, remove and clear drop`() = runBlocking {
        val q = settled()
        listOf("a", "b", "c").forEach { q.add(v(it)) }
        q.moveUp(2); q.moveUp(0)
        assertEquals(listOf("a", "c", "b"), ids(q))
        q.remove(1)
        assertEquals(listOf("a", "b"), ids(q))
        q.clear()
        assertEquals(emptyList<String>(), ids(q))
    }

    @Test fun `the queue survives the process, a new one reads what the last wrote`() = runBlocking {
        val first = settled()
        first.add(v("a")); first.add(v("b")); first.playNext(v("c"))
        delay(500)
        val second = settled(UserQueue(scope, prefs))
        assertEquals(listOf("c", "a", "b"), ids(second))
        assertEquals("title c", second.items.value.first().title)
    }

    @Test fun `opening a queued video on its own takes it out of the queue`() = runBlocking {
        val q = settled()
        listOf("a", "b", "c").forEach { q.add(v(it)) }
        q.drop("b"); q.drop("zzz")
        assertEquals(listOf("a", "c"), ids(q))
    }

    @Test fun `an emptied queue is not kept`() = runBlocking {
        val q = settled()
        q.add(v("a")); q.clear()
        delay(500)
        assertEquals(emptyList<String>(), ids(settled(UserQueue(scope, prefs))))
    }
}
