package it.micheledg.materialious.app.data

import it.micheledg.materialious.data.Subscription
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.advanceUntilIdle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ChannelsControllerTest {
    private val a = Subscription("Alpha", "A")
    private val b = Subscription("Beta", "B")

    private class Server(var channels: List<Subscription>) {
        var failNext = false
        val log = mutableListOf<String>()
        suspend fun list(): List<Subscription> { if (failNext) throw java.io.IOException(); return channels }
        suspend fun subscribe(id: String, name: String) { log += "subscribe $id"; if (failNext) throw java.io.IOException() }
        suspend fun unsubscribe(id: String) { log += "unsubscribe $id"; if (failNext) throw java.io.IOException() }
    }

    @Test fun `refresh loads the channels`() = runTest {
        val s = Server(listOf(a, b))
        val c = ChannelsController(this, s::list, s::subscribe, s::unsubscribe)
        assertNull(c.state.value.channels)
        c.refresh(); advanceUntilIdle()
        assertEquals(listOf(a, b), c.state.value.channels)
        assertFalse(c.state.value.refreshing)
    }

    @Test fun `a failed refresh ends as an empty list that says it failed, and keeps what was there`() = runTest {
        val s = Server(listOf(a))
        val c = ChannelsController(this, s::list, s::subscribe, s::unsubscribe)
        s.failNext = true
        c.refresh(); advanceUntilIdle()
        assertTrue(c.state.value.failed)
        assertEquals(emptyList<Subscription>(), c.state.value.channels)
        s.failNext = false
        c.refresh(); advanceUntilIdle()
        assertEquals(listOf(a), c.state.value.channels)
        s.failNext = true
        c.refresh(); advanceUntilIdle()
        assertEquals(listOf(a), c.state.value.channels)
    }

    @Test fun `the last list shows at once and stays when the server does not answer`() = runTest {
        val s = Server(listOf(a, b)).apply { failNext = true }
        val c = ChannelsController(this, s::list, s::subscribe, s::unsubscribe, known = listOf(a))
        assertEquals(listOf(a), c.state.value.channels)
        c.refresh(quiet = true); advanceUntilIdle()
        assertEquals(ChannelsState(channels = listOf(a)), c.state.value)
        s.failNext = false
        c.refresh(quiet = true); advanceUntilIdle()
        assertEquals(listOf(a, b), c.state.value.channels)
    }

    @Test fun `unsubscribing removes the row at once and tells the server`() = runTest {
        val s = Server(listOf(a, b))
        val c = ChannelsController(this, s::list, s::subscribe, s::unsubscribe)
        c.refresh(); advanceUntilIdle()
        c.remove(a)
        assertEquals(listOf(b), c.state.value.channels)
        advanceUntilIdle()
        assertEquals(listOf("unsubscribe A"), s.log)
    }

    @Test fun `undo subscribes again and the channel is back`() = runTest {
        val s = Server(listOf(a, b))
        val c = ChannelsController(this, s::list, s::subscribe, s::unsubscribe)
        c.refresh(); advanceUntilIdle()
        c.remove(a); advanceUntilIdle()
        c.restore(a); advanceUntilIdle()
        assertEquals(setOf(a, b), c.state.value.channels!!.toSet())
        assertEquals(listOf("unsubscribe A", "subscribe A"), s.log)
    }

    @Test fun `a refused unsubscribe puts the row back`() = runTest {
        val s = Server(listOf(a, b))
        var said = 0
        val c = ChannelsController(this, s::list, s::subscribe, s::unsubscribe, onFailed = { said++ })
        c.refresh(); advanceUntilIdle()
        s.failNext = true
        c.remove(a); advanceUntilIdle()
        assertEquals(setOf(a, b), c.state.value.channels!!.toSet())
        assertEquals(1, said)
    }

    @Test fun `a refused undo takes the row out again`() = runTest {
        val s = Server(listOf(a, b))
        var said = 0
        val c = ChannelsController(this, s::list, s::subscribe, s::unsubscribe, onFailed = { said++ })
        c.refresh(); advanceUntilIdle()
        c.remove(a); advanceUntilIdle()
        s.failNext = true
        c.restore(a); advanceUntilIdle()
        assertEquals(listOf(b), c.state.value.channels)
        assertEquals(1, said)
    }

    @Test fun `a change goes on when the screen that asked for it is left`() = runTest {
        val s = Server(listOf(a, b))
        val screen = kotlinx.coroutines.CoroutineScope(coroutineContext + kotlinx.coroutines.Job())
        val c = ChannelsController(screen, s::list, s::subscribe, s::unsubscribe, writes = this)
        c.refresh(); advanceUntilIdle()
        c.remove(a)
        screen.cancel()
        advanceUntilIdle()
        c.restore(a); advanceUntilIdle()
        assertEquals(listOf("unsubscribe A", "subscribe A"), s.log)
    }

    @Test fun `a list read across a change is read again, not shown`() = runTest {
        var held = listOf(a, b)
        val gate = kotlinx.coroutines.CompletableDeferred<Unit>()
        var reads = 0
        val c = ChannelsController(this, { held.also { if (++reads == 1) gate.await() } }, { _, _ -> }, { id -> held = held.filterNot { it.authorId == id } })
        c.refresh(); testScheduler.runCurrent()
        c.remove(a)
        gate.complete(Unit); advanceUntilIdle()
        assertEquals(listOf(b), c.state.value.channels)
        assertEquals(2, reads)
    }

    @Test fun `a quiet read that fails keeps the list and says nothing`() = runTest {
        val s = Server(listOf(a, b))
        val c = ChannelsController(this, s::list, s::subscribe, s::unsubscribe)
        c.refresh(); advanceUntilIdle()
        s.failNext = true
        c.refresh(quiet = true); advanceUntilIdle()
        assertEquals(listOf(a, b), c.state.value.channels)
        assertEquals(false, c.state.value.failed)
    }
}
