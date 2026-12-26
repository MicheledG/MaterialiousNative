package it.micheledg.materialious.playlists

import androidx.paging.testing.asSnapshot
import it.micheledg.materialious.data.AccountApi
import it.micheledg.materialious.data.PlaylistDetails
import it.micheledg.materialious.data.PlaylistVideo
import it.micheledg.materialious.data.DataServices
import it.micheledg.materialious.data.DataSettings
import it.micheledg.materialious.data.FakeAccountApi
import it.micheledg.materialious.data.FakeInvidiousApi
import it.micheledg.materialious.data.Fixtures
import it.micheledg.materialious.data.PlaylistProvider
import it.micheledg.materialious.data.VideoRef
import it.micheledg.materialious.data.WatchLaterSave
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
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
class PlaylistViewModelsTest {
    private val api = FakeInvidiousApi()
    private val account = FakeAccountApi()
    private val video = VideoRef("v1", "A video", "Chan", "UC1", "https://t/1", 100)

    private fun services(linked: Boolean = false) = DataServices(api, account, DataSettings(invidiousLinked = linked), "https://yt.example")

    /** The save sheet's model as the sheet opens it. */
    private fun sheet(services: DataServices, video: VideoRef = this.video) = AddToPlaylistViewModel(services, video).also { it.load() }

    @Before fun main() = Dispatchers.setMain(UnconfinedTestDispatcher())
    @After fun reset() = Dispatchers.resetMain()

    @Test fun theLibraryListsThePlaylistsOfTheAccount() = runTest {
        account.createPlaylist("Watch later")
        val m = PlaylistsViewModel(services())
        val loaded = m.state.value as Load.Loaded
        assertEquals(listOf("Watch later"), loaded.value.map { it.title })
    }

    @Test fun creatingAPlaylistShowsItAtOnce() = runTest {
        val m = PlaylistsViewModel(services())
        m.create("  Trips ", PlaylistProvider.Materialious)
        assertEquals(listOf("Trips"), (m.state.value as Load.Loaded).value.map { it.title })
        m.create("   ", PlaylistProvider.Materialious)
        assertEquals(1, (m.state.value as Load.Loaded).value.size)
    }

    @Test fun deletingAPlaylistTakesItOut() = runTest {
        val id = account.createPlaylist("Old")
        val m = PlaylistsViewModel(services())
        m.delete(id)
        assertTrue((m.state.value as Load.Loaded).value.isEmpty())
    }

    @Test fun theLibraryReadsAgainWhenAPlaylistPageChangesIt() = runTest {
        val id = account.createPlaylist("Mine")
        val services = services()
        val library = PlaylistsViewModel(services)
        assertEquals(listOf("Mine"), (library.state.value as Load.Loaded).value.map { it.title })
        // The playlist page deletes it, through the same services the library holds.
        PlaylistViewModel(services, id).delete {}
        assertTrue((library.state.value as Load.Loaded).value.isEmpty())
    }

    @Test fun aFailureIsAStateAndRetryRecovers() = runTest {
        account.failWith = java.io.IOException("down")
        val m = PlaylistsViewModel(services())
        assertTrue(m.state.value is Load.Failed)
        account.failWith = null
        m.load(force = true)
        assertTrue(m.state.value is Load.Loaded)
    }

    @Test fun savingToAPlaylistAddsAndUntickingRemoves() = runTest {
        val id = account.createPlaylist("Mix")
        val m = sheet(services(), video)
        fun mix() = (m.state.value as Load.Loaded).value.single { it.playlist.title == "Mix" }
        assertFalse(mix().contains)
        m.toggle(mix())
        assertTrue(mix().contains)
        assertEquals(1, account.lists.single { it.playlistId == id }.videos.size)
        m.toggle(mix())
        assertFalse(mix().contains)
        assertTrue(account.lists.single { it.playlistId == id }.videos.isEmpty())
    }

    @Test fun createAndAddPutsTheVideoInANewPlaylist() = runTest {
        val m = sheet(services(), video)
        m.createAndAdd("Fresh", PlaylistProvider.Materialious)
        val row = (m.state.value as Load.Loaded).value.single { it.playlist.title == "Fresh" }
        assertEquals("Fresh", row.playlist.title)
        assertTrue(row.contains)
    }

