package it.micheledg.materialious.watch

import kotlinx.coroutines.launch
import androidx.paging.testing.asSnapshot
import it.micheledg.materialious.data.CommentSort
import it.micheledg.materialious.data.DataServices
import it.micheledg.materialious.data.DataSettings
import it.micheledg.materialious.data.FakeAccountApi
import it.micheledg.materialious.data.FakeInvidiousApi
import it.micheledg.materialious.data.Fixtures
import it.micheledg.materialious.data.VideoDetails
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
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
class WatchViewModelTest {
    private val api = object : FakeInvidiousApi() {
        var details: VideoDetails = Fixtures.video
        override suspend fun video(videoId: String): VideoDetails { calls += "video $videoId"; failWith?.let { throw it }; return details }
    }
    private val account = FakeAccountApi()
    private var retryWaits = emptyList<Long>()
    private val slept = mutableListOf<Long>()

    private fun vm(settings: DataSettings = DataSettings(invidiousLinked = true), acc: FakeAccountApi? = account) =
        WatchViewModel(DataServices(api, acc, settings, "https://yt.example"), Fixtures.video.videoId, retryWaitsMs = retryWaits, sleep = { slept += it })

    @Before fun main() = Dispatchers.setMain(UnconfinedTestDispatcher())
    @After fun reset() = Dispatchers.resetMain()

    @Test fun detailsLoadAndTheSubscriptionIsLearned() = runTest {
        api.subscribed += Fixtures.video.authorId
        val s = vm().state.value as WatchState.Loaded
        assertEquals(Fixtures.video.title, s.details.title)
        assertEquals(true, s.subscribed)
    }

    @Test fun repliesAreReadFromTheCommentsContinuation() = runTest {
        val m = vm()
        val parent = it.micheledg.materialious.data.Comment(commentId = "c1", replies = it.micheledg.materialious.data.CommentReplies(3, "reply-token"))
        m.repliesOf(parent).asSnapshot()
        assertTrue(api.calls.any { it.startsWith("comments ${Fixtures.video.videoId}") && it.endsWith("reply-token") })
        assertTrue(m.repliesOf(it.micheledg.materialious.data.Comment(commentId = "c2")).asSnapshot().isEmpty())
    }

    @Test fun withNoStoreTheSubscribeButtonIsHidden() = runTest {
        assertNull((vm(DataSettings(), acc = null).state.value as WatchState.Loaded).subscribed)
    }

    @Test fun aFailureIsAStateAndRetryRecovers() = runTest {
        api.failWith = java.io.IOException("down")
        val m = vm()
        assertTrue(m.state.value is WatchState.Failed)
        api.failWith = null
        m.load()
        assertTrue(m.state.value is WatchState.Loaded)
    }

    @Test fun aDroppedConnectionIsAskedAgainBeforeTheViewerSeesAnError() = runTest {
        retryWaits = listOf(10L, 20L)
        var failures = 2
        val flaky = object : FakeInvidiousApi() {
            override suspend fun video(videoId: String): VideoDetails { calls += "video"; if (failures-- > 0) throw java.io.IOException("reset"); return Fixtures.video }
        }
        val m = WatchViewModel(DataServices(flaky, account, DataSettings(), "https://yt.example"), Fixtures.video.videoId, retryWaitsMs = retryWaits, sleep = { slept += it })
        assertTrue(m.state.value is WatchState.Loaded)
        assertEquals(listOf(10L, 20L), slept)
        assertEquals(3, flaky.calls.count { it == "video" })
    }

    @Test fun aRefusedAnswerIsNotAskedAgainAndTheLastFailureIsShown() = runTest {
        retryWaits = listOf(10L, 20L)
        api.failWith = it.micheledg.materialious.network.BackendException("videos answered 404", 404)
        assertTrue(vm().state.value is WatchState.Failed)
        assertEquals(emptyList<Long>(), slept)
        slept.clear()
        api.failWith = java.io.IOException("down")
        assertTrue(vm().state.value is WatchState.Failed)
        assertEquals(listOf(10L, 20L), slept)
    }

