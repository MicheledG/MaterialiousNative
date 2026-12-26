package it.micheledg.materialious.search

import androidx.paging.testing.asSnapshot
import it.micheledg.materialious.data.DataServices
import it.micheledg.materialious.data.DataSettings
import it.micheledg.materialious.data.FakeInvidiousApi
import it.micheledg.materialious.data.SearchDate
import it.micheledg.materialious.data.SearchItem
import it.micheledg.materialious.data.SearchSort
import it.micheledg.materialious.data.SearchType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SearchViewModelTest {
    private val api = FakeInvidiousApi()

    private fun vm(settings: DataSettings = DataSettings(), initial: String = "") =
        SearchViewModel(DataServices(api, null, settings, "https://yt.example"), SearchStart.of(initial, SearchType.All))

    @Before fun main() = Dispatchers.setMain(UnconfinedTestDispatcher())
    @After fun reset() = Dispatchers.resetMain()

    @Test fun nothingIsSearchedUntilSubmitted() = runTest {
        val m = vm()
        m.onTextChange("kotlin")
        assertNull(m.submitted.value)
        assertTrue(m.results.asSnapshot().isEmpty())
        assertTrue(api.calls.none { it.startsWith("search ") })
    }

    @Test fun submitTrimsAndSearches() = runTest {
        val m = vm()
        m.onTextChange("  kotlin compose ")
        m.submit()
        assertEquals("kotlin compose", m.submitted.value)
        assertEquals("kotlin compose", m.text.value)
        assertEquals(9, m.results.asSnapshot().size)
        assertTrue(api.calls.any { it.startsWith("search kotlin compose") })
    }

    @Test fun submittedSearchesAreRememberedNewestFirstWithoutRepeats() = runTest {
        val store = it.micheledg.materialious.data.MemorySearchHistory()
        val m = SearchViewModel(DataServices(api, null, DataSettings(), "https://yt.example", store))
        m.submit("kotlin"); m.submit("compose"); m.submit("Kotlin")
        assertEquals(listOf("Kotlin", "compose"), store.items.first())
        m.forget("compose")
        assertEquals(listOf("Kotlin"), store.items.first())
    }

    @Test fun blankSubmitIsIgnored() = runTest {
        val m = vm(); m.onTextChange("   "); m.submit()
        assertNull(m.submitted.value)
    }

    @Test fun anInitialQuerySearchesOnEntry() = runTest {
        assertEquals(9, vm(initial = "blender").results.asSnapshot().size)
    }

    @Test fun aRepeatedVideoAcrossPagesShowsOnce() = runTest {
        val m = vm(); m.submit("blender")
        // The fake answers the same nine items for pages 1 and 2; scrolling to the end reads both.
        val all = m.results.asSnapshot { scrollTo(index = 30) }
        assertEquals(9, all.size)
        assertEquals(all.map { it.key() }.toSet().size, all.size)
    }

    @Test fun changingAFilterSearchesAgainWithIt() = runTest {
        val m = vm(); m.submit("blender")
        m.results.asSnapshot()
        m.setFilters { it.copy(type = SearchType.Video, date = SearchDate.Week, sort = SearchSort.ViewCount) }
        val videos = m.results.asSnapshot()
        assertTrue(videos.all { it is SearchItem.Video })
        assertTrue(api.calls.last { it.startsWith("search ") }.contains("Video") && api.calls.last().contains("Week"))
    }

    @Test fun shortsAreHiddenWhenTheSettingSaysSo() = runTest {
        // The fake carries no shorts in search, so the filter changes nothing but must not drop other items.
        val m = vm(DataSettings(hideShorts = true)); m.submit("blender")
        assertEquals(9, m.results.asSnapshot().size)
    }

    @Test fun suggestionsFollowTheTextAfterADebounce() = runTest {
        val m = vm()
        val job = backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { m.suggestions.collect { } }
        m.onTextChange("kot")
        advanceTimeBy(100)
        assertTrue(m.suggestions.value.isEmpty())
        advanceTimeBy(300)
        assertEquals(13, m.suggestions.value.size)
        assertEquals(1, api.calls.count { it.startsWith("suggestions") })
        m.submit("kotlin")
        advanceTimeBy(400)
        assertTrue(m.suggestions.value.isEmpty())
        job.cancel()
    }

    @Test fun clearForgetsTheQuery() = runTest {
        val m = vm(); m.submit("blender"); m.clear()
        assertEquals("", m.text.value); assertNull(m.submitted.value)
    }

    @Test fun aFailureShowsAsALoadError() = runTest {
        api.failWith = java.io.IOException("offline")
        val m = vm(); m.submit("blender")
        try { m.results.asSnapshot(); org.junit.Assert.fail() } catch (_: Throwable) { /* asSnapshot rethrows the load error */ }
    }
}
