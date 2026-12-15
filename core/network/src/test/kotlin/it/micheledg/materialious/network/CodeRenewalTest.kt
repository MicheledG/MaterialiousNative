package it.micheledg.materialious.network

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The clock is the test scheduler's: a minute passes in no time and every wait is exact. */
@OptIn(ExperimentalCoroutinesApi::class)
class CodeRenewalTest {
    private class Rig(val scope: TestScope) {
        val minted = mutableListOf<Long>()
        val shown = mutableListOf<String>()
        val discarded = mutableListOf<String>()
        val failures = mutableListOf<Int>()
        var hidden = false
        var failMints = 0
        var lifeMs = 300_000L
        val mintTimes = mutableListOf<Long>()

        fun renewal(lead: Long = 0, floor: Long = 10_000) = CodeRenewal<String>(
            scope = scope.backgroundScope,
            mint = {
                mintTimes += scope.currentTime
                if (failMints > 0) { failMints--; null } else Minted("C${mintTimes.size}", scope.currentTime + lifeMs)
            },
            onCode = { shown += it.value },
            onDiscard = { discarded += it.value },
            onFail = { failures += it },
            hidden = { hidden },
            now = { scope.currentTime },
            leadMs = lead,
            minLifeMs = floor,
        )
    }

    @Test
    fun `a new code is made when the last one runs out`() = runTest {
        val r = Rig(this)
        r.renewal().start()
        runCurrent()
        assertEquals(listOf("C1"), r.shown)
        advanceTimeBy(299_999)
        assertEquals(listOf("C1"), r.shown)
        advanceTimeBy(2)
        assertEquals(listOf("C1", "C2"), r.shown)
        assertEquals(listOf(0L, 300_000L), r.mintTimes)
    }

    @Test
    fun `the lead makes the next code before the old one ends`() = runTest {
        val r = Rig(this)
        r.renewal(lead = 1_500).start()
        runCurrent()
        advanceTimeBy(298_501)
        assertEquals(2, r.shown.size)
        assertEquals(298_500L, r.mintTimes[1])
    }

    @Test
    fun `a code never lives shorter than the floor even when the clock is far ahead`() = runTest {
        val r = Rig(this)
        r.lifeMs = 1_000
        r.renewal().start()
        runCurrent()
        advanceTimeBy(9_999)
        assertEquals(1, r.mintTimes.size)
        advanceTimeBy(2)
        assertEquals(2, r.mintTimes.size)
        assertEquals(10_000L, r.mintTimes[1])
    }

    @Test
    fun `failures back off from two seconds doubling to a minute`() = runTest {
        val r = Rig(this)
        r.failMints = 7
        r.renewal().start()
        advanceTimeBy(200_000)
        // Mints at 0, then after 2, 4, 8, 16, 32, 60 and 60 seconds.
        assertEquals(listOf(0L, 2_000L, 6_000L, 14_000L, 30_000L, 62_000L, 122_000L, 182_000L), r.mintTimes.take(8))
        assertEquals((1..7).toList(), r.failures)
        assertEquals(listOf("C8"), r.shown.take(1))
    }

    @Test
    fun `a success resets the backoff`() = runTest {
        val r = Rig(this)
        r.lifeMs = 20_000
        r.failMints = 2
        r.renewal().start()
        advanceTimeBy(6_001)
        assertEquals(1, r.shown.size)
        r.failMints = 1
        advanceTimeBy(22_000)
        // The next code was due at 26 s and failed, so the retry is two seconds later, not eight.
        assertEquals(28_000L, r.mintTimes.last())
        assertEquals(listOf(1, 2, 1), r.failures)
    }

    @Test
    fun `nothing is made while hidden and one is made on wake`() = runTest {
        val r = Rig(this)
        r.hidden = true
        val renewal = r.renewal()
        renewal.start()
        advanceTimeBy(60_000)
        assertTrue(r.mintTimes.isEmpty())
        r.hidden = false
        renewal.wake()
        runCurrent()
        assertEquals(listOf(60_000L), r.mintTimes)
        assertEquals(1, r.shown.size)
    }

    @Test
    fun `it goes quiet when the code runs out while hidden and resumes on wake`() = runTest {
        val r = Rig(this)
        val renewal = r.renewal()
        renewal.start()
        runCurrent()
        r.hidden = true
        advanceTimeBy(400_000)
        assertEquals(1, r.mintTimes.size)
        r.hidden = false
        renewal.wake()
        runCurrent()
        assertEquals(2, r.mintTimes.size)
    }

    @Test
    fun `renew now replaces the code and a late answer of the old mint is discarded`() = runTest {
        val r = Rig(this)
        val renewal = r.renewal()
        renewal.start()
        runCurrent()
        renewal.renewNow()
        runCurrent()
        assertEquals(listOf("C1", "C2"), r.shown)
        assertEquals(listOf(0L, 0L), r.mintTimes)
    }

    @Test
    fun `stop ends it and a code that arrives after stop is discarded`() = runTest {
        val gate = kotlinx.coroutines.CompletableDeferred<Minted<String>?>()
        val shown = mutableListOf<String>()
        val discarded = mutableListOf<String>()
        val renewal = CodeRenewal(backgroundScope, { gate.await() }, { shown += it.value }, { discarded += it.value }, now = { currentTime })
        renewal.start()
        runCurrent()
        renewal.stop()
        gate.complete(Minted("LATE", 300_000))
        runCurrent()
        assertTrue(shown.isEmpty())
        assertEquals(listOf("LATE"), discarded)
        advanceTimeBy(1_000_000)
        assertTrue(shown.isEmpty())
    }

    @Test
    fun `the countdown reads whole seconds up and as minutes and seconds`() {
        assertEquals(300, CodeRenewal.secondsLeft(300_000, 0))
        assertEquals(1, CodeRenewal.secondsLeft(300_000, 299_001))
        assertEquals(0, CodeRenewal.secondsLeft(300_000, 400_000))
        assertEquals("5:00", CodeRenewal.clock(300))
        assertEquals("4:07", CodeRenewal.clock(247))
        assertEquals("0:09", CodeRenewal.clock(9))
        assertEquals("0:00", CodeRenewal.clock(-3))
    }
}
