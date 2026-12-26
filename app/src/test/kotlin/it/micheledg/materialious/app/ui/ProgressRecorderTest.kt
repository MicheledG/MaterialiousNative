package it.micheledg.materialious.app.ui

import it.micheledg.materialious.data.DataSettings
import it.micheledg.materialious.data.FakeAccountApi
import it.micheledg.materialious.data.HistoryRepository
import it.micheledg.materialious.data.VideoRef
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertEquals
import org.junit.Test

class ProgressRecorderTest {
    private val account = FakeAccountApi()
    private var now = 1_000_000L
    private val history = HistoryRepository(account, DataSettings(), clock = { now })
    private val recorder = ProgressRecorder(CoroutineScope(Dispatchers.Unconfined), history, clock = { now }).apply {
        known(VideoRef("a", "t", "x", "UC1", "", 600))
    }

    private val saved get() = account.entries.single().progress

    @Test fun `a video left paused does not write over what another device watched since`() {
        recorder.onProgress("a", 60_000, 600_000)
        account.entries.replaceAll { it.copy(progress = 300) }
        recorder.onProgress("a", 60_000, 600_000)
        assertEquals(300, saved)
    }

    @Test fun `playing on from there is written`() {
        recorder.onProgress("a", 60_000, 600_000)
        recorder.onProgress("a", 70_000, 600_000)
        assertEquals(70, saved)
    }

    @Test fun `a write that failed is retried without overwriting what another device watched since`() {
        account.failWith = java.io.IOException("offline")
        recorder.onProgress("a", 60_000, 600_000)
        account.failWith = null
        account.entries.replaceAll { it.copy(progress = 1800, watched = now + 60_000) }
        now += 3_600_000
        recorder.onProgress("a", 60_000, 600_000)
        assertEquals(1800, saved)
        assertEquals(1_060_000L, account.entries.single().watched)
    }

    @Test fun `a retry says when the position was reached`() {
        account.failWith = java.io.IOException("offline")
        recorder.onProgress("a", 60_000, 600_000)
        account.failWith = null
        now += 3_600_000
        recorder.onProgress("a", 60_000, 600_000)
        assertEquals(60, saved)
        assertEquals(1_000_000L, account.entries.single().watched)
    }

    @Test fun `a late retry does not bring back a deleted row`() {
        account.failWith = java.io.IOException("offline")
        recorder.onProgress("a", 60_000, 600_000)
        account.failWith = null
        account.entries.clear()
        now += 3_600_000
        recorder.onProgress("a", 60_000, 600_000)
        assertEquals(emptyList<Any>(), account.entries)
    }

    @Test fun `a video that never got its row gets it from a late retry`() {
        account.entries.clear()
        account.failWith = java.io.IOException("offline")
        val never = ProgressRecorder(CoroutineScope(Dispatchers.Unconfined), history, clock = { now })
        never.known(VideoRef("b", "t", "x", "UC1", "", 600))
        never.onProgress("b", 60_000, 600_000)
        account.failWith = null
        now += 3_600_000
        never.onProgress("b", 60_000, 600_000)
        assertEquals(60, saved)
    }

    @Test fun `with the history unread a row another device wrote since is left alone, its own is not`() {
        account.entries.replaceAll { it.copy(progress = 300, watched = 900_000) }
        recorder.onProgress("a", 60_000, 600_000, unlessNewerThan = 800_000)
        assertEquals(300, saved)
        recorder.onProgress("a", 70_000, 600_000, unlessNewerThan = 950_000)
        assertEquals(70, saved)
        now += 10_000
        recorder.onProgress("a", 80_000, 600_000, unlessNewerThan = 950_000)
        assertEquals(80, saved)
    }

    @Test fun `details that come after a pause do not put the row after the position`() {
        account.entries.clear()
        val late = ProgressRecorder(CoroutineScope(Dispatchers.Unconfined), history, clock = { now })
        late.onProgress("b", 60_000, 600_000)
        now += 5_000
        late.known(VideoRef("b", "t", "x", "UC1", "", 600))
        late.onProgress("b", 60_000, 600_000)
        assertEquals(60, saved)
    }
}