    @Test fun anInvidiousPlaylistCanBeRenamedButABackendOneCannot() = runTest {
        api.personal = listOf(Fixtures.playlist)
        val own = PlaylistViewModel(services(linked = true), Fixtures.playlist.playlistId)
        own.videos.asSnapshot()
        val head = (own.head.value as Load.Loaded).value
        assertTrue(head.owned && head.renamable)
        own.rename(" New name ", " About it ")
        assertEquals("New name", (own.head.value as Load.Loaded).value.details.title)
        assertEquals("About it", (own.head.value as Load.Loaded).value.details.description)
        assertTrue(api.calls.any { it.startsWith("renamePlaylist") })

        val id = account.createPlaylist("Private")
        val mine = PlaylistViewModel(services(linked = true), id)
        mine.videos.asSnapshot()
        assertFalse((mine.head.value as Load.Loaded).value.renamable)
        mine.rename("x")
        assertEquals("Private", (mine.head.value as Load.Loaded).value.details.title)
    }

    @Test fun removingAnEntryReloadsThePlaylist() = runTest {
        val id = account.createPlaylist("Mix")
        account.addToPlaylist(id, video)
        val m = PlaylistViewModel(services(), id)
        assertEquals(1, m.videos.asSnapshot().size)
        m.remove(account.lists.single().videos.single().indexId)
        assertTrue(m.videos.asSnapshot().isEmpty())
    }

    @Test fun deletingFromThePageReportsBack() = runTest {
        val id = account.createPlaylist("Gone")
        val m = PlaylistViewModel(services(), id)
        var deleted = false
        m.delete { deleted = true }
        assertTrue(deleted)
        assertTrue(account.lists.isEmpty())
    }

    @Test fun theSaveSheetLeadsWithWatchLaterEvenBeforeItExists() = runTest {
        account.createPlaylist("Mix")
        val rows = (sheet(services(), video).state.value as Load.Loaded).value
        assertEquals(listOf("Watch later", "Mix"), rows.map { it.playlist.title })
        assertEquals(AddToPlaylistViewModel.PENDING_WATCH_LATER, rows.first().playlist.playlistId)
    }

    @Test fun tickingTheStandInMakesWatchLaterAndSavesIntoIt() = runTest {
        val m = sheet(services(), video)
        m.toggle((m.state.value as Load.Loaded).value.first())
        val rows = (m.state.value as Load.Loaded).value
        assertEquals("Watch later", rows.first().playlist.title)
        assertTrue(rows.first().contains)
        assertEquals(1, account.lists.count { it.title == "Watch later" })
        // A second video goes into the same list, not a new one.
        val other = sheet(services(), video.copy(videoId = "v2"))
        other.toggle((other.state.value as Load.Loaded).value.first())
        assertEquals(1, account.lists.count { it.title == "Watch later" })
        assertEquals(2, account.lists.single { it.title == "Watch later" }.videos.size)
    }

    @Test fun watchLaterLeadsTheLibraryAndKeepsItsPlaceWhenItIsNotTheOldest() = runTest {
        account.createPlaylist("Alpha")
        account.createPlaylist("Watch later")
        val m = PlaylistsViewModel(services())
        assertEquals(listOf("Watch later", "Alpha"), (m.state.value as Load.Loaded).value.map { it.title })
    }

    @Test fun watchLaterIdMakesItOnceAndNothingWithoutAPlaceForPlaylists() = runTest {
        val repo = services().playlists
        val first = repo.watchLaterId()
        assertEquals(first, repo.watchLaterId())
        assertEquals(1, account.lists.count { it.title == "Watch later" })
        val none = DataServices(api, null, DataSettings(invidiousLinked = false), "https://yt.example")
        assertEquals(null, none.playlists.watchLaterId())
    }

    @Test fun withoutAPlaceForPlaylistsThereIsNoStandInRow() = runTest {
        val none = DataServices(api, null, DataSettings(invidiousLinked = false), "https://yt.example")
        val rows = (sheet(none, video).state.value as Load.Loaded).value
        assertTrue(rows.isEmpty())
    }

