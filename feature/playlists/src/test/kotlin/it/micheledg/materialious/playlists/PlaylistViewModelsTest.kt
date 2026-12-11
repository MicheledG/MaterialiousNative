package it.micheledg.materialious.playlists

import androidx.paging.testing.asSnapshot
import it.micheledg.materialious.data.DataServices
import it.micheledg.materialious.data.DataSettings
import it.micheledg.materialious.data.FakeAccountApi
import it.micheledg.materialious.data.FakeInvidiousApi
import it.micheledg.materialious.data.Fixtures
import it.micheledg.materialious.data.PlaylistProvider
import it.micheledg.materialious.data.VideoRef
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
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
        val m = AddToPlaylistViewModel(services(), video)
        val row = (m.state.value as Load.Loaded).value.single()
        assertFalse(row.contains)
        m.toggle(row)
        val added = (m.state.value as Load.Loaded).value.single()
        assertTrue(added.contains)
        assertEquals(1, account.lists.single { it.playlistId == id }.videos.size)
        m.toggle(added)
        assertFalse((m.state.value as Load.Loaded).value.single().contains)
        assertTrue(account.lists.single().videos.isEmpty())
    }

    @Test fun createAndAddPutsTheVideoInANewPlaylist() = runTest {
        val m = AddToPlaylistViewModel(services(), video)
        m.createAndAdd("Fresh", PlaylistProvider.Materialious)
        val row = (m.state.value as Load.Loaded).value.single()
        assertEquals("Fresh", row.playlist.title)
        assertTrue(row.contains)
    }

    @Test fun anInvidiousPlaylistCanBeRenamedButABackendOneCannot() = runTest {
        api.personal = listOf(Fixtures.playlist)
        val own = PlaylistViewModel(services(linked = true), Fixtures.playlist.playlistId)
        own.videos.asSnapshot()
        val head = (own.head.value as Load.Loaded).value
        assertTrue(head.owned && head.renamable)
        own.rename(" New name ")
        assertEquals("New name", (own.head.value as Load.Loaded).value.details.title)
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
}
