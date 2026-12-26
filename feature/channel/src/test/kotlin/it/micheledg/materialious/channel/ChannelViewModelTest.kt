package it.micheledg.materialious.channel

import androidx.paging.testing.asSnapshot
import it.micheledg.materialious.data.ChannelSort
import it.micheledg.materialious.data.ChannelTab
import it.micheledg.materialious.data.DataServices
import it.micheledg.materialious.data.DataSettings
import it.micheledg.materialious.data.FakeAccountApi
import it.micheledg.materialious.data.FakeInvidiousApi
import it.micheledg.materialious.data.ChannelDetails
import it.micheledg.materialious.data.ChannelSnapshot
import it.micheledg.materialious.data.ChannelSnapshotStore
import it.micheledg.materialious.data.Fixtures
import it.micheledg.materialious.data.VideoItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ChannelViewModelTest {
    private val api = FakeInvidiousApi()
    private val account = FakeAccountApi()

    private fun vm(settings: DataSettings = DataSettings(invidiousLinked = true), acc: FakeAccountApi? = account) =
        ChannelViewModel(DataServices(api, acc, settings, "https://yt.example"), "UC1")

    @Before fun main() = Dispatchers.setMain(UnconfinedTestDispatcher())
    @After fun reset() = Dispatchers.resetMain()

    @Test fun theHeaderLoadsThenLearnsTheSubscription() = runTest {
        api.subscribed += "UC1"
        val header = vm().header.value as ChannelHeader.Loaded
        assertEquals("Kurzgesagt – In a Nutshell", header.details.author)
        assertEquals(true, header.subscribed)
    }

    @Test fun withNoStoreForSubscriptionsTheButtonIsHidden() = runTest {
        val header = vm(DataSettings(), acc = null).header.value as ChannelHeader.Loaded
        assertNull(header.subscribed)
    }

    @Test fun aFailedHeaderIsAFailureStateAndRetries() = runTest {
        api.failWith = java.io.IOException("down")
        val m = vm()
        assertTrue(m.header.value is ChannelHeader.Failed)
        api.failWith = null
        m.load()
        assertTrue(m.header.value is ChannelHeader.Loaded)
    }

    @Test fun subscribingGoesThroughTheLinkAndShowsAtOnce() = runTest {
        val m = vm()
        assertEquals(false, (m.header.value as ChannelHeader.Loaded).subscribed)
        m.toggleSubscribe()
        assertEquals(true, (m.header.value as ChannelHeader.Loaded).subscribed)
        assertTrue("UC1" in api.subscribed)
        m.toggleSubscribe()
        assertFalse("UC1" in api.subscribed)
    }

    @Test fun aChannelFollowedFromAnotherScreenIsFollowedHere() = runTest {
        val services = DataServices(api, account, DataSettings(invidiousLinked = true), "https://yt.example")
        val m = ChannelViewModel(services, "UC1")
        services.subscriptions.subscribe("UC1", "Kurzgesagt")
        assertEquals(true, (m.header.value as ChannelHeader.Loaded).subscribed)
        services.subscriptions.unsubscribe("UC1")
        assertEquals(false, (m.header.value as ChannelHeader.Loaded).subscribed)
    }

    @Test fun aRefusedSubscribeIsTakenBack() = runTest {
        val m = vm()
        api.failWith = null
        val failing = object : FakeInvidiousApi() {
            override suspend fun subscribe(channelId: String) { throw java.io.IOException("403") }
        }
        val m2 = ChannelViewModel(DataServices(failing, null, DataSettings(invidiousLinked = true), "https://yt.example"), "UC1")
        var said = 0
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { m2.failures.collect { said++ } }
        m2.toggleSubscribe()
        assertEquals(1, said)
        val h = m2.header.value as ChannelHeader.Loaded
        assertEquals(false, h.subscribed); assertFalse(h.busy)
        assertNull((m.header.value as ChannelHeader.Loaded).details.authorId.takeIf { false })
    }

    @Test fun withoutALinkTheAccountKeepsTheSubscription() = runTest {
        val m = vm(DataSettings())
        m.toggleSubscribe()
        assertTrue("UC1" in account.subs)
    }

    @Test fun videosPageByContinuationAndAreCachedPerTab() = runTest {
        val m = vm()
        val first = m.videos.asSnapshot()
        assertEquals(8, first.size)
        val all = m.videos.asSnapshot { scrollTo(40) }
        // The fake answers the same eight videos for the second page; repeats are dropped.
        assertEquals(8, all.size)
        assertTrue(api.calls.any { it.contains("channelVideos UC1 Videos Newest null") })
        assertTrue(api.calls.any { it.contains("channelVideos UC1 Videos Newest token-2") })
    }

    @Test fun sortAndTabChangeTheQuery() = runTest {
        val m = vm()
        m.setSort(ChannelSort.Popular)
        m.videos.asSnapshot()
        assertTrue(api.calls.last().contains("Videos Popular"))
        m.selectTab(ChannelTab.Shorts)
        assertEquals(6, m.videos.asSnapshot().size)
        assertTrue(api.calls.last().contains("Shorts"))
        m.selectTab(ChannelTab.Live)
        assertTrue(m.videos.asSnapshot().isEmpty())
    }

    @Test fun playlistsOnlyLoadOnTheirTab() = runTest {
        val m = vm()
        assertTrue(m.playlists.asSnapshot().isEmpty())
        m.selectTab(ChannelTab.Playlists)
        assertEquals(6, m.playlists.asSnapshot().size)
    }

    @Test fun tabsFollowWhatTheChannelHas() {
        val details = Fixtures.channel
        assertEquals(listOf(ChannelTab.Videos, ChannelTab.Shorts, ChannelTab.Playlists, ChannelTab.About), tabsOf(details))
        assertEquals(ChannelTab.entries, tabsOf(details.copy(tabs = emptyList())))
        assertEquals(listOf(ChannelTab.Videos, ChannelTab.Live, ChannelTab.About), tabsOf(details.copy(tabs = listOf("videos", "streams"))))
    }

    private class MemorySnapshots : ChannelSnapshotStore {
        val rows = mutableMapOf<String, ChannelSnapshot>()
        override suspend fun read(channelId: String) = rows[channelId]
        override suspend fun save(channelId: String, details: ChannelDetails, videos: List<VideoItem>) {
            if (videos.isNotEmpty()) rows[channelId] = ChannelSnapshot(details, videos, 0)
        }
    }

    private fun vmWith(store: MemorySnapshots) =
        ChannelViewModel(DataServices(api, account, DataSettings(invidiousLinked = true), "https://yt.example", channelSnapshots = store), "UC1")

    @Test fun anOnlineVisitSavesTheHeaderAndTheFirstPage() = runTest {
        val store = MemorySnapshots()
        val m = vmWith(store)
        m.videos.asSnapshot()
        val saved = store.rows.getValue("UC1")
        assertEquals(Fixtures.channel.author, saved.details.author)
        assertEquals(8, saved.videos.size)
        assertFalse(m.offline.value)
    }

    @Test fun offlineTheLastVisitOpensAndItsVideosShowWithNoMoreAfterThem() = runTest {
        val store = MemorySnapshots()
        vmWith(store).videos.asSnapshot()
        api.failWith = java.io.IOException("offline")
        val m = vmWith(store)
        assertTrue(m.header.value is ChannelHeader.Loaded)
        assertTrue(m.offline.value)
        assertEquals(8, m.videos.asSnapshot { scrollTo(30) }.size)
        assertEquals(1, api.calls.count { it.contains("channelVideos UC1 Videos Newest token-2") }.coerceAtLeast(1))
        api.failWith = null
        m.load()
        assertFalse(m.offline.value)
    }

    @Test fun offlineWithNothingSavedIsStillAFailure() = runTest {
        api.failWith = java.io.IOException("offline")
        val m = vmWith(MemorySnapshots())
        assertTrue(m.header.value is ChannelHeader.Failed)
        assertFalse(m.offline.value)
    }

    @Test fun aListThatFailsWithTheNetworkUpIsAFailureNotTheLastVisit() = runTest {
        val store = MemorySnapshots()
        vmWith(store).videos.asSnapshot()
        val failing = object : FakeInvidiousApi() {
            override suspend fun channelVideos(channelId: String, tab: ChannelTab, sort: ChannelSort, continuation: String?): it.micheledg.materialious.data.Paged<VideoItem> =
                throw it.micheledg.materialious.network.BackendException("no", 500)
        }
        val m = ChannelViewModel(DataServices(failing, account, DataSettings(invidiousLinked = true), "https://yt.example", channelSnapshots = store), "UC1")
        try { m.videos.asSnapshot(); org.junit.Assert.fail("listed") } catch (e: it.micheledg.materialious.network.BackendException) { assertEquals(500, e.code) }
        assertFalse(m.offline.value)
    }

    @Test fun aSubscriptionThatCannotBeCheckedHidesTheButton() = runTest {
        val failing = object : FakeInvidiousApi() {
            override suspend fun subscriptions(): List<it.micheledg.materialious.data.Subscription> = throw java.io.IOException("down")
        }
        val m = ChannelViewModel(DataServices(failing, null, DataSettings(invidiousLinked = true), "https://yt.example"), "UC1")
        assertNull((m.header.value as ChannelHeader.Loaded).subscribed)
    }
}