    @Test fun savingToWatchLaterMakesTheListAddsOnceAndSaysSoTheSecondTime() = runTest {
        val repo = services().playlists
        assertEquals(WatchLaterSave.Added, repo.saveToWatchLater(video))
        assertEquals(WatchLaterSave.AlreadyThere, repo.saveToWatchLater(video))
        assertEquals(WatchLaterSave.Added, repo.saveToWatchLater(video.copy(videoId = "v2")))
        assertEquals(listOf("v1", "v2"), account.lists.single { it.title == "Watch later" }.videos.map { it.videoId })
    }

    @Test fun savingToWatchLaterWithoutAPlaceForPlaylistsDoesNothing() = runTest {
        val none = DataServices(api, null, DataSettings(invidiousLinked = false), "https://yt.example")
        assertEquals(null, none.playlists.saveToWatchLater(video))
    }

    @Test fun aLikedListLongerThanOnePageIsReadToTheEnd() = runTest {
        fun v(i: Int) = PlaylistVideo(videoId = "v$i", indexId = "i$i")
        api.personal = listOf(PlaylistDetails("PL1", "Liked videos", videoCount = 230, videos = (1..100).map(::v)))
        api.playlistPages["PL1"] = listOf((1..100).map(::v), (101..200).map(::v), (201..230).map(::v))
        val repo = services(linked = true).playlists
        assertEquals(230, repo.likedIds().size)
        assertTrue("v230" in repo.likedIds())
    }

    @Test fun likingMakesTheListOnceAndTakingItBackRemovesTheVideo() = runTest {
        val repo = services().playlists
        assertEquals(emptySet<String>(), repo.likedIds())
        assertTrue(repo.setLiked(video, true))
        assertTrue(repo.setLiked(video, true))
        assertTrue(repo.setLiked(video.copy(videoId = "v2"), true))
        assertEquals(listOf("v1", "v2"), account.lists.single { it.title == "Liked videos" }.videos.map { it.videoId })
        assertEquals(setOf("v1", "v2"), repo.likedIds())
        assertTrue(repo.setLiked(video, false))
        assertEquals(setOf("v2"), repo.likedIds())
    }

    @Test fun retryReadsAPlaylistThatFailedToLoadAgain() = runTest {
        val id = account.createPlaylist("Mix")
        account.addToPlaylist(id, video)
        val m = PlaylistViewModel(services(), id)
        account.failWith = java.io.IOException("down")
        val presenter = object : androidx.paging.PagingDataPresenter<PlaylistVideo>(Dispatchers.Main) {
            override suspend fun presentPagingDataEvent(event: androidx.paging.PagingDataEvent<PlaylistVideo>) = Unit
        }
        val job = backgroundScope.launch(Dispatchers.Main) { m.videos.collectLatest { presenter.collectFrom(it) } }
        presenter.loadStateFlow.first { it?.refresh is androidx.paging.LoadState.Error }
        assertTrue(m.head.value is Load.Failed)
        account.failWith = null
        presenter.retry()
        presenter.loadStateFlow.first { it?.refresh is androidx.paging.LoadState.NotLoading && presenter.size == 1 }
        assertTrue(m.head.value is Load.Loaded)
        job.cancel()
    }

    @Test fun aChangeTheServerRefusesIsReported() = runTest {
        val id = account.createPlaylist("Mix")
        val library = PlaylistsViewModel(services())
        val sheet = sheet(services(), video)
        val row = (sheet.state.value as Load.Loaded).value.single { it.playlist.title == "Mix" }
        account.failWith = java.io.IOException("down")
        library.delete(id)
        library.failures.first()
        sheet.toggle(row)
        assertTrue(sheet.failed.value)
        assertFalse((sheet.state.value as Load.Loaded).value.single { it.playlist.title == "Mix" }.busy)
    }

    /** The account takes every change, but its playlists cannot be read while [down]. */
    private class Unreadable(private val real: FakeAccountApi) : AccountApi by real {
        var down = false
        override suspend fun playlists() = if (down) throw java.io.IOException("down") else real.playlists()
    }

    private fun unreadable(flaky: Unreadable) = DataServices(api, flaky, DataSettings(invidiousLinked = false), "https://yt.example")

