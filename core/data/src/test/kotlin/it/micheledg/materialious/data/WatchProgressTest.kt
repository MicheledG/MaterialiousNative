package it.micheledg.materialious.data

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WatchProgressTest {
    private fun entry(id: String, progress: Int, length: Int) = HistoryEntry(id, "T", "A", "UC", "", length, progress, 1)

    private fun progress(acc: FakeAccountApi, now: () -> Long = { 0L }, scope: kotlinx.coroutines.CoroutineScope) =
        WatchProgress(HistoryRepository(acc, DataSettings()), scope, ttlMillis = 100, clock = now, batchSize = 2)

    @Test fun lookupFillsFractionsAndSkipsUnknownVideos() = runTest {
        val acc = FakeAccountApi().apply { entries += entry("a", 30, 120); entries += entry("b", 0, 60) }
        val w = progress(acc, scope = this)
        w.load(listOf("a", "b", "c"))
        assertEquals(mapOf("a" to 0.25f), w.fractions.value)
    }

    @Test fun drainAsksInBatches() = runTest {
        val acc = FakeAccountApi().apply { entries += entry("a", 60, 120) }
        val w = progress(acc, scope = this)
        listOf("a", "b", "c").forEach(w::want)
        w.drain()
        assertEquals(2, acc.calls.count { it.startsWith("historyOf") })
        assertEquals(0.5f, w.fractions.value["a"])
    }

    @Test fun anAnswerIsKeptUntilItsTimeRunsOut() = runTest {
        var now = 0L
        val acc = FakeAccountApi()
        val w = progress(acc, { now }, this)
        w.load(listOf("a"))
        w.want("a")
        w.drain()
        assertEquals(1, acc.calls.count { it.startsWith("historyOf") })
        now = 500
        w.want("a")
        w.drain()
        assertEquals(2, acc.calls.count { it.startsWith("historyOf") })
    }

    @Test fun aFailedLookupIsAskedAgainAtOnce() = runTest {
        val acc = FakeAccountApi().apply { entries += entry("a", 30, 60); failWith = java.io.IOException("down") }
        val w = progress(acc, scope = this)
        w.load(listOf("a"))
        assertTrue(w.fractions.value.isEmpty())
        acc.failWith = null
        w.want("a")
        w.drain()
        assertEquals(0.5f, w.fractions.value["a"])
    }

    @Test fun playingUpdatesTheBarAndClearingForgets() = runTest {
        val acc = FakeAccountApi()
        val repo = HistoryRepository(acc, DataSettings())
        val w = WatchProgress(repo, this)
        repo.onProgress = w::record; repo.onCleared = w::reset
        repo.record(VideoRef("v", "T", "A", "UC", "", 200), 50)
        assertEquals(0.25f, w.fractions.value["v"])
        repo.clear()
        assertNull(w.fractions.value["v"])
    }
}