    @Test fun theLoadedVideoIsHandedToTheHistory() = runTest {
        var ref: String? = null
        val m = vm()
        m.onLoaded = { ref = it.videoId }
        m.load()
        assertEquals(Fixtures.video.videoId, ref)
    }

    /** The page of a video closed and opened again is still there: what it knows has to reach the new bar and end screen. */
    @Test fun aPageOpenedAgainSaysWhatItAlreadyKnows() = runTest {
        val m = vm()
        var ref: String? = null
        var related = -1
        m.onLoaded = { ref = it.videoId }
        m.onRelated = { related = it.size }
        m.announce()
        assertEquals(Fixtures.video.videoId, ref)
        assertEquals(Fixtures.video.recommendedVideos.map { it.videoId }.distinct().size, related)
    }

    @Test fun aPageOpenedAgainAsksWhetherTheChannelIsFollowedWhenItCouldNotTell() = runTest {
        var down = true
        val flaky = object : FakeInvidiousApi() {
            override suspend fun video(videoId: String) = Fixtures.video
            override suspend fun subscriptions() = if (down) throw java.io.IOException("down") else super.subscriptions()
        }
        flaky.subscribed += Fixtures.video.authorId
        val m = WatchViewModel(DataServices(flaky, null, DataSettings(invidiousLinked = true), "https://yt.example"), Fixtures.video.videoId, retryWaitsMs = listOf(10L), sleep = { slept += it })
        assertNull((m.state.value as WatchState.Loaded).subscribed)
        assertEquals(listOf(10L), slept)
        down = false
        m.announce()
        assertEquals(true, (m.state.value as WatchState.Loaded).subscribed)
    }

    /** A setting changed since makes new services; the page left open holds the old ones. */
    @Test fun aChannelLeftThroughLaterServicesShowsOnThePage() = runTest {
        api.subscribed += Fixtures.video.authorId
        val changes = it.micheledg.materialious.data.DataChanges()
        fun services() = DataServices(api, account, DataSettings(invidiousLinked = true), "https://yt.example", changes = changes)
        val m = WatchViewModel(services(), Fixtures.video.videoId)
        assertEquals(true, (m.state.value as WatchState.Loaded).subscribed)
        services().subscriptions.unsubscribe(Fixtures.video.authorId)
        assertEquals(false, (m.state.value as WatchState.Loaded).subscribed)
    }

    @Test fun subscribingShowsAtOnceAndIsTakenBackWhenRefused() = runTest {
        val m = vm()
        m.toggleSubscribe()
        assertEquals(true, (m.state.value as WatchState.Loaded).subscribed)
        assertTrue(Fixtures.video.authorId in api.subscribed)
        val failing = object : FakeInvidiousApi() {
            override suspend fun video(videoId: String) = Fixtures.video
            override suspend fun subscribe(channelId: String) { throw java.io.IOException("403") }
        }
        val m2 = WatchViewModel(DataServices(failing, null, DataSettings(invidiousLinked = true), "https://yt.example"), Fixtures.video.videoId)
        var said = 0
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { m2.failures.collect { said++ } }
        m2.toggleSubscribe()
        assertEquals(1, said)
        val s = m2.state.value as WatchState.Loaded
        assertEquals(false, s.subscribed); assertFalse(s.busy)
    }

    @Test fun relatedVideosPageInChunksWithoutTheCurrentOne() = runTest {
        val related = Fixtures.video.recommendedVideos
        api.details = Fixtures.video.copy(recommendedVideos = related + related[0].copy(videoId = Fixtures.video.videoId))
        val all = vm().related.asSnapshot { scrollTo(100) }
        assertFalse(all.any { it.videoId == Fixtures.video.videoId })
        assertEquals(related.map { it.videoId }.distinct().size, all.size)
    }

