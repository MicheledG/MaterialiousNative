package it.micheledg.materialious.app.data

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test

class HomeHiddenTest {
    private val scope = CoroutineScope(Dispatchers.IO)
    private val prefs = LocalPrefs.temporary(scope)

    @After fun stop() { scope.cancel() }

    private suspend fun hidden() = prefs.homeHidden.first()

    @Test fun `a hidden video and a hidden channel are kept and can be taken back`() = runBlocking {
        assertEquals(HomeHidden(), hidden())
        prefs.hideVideo("v1"); prefs.hideVideo("v2"); prefs.hideChannel("UC1"); prefs.hideChannel("UC2")
        assertEquals(HomeHidden(listOf("v1", "v2"), setOf("UC1", "UC2")), hidden())
        prefs.unhideVideo("v1"); prefs.unhideChannel("UC2")
        assertEquals(HomeHidden(listOf("v2"), setOf("UC1")), hidden())
    }

    @Test fun `hiding the same thing twice keeps one`() = runBlocking {
        prefs.hideVideo("v1"); prefs.hideVideo("v1"); prefs.hideChannel("UC1"); prefs.hideChannel("UC1")
        assertEquals(HomeHidden(listOf("v1"), setOf("UC1")), hidden())
    }

    @Test fun `resetting hidden channels leaves the hidden videos`() = runBlocking {
        prefs.hideVideo("v1"); prefs.hideChannel("UC1")
        prefs.resetHiddenChannels()
        assertEquals(HomeHidden(listOf("v1"), emptySet()), hidden())
    }

    @Test fun `the oldest hidden videos fall away past the limit`() = runBlocking {
        repeat(HomeHidden.MAX_VIDEOS + 3) { prefs.hideVideo("v$it") }
        val v = hidden().videos
        assertEquals(HomeHidden.MAX_VIDEOS, v.size)
        assertEquals("v3", v.first())
    }

    @Test fun `hidden lists are kept apart from the device settings`() = runBlocking {
        prefs.hideChannel("UC1")
        prefs.write(prefs.values.first().copy(backgroundPlay = false))
        assertEquals(setOf("UC1"), hidden().channels)
    }
}