    @Test fun aSavedTickStaysWhenOnlyTheReadAfterItFails() = runTest {
        account.createPlaylist("Mix")
        val flaky = Unreadable(account)
        val sheet = sheet(unreadable(flaky), video)
        fun row(title: String) = (sheet.state.value as Load.Loaded).value.single { it.playlist.title == title }
        flaky.down = true
        sheet.toggle(row("Mix"))
        assertFalse(sheet.failed.value)
        assertTrue(row("Mix").contains)
        assertFalse(row("Mix").busy)
        sheet.createAndAdd("Fresh", PlaylistProvider.Materialious)
        assertFalse(sheet.failed.value)
        assertTrue(row("Fresh").contains)
        assertEquals(listOf(1, 1), account.lists.map { it.videos.size })
        // The entry id was never read: unticking looks it up.
        flaky.down = false
        sheet.toggle(row("Mix"))
        assertFalse(sheet.failed.value)
        assertTrue(account.lists.single { it.title == "Mix" }.videos.isEmpty())
    }

    @Test fun aSavedChangeInTheLibraryIsNotReportedWhenOnlyTheReadAfterItFails() = runTest {
        val id = account.createPlaylist("Old")
        account.createPlaylist("Kept")
        val flaky = Unreadable(account)
        val library = PlaylistsViewModel(unreadable(flaky))
        var reported = false
        val job = backgroundScope.launch(Dispatchers.Main) { library.failures.collect { reported = true } }
        flaky.down = true
        library.delete(id)
        var created: String? = null
        library.create("New", PlaylistProvider.Materialious) { created = it }
        assertTrue(created != null)
        assertFalse(reported)
        // The old list would invite the viewer to create "New" again: the page offers to read it once more.
        assertTrue(library.state.value is Load.Failed)
        flaky.down = false
        library.load()
        assertEquals(listOf("Kept", "New"), (library.state.value as Load.Loaded).value.map { it.title }.sorted())
        job.cancel()
    }

    @Test fun comingBackWithoutAnAnswerKeepsTheListOnScreen() = runTest {
        account.createPlaylist("Mix")
        val flaky = Unreadable(account)
        val services = unreadable(flaky)
        val library = PlaylistsViewModel(services)
        fun titles() = (library.state.value as Load.Loaded).value.map { it.title }.sorted()
        flaky.down = true
        assertTrue(runCatching { services.playlists.refresh() }.isFailure)
        assertEquals(listOf("Mix"), titles())
        assertEquals(listOf("Mix"), services.playlists.all().map { it.title })
        // Another device made one: the next return that is answered shows it.
        flaky.down = false
        account.createPlaylist("Trips")
        services.playlists.refresh()
        assertEquals(listOf("Mix", "Trips"), titles())
    }

    @Test fun likedSitsAfterWatchLaterInTheLibraryOrder() = runTest {
        val repo = services().playlists
        repo.setLiked(video, true)
        repo.saveToWatchLater(video)
        assertEquals(listOf("Watch later", "Liked videos"), repo.summaries(force = true).map { it.title })
    }

    @Test fun theSaveSheetOpenedAgainShowsWhatChangedMeanwhile() = runTest {
        val id = account.createPlaylist("Mix")
        val services = services()
        val m = sheet(services)
        fun mix() = (m.state.value as Load.Loaded).value.single { it.playlist.title == "Mix" }
        assertFalse(mix().contains)
        services.playlists.add(id, video)
        m.load()
        assertTrue(mix().contains)
    }

    @Test fun theSaveSheetOpenedAgainWhileATickIsSavedKeepsItsRowBusy() = runTest {
        account.createPlaylist("Mix")
        val gate = kotlinx.coroutines.CompletableDeferred<Unit>()
        val slow = object : AccountApi by account {
            override suspend fun addToPlaylist(playlistId: String, video: VideoRef) { gate.await(); account.addToPlaylist(playlistId, video) }
        }
        val m = sheet(DataServices(api, slow, DataSettings(), "https://yt.example"))
        fun mix() = (m.state.value as Load.Loaded).value.single { it.playlist.title == "Mix" }
        m.toggle(mix())
        m.load()
        assertTrue(mix().busy)
        gate.complete(Unit)
        assertTrue(mix().contains)
        assertFalse(mix().busy)
    }
}
