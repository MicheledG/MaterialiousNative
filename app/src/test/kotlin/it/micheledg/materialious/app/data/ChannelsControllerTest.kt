package it.micheledg.materialious.app.data

import it.micheledg.materialious.data.Subscription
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
        val c = ChannelsController(this, s::list, s::subscribe, s::unsubscribe)
        c.refresh(); advanceUntilIdle()
        s.failNext = true
        c.remove(a); advanceUntilIdle()
        assertEquals(setOf(a, b), c.state.value.channels!!.toSet())
    }

    @Test fun `a refused undo takes the row out again`() = runTest {
        val s = Server(listOf(a, b))
        val c = ChannelsController(this, s::list, s::subscribe, s::unsubscribe)
        c.refresh(); advanceUntilIdle()
        c.remove(a); advanceUntilIdle()
        s.failNext = true
        c.restore(a); advanceUntilIdle()
        assertEquals(listOf(b), c.state.value.channels)
    }
}
