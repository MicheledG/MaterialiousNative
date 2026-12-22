package it.micheledg.materialious.app.ui

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import it.micheledg.materialious.app.design.PHONE
import it.micheledg.materialious.app.design.Samples
import it.micheledg.materialious.app.data.ChannelsState
import it.micheledg.materialious.app.data.SeenUploads
import it.micheledg.materialious.app.data.FeedState
import it.micheledg.materialious.data.Subscription
import it.micheledg.materialious.feed.ChannelOrderMode
import androidx.compose.ui.test.performTextInput
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = PHONE)
class SubscriptionsTest {
    @get:Rule val compose = createComposeRule()

    private val subs = listOf(Subscription("Beta", "B"), Subscription("alpha", "A"), Subscription("Gamma", "G"), Subscription("Delta", "D"))
    private fun video(id: String, author: String, published: Long) = Samples.videos[0].copy(videoId = id, author = author, authorId = author.uppercase().take(1), published = published)

    private fun ids(order: ChannelListOrder, videos: List<it.micheledg.materialious.network.FeedVideo> = emptyList(), seen: SeenUploads = SeenUploads.None) =
        order.apply(subs, videos, seen).map { it.authorId }

    @Test
    fun `new activity puts unseen channels first, then the newest upload, then the silent ones by name`() {
        val videos = listOf(video("v1", "Gamma", 100), video("v2", "Beta", 300), video("v3", "Gamma", 200))
        val order = ChannelListOrder(ChannelOrderMode.New, nowSeconds = 400)
        assertEquals(listOf("B", "G", "A", "D"), ids(order, videos))
        assertEquals(listOf("G", "B", "A", "D"), ids(order, videos, SeenUploads(baseline = 250, seen = mapOf("B" to 300L)).copy(baseline = 150)))
    }

    @Test
    fun `relevant is the default and with no engagement follows the newest upload`() {
        val videos = listOf(video("v1", "Gamma", 100), video("v2", "Beta", 300))
        assertEquals(ChannelOrderMode.Relevant, ChannelListOrder().mode)
        assertEquals(listOf("B", "G", "A", "D"), ids(ChannelListOrder(nowSeconds = 400), videos))
    }

    @Test
    fun `relevant keeps the priority tiers strict`() {
        val profile = it.micheledg.materialious.feed.Profiles.setPriority(
            it.micheledg.materialious.feed.Profiles.setPriority(it.micheledg.materialious.feed.Profile.EMPTY, "A", it.micheledg.materialious.feed.Priority.Never, 1L),
            "D", it.micheledg.materialious.feed.Priority.More, 2L,
        )
        assertEquals(listOf("D", "B", "G", "A"), ids(ChannelListOrder(profile = profile, nowSeconds = 400)))
    }

    private fun screen(
        state: ChannelsState = ChannelsState(subs),
        actions: ShellActions = ShellActions(),
        feed: FeedState = Samples.feed,
        onUnsubscribe: (Subscription) -> Unit = {},
        mode: SubscriptionsMode = SubscriptionsMode.Channels,
        seen: SeenUploads = SeenUploads.None,
        onSeen: (String) -> Unit = {},
        watch: it.micheledg.materialious.data.WatchProgress? = null,
        order: ChannelListOrder = ChannelListOrder(ChannelOrderMode.Name),
        onOrder: (ChannelOrderMode) -> Unit = {},
    ) = compose.setContent {
        MaterialiousTheme(dynamic = false) {
            androidx.compose.runtime.CompositionLocalProvider(it.micheledg.materialious.ui.LocalWatchProgress provides watch) {
            SubscriptionsScreen(state, Samples.settings, "https://yt.example.org", feed, actions, onUnsubscribe = onUnsubscribe, initialMode = mode, seen = seen, onSeen = onSeen, order = order, onOrder = onOrder)
            }
        }
    }

    @Test
    fun `A-Z sorts by name ignoring case and accents`() {
        assertEquals(listOf("A", "B", "D", "G"), ids(ChannelListOrder(ChannelOrderMode.Name)))
    }

    @Test
    fun `the sort menu offers the three orders and a pick is reported`() {
        val picked = mutableListOf<ChannelOrderMode>()
        screen(order = ChannelListOrder(ChannelOrderMode.Relevant), onOrder = { picked += it })
        compose.onNodeWithTag("channels-sort").performClick()
        compose.onNodeWithText("Most relevant").assertExists()
        compose.onNodeWithText("A-Z").assertExists()
        compose.onNodeWithText("New activity").performClick()
        assertEquals(listOf(ChannelOrderMode.New), picked)
    }

    @Test
    fun `the search keeps the channels whose name holds the text`() {
        assertEquals(listOf("D"), filterChannels(subs, "delt").map { it.authorId })
        assertEquals(listOf("B", "D"), filterChannels(ChannelListOrder(ChannelOrderMode.Name).apply(subs, emptyList(), SeenUploads.None), "TA").map { it.authorId })
        assertEquals(4, filterChannels(subs, "  ").size)
    }

    @Test
    fun `the channels list holds every channel and a way back to the feed`() {
        screen()
        compose.onNodeWithTag("channels-back").assertExists()
        listOf("alpha", "Beta", "Delta", "Gamma").forEach { compose.onNodeWithText(it).assertExists() }
    }

    @Test
    fun `a tap on a channel row opens the channel`() {
        val opened = mutableListOf<String>()
        screen(actions = ShellActions(onOpenChannel = { opened += it }))
        compose.onNodeWithText("Gamma").performClick()
        assertEquals(listOf("G"), opened)
    }

