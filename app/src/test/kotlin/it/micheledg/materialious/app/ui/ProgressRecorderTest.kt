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
    private val recorder = ProgressRecorder(CoroutineScope(Dispatchers.Unconfined), HistoryRepository(account, DataSettings())).apply {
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
}
