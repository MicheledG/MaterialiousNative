package it.micheledg.materialious.data

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class RepositoryTest {
    private val ref = VideoRef("v1", "Title", "Author", "UC1", "https://t", 60)

    @Test fun subscriptionsGoToInvidiousWhenLinked() = runTest {
        val inv = FakeInvidiousApi(); val acc = FakeAccountApi()
        val repo = SubscriptionRepository(inv, acc, DataSettings(invidiousLinked = true))
        repo.subscribe("UC1", "A")
        assertTrue(repo.isSubscribed("UC1"))
        repo.unsubscribe("UC1")
        assertFalse(repo.isSubscribed("UC1"))
        assertEquals("both moves are told", 2, repo.changes.value)
        assertTrue(acc.calls.isEmpty())
    }

    @Test fun subscriptionsGoToTheAccountWithoutALink() = runTest {
        val inv = FakeInvidiousApi(); val acc = FakeAccountApi()
        val repo = SubscriptionRepository(inv, acc, DataSettings())
        repo.subscribe("UC1", "A")
        assertTrue(repo.isSubscribed("UC1"))
        assertEquals(listOf("subscribe UC1", "isSubscribed UC1"), acc.calls)
        assertTrue(inv.calls.isEmpty())
    }

    @Test fun noPlaceMeansNotAvailable() = runTest {
        val repo = SubscriptionRepository(FakeInvidiousApi(), null, DataSettings())
        assertFalse(repo.available)
        assertFalse(repo.isSubscribed("UC1"))
    }

    @Test fun playlistsMergeBothSourcesAndSurviveOneFailing() = runTest {
        val inv = FakeInvidiousApi().apply { personal = listOf(PlaylistDetails("PL1", "Invidious one", videoCount = 3)) }
        val acc = FakeAccountApi().apply { lists += PlaylistDetails("materialious-a", "Mine", isListed = false) }
        val repo = PlaylistRepository(inv, acc, DataSettings(invidiousLinked = true), "https://yt")
        assertEquals(listOf("Mine", "Invidious one"), repo.summaries().map { it.title })
        assertEquals(listOf(PlaylistProvider.Materialious, PlaylistProvider.Invidious), repo.providers)

        acc.failWith = java.io.IOException("down")
        assertEquals(listOf("Invidious one"), repo.summaries(force = true).map { it.title })
        inv.failWith = java.io.IOException("down")
        try { repo.all(force = true); org.junit.Assert.fail() } catch (_: java.io.IOException) {}
    }

    @Test fun playlistWritesRouteByIdPrefixAndDropTheCache() = runTest {
        val inv = FakeInvidiousApi(); val acc = FakeAccountApi()
        val repo = PlaylistRepository(inv, acc, DataSettings(invidiousLinked = true), "https://yt")
        val id = repo.create("Mix", PlaylistProvider.Materialious)
        assertTrue(id.startsWith(BACKEND_PLAYLIST_PREFIX))
        repo.add(id, ref)
        assertEquals(1, repo.all().first { it.playlistId == id }.videos.size)
        repo.add("PL9", ref)
        assertTrue("addToPlaylist PL9 v1" in inv.calls)
        repo.remove(id, "idx0")
        assertEquals(0, repo.all().first { it.playlistId == id }.videos.size)
        repo.delete(id)
        assertTrue(repo.all().none { it.playlistId == id })
        try { repo.rename(id, "x"); org.junit.Assert.fail() } catch (_: IllegalArgumentException) {}
    }

    /** Another device changes the lists after they were read here: a save and a Like look again first. */
    @Test fun aSaveAndALikeReadTheListsAnew() = runTest {
        val acc = FakeAccountApi()
        val repo = PlaylistRepository(FakeInvidiousApi(), acc, DataSettings(), "https://yt")
        repo.saveToWatchLater(ref)
        repo.setLiked(ref, true)
        repo.all()
        acc.lists.replaceAll { it.copy(videos = emptyList(), videoCount = 0) }
        assertEquals(WatchLaterSave.Added, repo.saveToWatchLater(ref))
        repo.all()
        acc.lists.removeAll { it.title == LIKED_TITLE }
        repo.setLiked(ref, true)
        assertEquals(1, acc.lists.single { it.title == LIKED_TITLE }.videos.size)
        repo.all()
        // Liked again elsewhere, under another entry: taking it back removes that one.
        acc.lists.replaceAll { l -> l.copy(videos = l.videos.map { it.copy(indexId = "other") }) }
        repo.setLiked(ref, false)
        assertTrue(acc.lists.single { it.title == LIKED_TITLE }.videos.isEmpty())
    }

    @Test fun openingAListTakesTheIdAlreadyReadAndReadsOnlyForOneNotFound() = runTest {
        val acc = FakeAccountApi()
        val repo = PlaylistRepository(FakeInvidiousApi(), acc, DataSettings(), "https://yt")
        val later = repo.watchLaterId()
        repo.all()
        acc.failWith = java.io.IOException("down")
        assertEquals(later, repo.watchLaterId(fresh = false))
        acc.failWith = null
        // Liked on another device after the read: not found here, so read anew.
        val liked = acc.createPlaylist(LIKED_TITLE)
        assertEquals(liked, repo.likedId(fresh = false))
    }

    @Test fun historyIsInertWithoutAnAccountOrWhenOff() = runTest {
        assertTrue(HistoryRepository(null, DataSettings()).page(0).isEmpty())
        assertTrue(HistoryRepository(null, DataSettings()).recent(2).isEmpty())
        val acc = FakeAccountApi()
        val off = HistoryRepository(acc, DataSettings(watchHistoryEnabled = false))
        off.record(ref, 3)
        assertTrue(acc.calls.isEmpty())
    }

    /** The backend's pages start at 0: a history of one page is all in [HistoryRepository.recent]. */
    @Test fun recentStartsFromTheNewestVideo() = runTest {
        val acc = FakeAccountApi(); val repo = HistoryRepository(acc, DataSettings())
        fun entry(n: Int) = HistoryEntry("v$n", "t$n", "a", "UC1", "", 60, 30, n.toLong())
        repeat(81) { acc.entries += entry(it) }
        assertEquals("v80", repo.recent().first().videoId)
        assertEquals(81, repo.recent(pages = 2).size)
        repeat(40) { acc.entries += entry(81 + it) }
        assertEquals(121, repo.recent(pages = 4).size)
        assertEquals("v120", repo.recent(pages = 4).first().videoId)
    }

    /** A screen that comes back starts from the last answer, without what was removed meanwhile. */
    @Test fun theLastAnswerIsKeptWithoutRemovedVideos() = runTest {
        val acc = FakeAccountApi(); val repo = HistoryRepository(acc, DataSettings())
        assertEquals(null, repo.latest)
        repeat(3) { acc.entries += HistoryEntry("v$it", "t$it", "a", "UC1", "", 60, 30, it.toLong()) }
        repo.recent()
        repo.delete("v2")
        assertEquals(listOf("v1", "v0"), repo.latest?.map { it.videoId })
        repo.clear()
        assertEquals(null, repo.latest)
    }

    @Test fun recordingSavesOnceThenUpdatesProgress() = runTest {
        val acc = FakeAccountApi(); val repo = HistoryRepository(acc, DataSettings())
        repo.record(ref, 3)
        repo.record(ref, 30)
        assertEquals(1, acc.entries.size)
        assertEquals(30, acc.entries.single().progress)
        repo.delete("v1")
        assertTrue(acc.entries.isEmpty())
    }

    /** A YouTube playlist of [count] videos as Invidious pages it: up to 200 from fifty before the page's hundred. */
    private class Overlapping(private val count: Int, private val hidden: Int = 0) : FakeInvidiousApi() {
        val pages = mutableListOf<Int>()
        override suspend fun playlist(playlistId: String, page: Int): PlaylistDetails {
            pages += page
            val from = if (page == 1) 0 else (page - 1) * 100 - 50
            val to = minOf(count, from + 200)
            val videos = (from until to).filter { it >= hidden }.map { PlaylistVideo("v$it", index = it) }
            return Fixtures.playlist.copy(playlistId = playlistId, title = "Long", videoCount = count, videos = videos)
        }
    }

    private suspend fun walked(api: FakeInvidiousApi): List<String> {
        val walk = PlaylistWalk(PlaylistRepository(api, null, DataSettings(), "https://yt"), "PL1")
        val out = mutableListOf<String>()
        var next: Int? = 1
        while (next != null) walk.read(next).let { out += it.details.videos.map { v -> v.videoId }; next = it.next }
        return out
    }

    @Test fun aPlaylistWhosePagesOverlapIsReadOnceAndWhole() = runTest {
        for (count in listOf(1, 50, 100, 182, 200, 201, 350, 1234)) {
            val api = Overlapping(count)
            assertEquals("$count", (0 until count).map { "v$it" }, walked(api))
        }
        val short = Overlapping(182)
        walked(short)
        assertEquals("a list read whole is not asked for more", listOf(1), short.pages)
    }

    @Test fun aPageMadeShortByHiddenVideosIsNotTheEnd() = runTest {
        assertEquals((120 until 450).map { "v$it" }, walked(Overlapping(450, hidden = 120)))
    }

    @Test fun aWalkCanStartAgain() = runTest {
        val walk = PlaylistWalk(PlaylistRepository(Overlapping(10), null, DataSettings(), "https://yt"), "PL1")
        assertEquals(10, walk.read(1).details.videos.size)
        assertEquals(10, walk.read(1).details.videos.size)
    }

    @Test fun halfOfThePlaylistsIsShownButNotKeptAndMakesNoSecondWatchLater() = runTest {
        var down = true
        val made = mutableListOf<String>()
        val inv = object : FakeInvidiousApi() {
            override suspend fun personalPlaylists(): List<PlaylistDetails> =
                if (down) throw java.io.IOException("down") else listOf(Fixtures.playlist.copy(playlistId = "IVwl", title = WATCH_LATER_TITLE, videos = emptyList(), videoCount = 0))
        }
        val acc = object : FakeAccountApi() {
            override suspend fun createPlaylist(title: String): String { made += title; return super.createPlaylist(title) }
        }
        val repo = PlaylistRepository(inv, acc, DataSettings(invidiousLinked = true), "https://yt")
        assertEquals(0, repo.all().size)
        try { repo.watchLaterId(); org.junit.Assert.fail() } catch (e: java.io.IOException) { assertEquals("down", e.message) }
        assertTrue(made.isEmpty())
        down = false
        assertEquals("IVwl", repo.watchLaterId())
        assertTrue(made.isEmpty())
    }

    @Test fun aLikeIsNotTakenBackInSilenceWhenThePlaceThatHoldsItDoesNotAnswer() = runTest {
        val inv = object : FakeInvidiousApi() {
            override suspend fun personalPlaylists(): List<PlaylistDetails> = throw java.io.IOException("down")
        }
        val repo = PlaylistRepository(inv, FakeAccountApi(), DataSettings(invidiousLinked = true), "https://yt")
        try { repo.setLiked(VideoRef("v1", "T", "A", "UC1", "", 60), false); org.junit.Assert.fail() } catch (e: java.io.IOException) { assertEquals("down", e.message) }
    }

    @Test fun aSubscriptionThatCannotBeCheckedIsAFailureNotANo() = runTest {
        val inv = FakeInvidiousApi().apply { failWith = java.io.IOException("down") }
        val repo = SubscriptionRepository(inv, null, DataSettings(invidiousLinked = true))
        try { repo.isSubscribed("UC1"); org.junit.Assert.fail() } catch (e: java.io.IOException) { assertEquals("down", e.message) }
    }

    @Test fun theLastListAnswersForAServerThatDoesNot() = runTest {
        val inv = FakeInvidiousApi()
        val repo = SubscriptionRepository(inv, null, DataSettings(invidiousLinked = true))
        repo.subscribe("UC1", "A"); repo.subscribe("UC2", "B")
        repo.list()
        repo.unsubscribe("UC2")
        assertEquals(listOf("UC1"), repo.known?.map { it.authorId })
        inv.failWith = java.io.IOException("down")
        assertTrue(repo.isSubscribed("UC1"))
        assertFalse(repo.isSubscribed("UC2"))
    }

    /** An account whose playlist writes wait for [gate]. */
    private class Slow(private val gate: CompletableDeferred<Unit>) : FakeAccountApi() {
        override suspend fun createPlaylist(title: String): String { gate.await(); return super.createPlaylist(title) }
        override suspend fun addToPlaylist(playlistId: String, video: VideoRef) { gate.await(); super.addToPlaylist(playlistId, video) }
    }

    @Test fun aLikeTakenBackWhileItIsBeingSavedLeavesTheVideoNotLiked() = runTest {
        val gate = CompletableDeferred<Unit>(); val acc = Slow(gate)
        acc.lists += PlaylistDetails("materialious-likes", LIKED_TITLE, isListed = false)
        val repo = PlaylistRepository(FakeInvidiousApi(), acc, DataSettings(), "https://yt")
        val taps = listOf(true, false).map { on -> launch { repo.setLiked(ref, on) } }
        runCurrent()
        gate.complete(Unit)
        taps.joinAll()
        assertTrue(acc.lists.single().videos.isEmpty())
    }

    @Test fun twoQuickFirstSavesMakeOneList() = runTest {
        val gate = CompletableDeferred<Unit>(); val acc = Slow(gate)
        val repo = PlaylistRepository(FakeInvidiousApi(), acc, DataSettings(), "https://yt")
        val other = ref.copy(videoId = "v2")
        val taps = listOf(ref, other).flatMap { v -> listOf(launch { repo.setLiked(v, true) }, launch { repo.saveToWatchLater(v) }) }
        runCurrent()
        gate.complete(Unit)
        taps.joinAll()
        assertEquals(listOf(LIKED_TITLE, WATCH_LATER_TITLE), acc.lists.map { it.title }.sorted())
        assertTrue(acc.lists.all { l -> l.videos.map { it.videoId } == listOf("v1", "v2") })
    }
}
