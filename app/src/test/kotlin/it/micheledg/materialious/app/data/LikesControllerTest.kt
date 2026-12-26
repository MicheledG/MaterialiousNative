package it.micheledg.materialious.app.data

import it.micheledg.materialious.data.DataSettings
import it.micheledg.materialious.data.FakeAccountApi
import it.micheledg.materialious.data.FakeInvidiousApi
import it.micheledg.materialious.data.PlaylistRepository
import it.micheledg.materialious.data.VideoRef
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class LikesControllerTest {
    private val video = VideoRef("v1", "Title", "Author", "UC1", "https://t", 60)
    private var gate: CompletableDeferred<Unit>? = null
    private val account = object : FakeAccountApi() {
        override suspend fun addToPlaylist(playlistId: String, video: VideoRef) { gate?.await(); super.addToPlaylist(playlistId, video) }
    }
    private val repo = PlaylistRepository(FakeInvidiousApi(), account, DataSettings(), "https://yt.example")

    @Test fun `a video taken out of the list elsewhere is no longer liked`() = runTest {
        repo.setLiked(video, true)
        val likes = LikesController(this, repo)
        backgroundScope.launch { likes.follow() }
        runCurrent()
        assertEquals(setOf("v1"), likes.ids.value)
        val list = account.lists.single()
        repo.remove(list.playlistId, list.videos.single().indexId)
        runCurrent()
        assertEquals(emptySet<String>(), likes.ids.value)
    }

    @Test fun `a first read that fails is tried again`() = runTest {
        repo.setLiked(video, true)
        repo.invalidate()
        account.failWith = java.io.IOException("down")
        val likes = LikesController(this, repo)
        backgroundScope.launch { likes.follow() }
        runCurrent()
        assertEquals(emptySet<String>(), likes.ids.value)
        account.failWith = null
        testScheduler.advanceTimeBy(5_001)
        assertEquals(setOf("v1"), likes.ids.value)
    }

    @Test fun `with a linked account a read missing the place of the likes does not empty them`() = runTest {
        val linked = PlaylistRepository(FakeInvidiousApi(), account, DataSettings(invidiousLinked = true), "https://yt.example")
        linked.setLiked(video, true)
        val likes = LikesController(this, linked)
        backgroundScope.launch { likes.follow() }
        runCurrent()
        assertEquals(setOf("v1"), likes.ids.value)
        account.failWith = java.io.IOException("down")
        linked.invalidate()
        runCurrent()
        assertEquals(setOf("v1"), likes.ids.value)
        account.failWith = null
        testScheduler.advanceTimeBy(5_001)
        assertEquals(setOf("v1"), likes.ids.value)
    }

    @Test fun `a list read while a tap is on its way does not undo the tap`() = runTest {
        val likes = LikesController(this, repo)
        backgroundScope.launch { likes.follow() }
        runCurrent()
        gate = CompletableDeferred()
        likes.toggle(video)
        runCurrent()
        repo.invalidate()
        runCurrent()
        assertEquals(setOf("v1"), likes.ids.value)
        gate!!.complete(Unit)
        advanceUntilIdle()
        assertEquals(setOf("v1"), likes.ids.value)
    }

    @Test fun `a refused tap is taken back and reported`() = runTest {
        var said = 0
        val likes = LikesController(this, repo, onFailed = { said++ })
        account.failWith = java.io.IOException("down")
        likes.toggle(video)
        assertEquals(setOf("v1"), likes.ids.value)
        advanceUntilIdle()
        assertEquals(emptySet<String>(), likes.ids.value)
        assertEquals(1, said)
    }
}
