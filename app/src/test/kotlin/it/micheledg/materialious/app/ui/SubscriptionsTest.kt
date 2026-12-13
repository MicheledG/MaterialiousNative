package it.micheledg.materialious.app.ui

import androidx.compose.ui.test.assertIsSelected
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
import it.micheledg.materialious.app.data.FeedState
import it.micheledg.materialious.data.Subscription
import androidx.compose.ui.test.performTextInput
import org.junit.Assert.assertEquals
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

    @Test
    fun `channels with the newest video come first and the silent ones follow by name`() {
        val videos = listOf(video("v1", "Gamma", 100), video("v2", "Beta", 300), video("v3", "Gamma", 200))
        assertEquals(listOf("B", "G", "A", "D"), orderChannels(subs, videos).map { it.authorId })
    }

    private fun screen(
        state: ChannelsState = ChannelsState(subs),
        actions: ShellActions = ShellActions(),
        feed: FeedState = Samples.feed,
        onUnsubscribe: (Subscription) -> Unit = {},
        mode: SubscriptionsMode = SubscriptionsMode.Channels,
    ) = compose.setContent {
        MaterialiousTheme(dynamic = false) {
            SubscriptionsScreen(state, Samples.settings, "https://yt.example.org", feed, actions, onUnsubscribe = onUnsubscribe, initialMode = mode)
        }
    }

    @Test
    fun `channels are sorted by name ignoring case`() {
        assertEquals(listOf("A", "B", "D", "G"), sortChannels(subs).map { it.authorId })
    }

    @Test
    fun `the search keeps the channels whose name holds the text`() {
        assertEquals(listOf("D"), filterChannels(subs, "delt").map { it.authorId })
        assertEquals(listOf("B", "D"), filterChannels(sortChannels(subs), "TA").map { it.authorId })
        assertEquals(4, filterChannels(subs, "  ").size)
    }

    @Test
    fun `the Channels half opens first with every channel`() {
        screen()
        compose.onNodeWithTag("mode-Channels").assertIsSelected()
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
        compose.onNodeWithTag("mode-Videos").assertIsSelected()
        compose.onNodeWithText("From Gamma").assertExists()
        compose.onNodeWithText("Also Gamma").assertExists()
        compose.onNodeWithText("From Beta").assertExists()
        compose.onNodeWithText("Live").assertExists()
    }

    @Test
    fun `the switch moves between the halves`() {
        screen()
        compose.onNodeWithTag("mode-Videos").performClick()
        compose.onNodeWithTag("mode-Videos").assertIsSelected()
        compose.onNodeWithTag("channels-add").assertDoesNotExist()
        compose.onNodeWithTag("mode-Channels").performClick()
        compose.onNodeWithTag("channels-add").assertExists()
    }

    @Test
    fun `an empty list says so and still offers Add channel`() {
        screen(state = ChannelsState(emptyList()))
        compose.onNodeWithText("No subscriptions yet").assertExists()
        compose.onNodeWithTag("channels-add").assertExists()
    }
}