    @Test fun aVideoWithoutSuggestionsGetsYouTubesOwn() = runTest {
        val own = Fixtures.video.recommendedVideos
        api.details = Fixtures.video.copy(recommendedVideos = emptyList())
        var asked = 0
        val services = DataServices(api, account, DataSettings(), "https://yt.example", youtubeRelated = { asked++; own })
        val m = WatchViewModel(services, Fixtures.video.videoId)
        assertEquals(own.map { it.videoId }.distinct().filter { it != Fixtures.video.videoId }, m.related.asSnapshot().map { it.videoId })
        // Autoplay asks for the same list a little later: it is not fetched twice.
        assertEquals(own, services.relatedTo(api.details))
        assertEquals(1, asked)
    }

    @Test fun suggestionsThatCannotBeReadLeaveThePageUp() = runTest {
        api.details = Fixtures.video.copy(recommendedVideos = emptyList())
        val m = WatchViewModel(DataServices(api, account, DataSettings(), "https://yt.example", youtubeRelated = { throw java.io.IOException() }), Fixtures.video.videoId)
        assertTrue(m.state.value is WatchState.Loaded)
    }

    @Test fun commentsPageByContinuationAndCountTheTotal() = runTest {
        val m = vm()
        val first = m.comments.asSnapshot()
        assertTrue(first.isNotEmpty())
        assertEquals(9792L, m.commentsInfo.value.count)
        assertTrue(api.calls.any { it.startsWith("comments") && it.endsWith("null") })
        m.comments.asSnapshot { scrollTo(first.size + 5) }
        assertTrue(api.calls.any { it.endsWith("token-2") })
    }

    @Test fun changingTheSortAsksAgain() = runTest {
        val m = vm()
        m.comments.asSnapshot()
        m.setCommentSort(CommentSort.New)
        m.comments.asSnapshot()
        assertTrue(api.calls.any { it.contains("comments") && it.contains("New") })
    }

    @Test fun aLaterPageWithoutACountKeepsTheCount() = runTest {
        val paged = object : FakeInvidiousApi() {
            override suspend fun comments(videoId: String, sort: CommentSort, continuation: String?) =
                super.comments(videoId, sort, continuation).let { if (continuation == null) it else it.copy(commentCount = 0) }
        }
        val m = WatchViewModel(DataServices(paged, null, DataSettings(), "https://yt.example"), Fixtures.video.videoId)
        val first = m.comments.asSnapshot()
        m.comments.asSnapshot { scrollTo(first.size + 5) }
        assertEquals(9792L, m.commentsInfo.value.count)
    }

    @Test fun commentsSwitchedOffAreNoCommentsNotAFailure() = runTest {
        val off = object : FakeInvidiousApi() {
            override suspend fun comments(videoId: String, sort: CommentSort, continuation: String?): it.micheledg.materialious.data.CommentsPage =
                throw it.micheledg.materialious.network.BackendException("Comments not found.", 404)
        }
        val m = WatchViewModel(DataServices(off, null, DataSettings(), "https://yt.example"), Fixtures.video.videoId)
        assertTrue(m.comments.asSnapshot().isEmpty())
    }

    @Test fun aChannelLeftElsewhereIsNoLongerSubscribedHere() = runTest {
        api.subscribed += Fixtures.video.authorId
        val services = DataServices(api, account, DataSettings(invidiousLinked = true), "https://yt.example")
        val m = WatchViewModel(services, Fixtures.video.videoId)
        fun subscribed() = (m.state.value as WatchState.Loaded).subscribed
        assertEquals(true, subscribed())
        services.subscriptions.unsubscribe(Fixtures.video.authorId)
        assertEquals(false, subscribed())
        services.subscriptions.subscribe(Fixtures.video.authorId, "")
        assertEquals(true, subscribed())
    }
}