    @Test
    fun `the Subscribed button unsubscribes and does not open the channel`() {
        val opened = mutableListOf<String>()
        val gone = mutableListOf<String>()
        screen(actions = ShellActions(onOpenChannel = { opened += it }), onUnsubscribe = { gone += it.authorId })
        compose.onNodeWithTag("channel-menu-G").performClick()
        compose.onNodeWithTag("unsubscribe-G").performClick()
        assertEquals(listOf("G"), gone)
        assertEquals(emptyList<String>(), opened)
    }

    @Test
    fun `typing in the search narrows the list`() {
        screen()
        compose.onNodeWithTag("channels-search").performTextInput("gam")
        compose.onNodeWithText("Gamma").assertExists()
        compose.onNodeWithText("Beta").assertDoesNotExist()
        compose.onNodeWithTag("channels-search").performTextInput("zzz")
        compose.onNodeWithText("No channel matches").assertExists()
    }

    @Test
    fun `Add channel asks the shell for the channel search`() {
        var asked = 0
        screen(actions = ShellActions(onAddChannel = { asked++ }))
        compose.onNodeWithTag("channels-add").performClick()
        assertEquals(1, asked)
    }

    @Test
    fun `the Videos half is the feed as it came, newest first, with its chips`() {
        val videos = listOf(video("v1", "Gamma", 1).copy(title = "From Gamma"), video("v2", "Gamma", 2).copy(title = "Also Gamma"), video("v3", "Beta", 3).copy(title = "From Beta"))
        screen(feed = Samples.feed.copy(videos = videos), mode = SubscriptionsMode.Videos)
        compose.onNodeWithTag("channel-strip").assertExists()
        compose.onNodeWithText("From Gamma").assertExists()
        compose.onNodeWithText("Also Gamma").assertExists()
        compose.onNodeWithText("From Beta").assertExists()
        compose.onNodeWithText("Live").assertExists()
    }

    @Test
    fun `All on the strip opens the channels and back returns to the feed`() {
        screen(mode = SubscriptionsMode.Videos)
        compose.onNodeWithTag("channels-add").assertDoesNotExist()
        compose.onNodeWithTag("strip-all").performClick()
        compose.onNodeWithTag("channels-add").assertExists()
        compose.onNodeWithTag("channels-back").performClick()
        compose.onNodeWithTag("channels-add").assertDoesNotExist()
        compose.onNodeWithTag("strip-all").assertExists()
    }

    @Test
    fun `a channel with an upload after the baseline wears the dot and a tap marks it seen`() {
        val opened = mutableListOf<String>(); val marked = mutableListOf<String>()
        val videos = listOf(video("v1", "Gamma", 500), video("v2", "Beta", 100))
        screen(
            feed = Samples.feed.copy(videos = videos), mode = SubscriptionsMode.Videos,
            seen = SeenUploads(baseline = 300),
            actions = ShellActions(onOpenChannel = { opened += it }), onSeen = { marked += it },
        )
        compose.onNodeWithTag("strip-new-G").assertExists()
        compose.onNodeWithTag("strip-B").assertExists()
        compose.onNodeWithTag("strip-new-G").performClick()
        assertEquals(listOf("G"), opened)
        assertEquals(listOf("G"), marked)
    }

    @Test
    fun `Unwatched and Continue watching read the history and are offered only with one`() {
        val videos = listOf(video("v1", "Gamma", 1).copy(title = "Half seen"), video("v2", "Gamma", 2).copy(title = "Never seen"))
        screen(feed = Samples.feed.copy(videos = videos), mode = SubscriptionsMode.Videos)
        compose.onNodeWithText("Unwatched").assertDoesNotExist()
    }

    @Test
    fun `the Unwatched chip hides what was watched and Continue watching keeps what was started`() {
        val videos = listOf(video("v1", "Gamma", 1).copy(title = "Half seen"), video("v2", "Gamma", 2).copy(title = "Never seen"))
        val watch = it.micheledg.materialious.data.WatchProgress(
            it.micheledg.materialious.data.HistoryRepository(it.micheledg.materialious.data.FakeAccountApi(), it.micheledg.materialious.data.DataSettings()),
            kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Unconfined),
        ).also { it.record("v1", 50, 100) }
        screen(feed = Samples.feed.copy(videos = videos), mode = SubscriptionsMode.Videos, watch = watch)
        compose.onNodeWithText("Unwatched").performClick()
        compose.onNodeWithText("Never seen").assertExists()
        compose.onNodeWithText("Half seen").assertDoesNotExist()
        compose.onNodeWithText("Continue watching").performClick()
        compose.onNodeWithText("Half seen").assertExists()
        compose.onNodeWithText("Never seen").assertDoesNotExist()
    }

    @Test
    fun `an upload is new only after the time the channel was last opened`() {
        val seen = SeenUploads(baseline = 100, seen = mapOf("A" to 400L))
        assertTrue(seen.isNew("G", 101))
        assertFalse(seen.isNew("G", 100))
        assertFalse(seen.isNew("A", 400))
        assertTrue(seen.isNew("A", 401))
        assertFalse(seen.isNew("G", 0))
        assertFalse(SeenUploads.None.isNew("G", 10_000))
    }

    @Test
    fun `an empty list says so and still offers Add channel`() {
        screen(state = ChannelsState(emptyList()))
        compose.onNodeWithText("No subscriptions yet").assertExists()
        compose.onNodeWithTag("channels-add").assertExists()
    }
}
