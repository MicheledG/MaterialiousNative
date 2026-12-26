package it.micheledg.materialious.history

import androidx.paging.testing.asSnapshot
import it.micheledg.materialious.data.DataServices
import it.micheledg.materialious.data.DataSettings
import it.micheledg.materialious.data.FakeAccountApi
import it.micheledg.materialious.data.FakeInvidiousApi
import it.micheledg.materialious.data.HistoryEntry
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class HistoryViewModelTest {
    private val account = FakeAccountApi().apply {
        for (i in 1..3) entries += HistoryEntry("v$i", "Video $i", "Chan", "UC1", "", 600, i * 10, i.toLong())
    }

    private fun vm(settings: DataSettings = DataSettings(), acc: FakeAccountApi? = account) =
        HistoryViewModel(DataServices(FakeInvidiousApi(), acc, settings, "https://yt.example"))

    @Before fun main() = Dispatchers.setMain(UnconfinedTestDispatcher())
    @After fun reset() = Dispatchers.resetMain()

    @Test fun listsNewestFirst() = runTest {
        assertEquals(listOf("v3", "v2", "v1"), vm().entries.asSnapshot().map { it.videoId })
    }

    @Test fun deleteOneRemovesItAndReloads() = runTest {
        val m = vm()
        m.delete("v2")
        assertEquals(listOf("v3", "v1"), m.entries.asSnapshot().map { it.videoId })
    }

    @Test fun clearEmptiesTheList() = runTest {
        val m = vm()
        m.clear()
        assertTrue(m.entries.asSnapshot().isEmpty())
        assertTrue("clearHistory" in account.calls)
    }

    @Test fun noAccountOrHistoryOffMeansUnavailableAndNoRequests() = runTest {
        assertFalse(vm(acc = null).available)
        val off = vm(DataSettings(watchHistoryEnabled = false))
        assertFalse(off.available)
        assertTrue(off.entries.asSnapshot().isEmpty())
        assertTrue(account.calls.none { it.startsWith("history") })
    }

    @Test fun aRefusedDeleteOrClearIsReportedAndTheListStays() = runTest {
        val m = vm()
        account.failWith = java.io.IOException("down")
        m.delete("v2")
        m.failures.first()
        m.clear()
        m.failures.first()
        account.failWith = null
        assertEquals(3, m.entries.asSnapshot().size)
    }
}
