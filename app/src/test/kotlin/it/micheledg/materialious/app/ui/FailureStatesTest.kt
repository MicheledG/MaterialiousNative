package it.micheledg.materialious.app.ui

import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import it.micheledg.materialious.app.data.ChannelsState
import it.micheledg.materialious.app.data.FeedError
import it.micheledg.materialious.app.data.FeedState
import it.micheledg.materialious.app.design.PHONE
import it.micheledg.materialious.app.design.Samples
import it.micheledg.materialious.ui.VideoActions
import it.micheledg.materialious.ui.VideoCardModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** What the screens show when something could not be loaded, or nothing matches. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = PHONE)
class FailureStatesTest {
    @get:Rule val compose = createAndroidComposeRule<androidx.activity.ComponentActivity>()

    private var loads = 0
    private val actions = ShellActions(onLoadMore = { loads++ })

    private fun shorts(feed: FeedState) = compose.setContent {
        MaterialiousTheme(dynamic = false) { TabScreen(Tab.Shorts, Samples.alice, Samples.profiles, Samples.settings, feed, actions) }
    }

    @Test
    fun `Shorts that could not be loaded say why and do not ask again by themselves`() {
        shorts(FeedState(error = FeedError.Network))
        compose.onNodeWithText("Try again").assertExists()
        compose.onNodeWithText("No Shorts from your subscriptions").assertDoesNotExist()
        assertEquals(0, loads)
    }

    @Test
    fun `Shorts still loading are not called empty`() {
        shorts(FeedState(loading = true))
        compose.onNodeWithText("No Shorts from your subscriptions").assertDoesNotExist()
    }

    @Test
    fun `Shorts are called empty once the feed has ended without any`() {
        shorts(FeedState(endReached = true))
        compose.onNodeWithText("No Shorts from your subscriptions").assertExists()
    }

    private fun feed(state: FeedState, cards: List<VideoCardModel>, filter: FeedFilter = FeedFilter.All) = compose.setContent {
        MaterialiousTheme(dynamic = false) { FeedContent(state, cards, {}, { loads++ }, VideoActions({}, {}), filter = filter) }
    }

    @Test
    fun `a failed page is asked for again only from the footer`() {
        val card = VideoCardModel.from(Samples.videos[0].toItem(true), "https://yt.example.org")
        feed(FeedState(videos = Samples.videos.take(1), error = FeedError.Network), listOf(card))
        compose.waitForIdle()
        assertEquals(0, loads)
        compose.onNodeWithText("Try again").performClick()
        assertEquals(1, loads)
    }

    @Test
    fun `the footer of a failed list asks for the failed load again, not for the next page`() {
        var retries = 0
        compose.setContent {
            MaterialiousTheme(dynamic = false) {
                TabScreen(Tab.Home, Samples.alice, Samples.profiles, Samples.settings,
                    FeedState(videos = Samples.videos.take(1), endReached = true, error = FeedError.Network),
                    ShellActions(onLoadMore = { loads++ }, onRetryFeed = { retries++ }))
            }
        }
        compose.waitUntil { compose.onAllNodesWithText("Try again").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("Try again").performClick()
        assertEquals(1, retries)
        assertEquals(0, loads)
    }

    @Test
    fun `suggestions keep coming at the end of a list whose feed failed`() {
        var more = 0
        val card = VideoCardModel.from(Samples.videos[0].toItem(true), "https://yt.example.org")
        compose.setContent {
            MaterialiousTheme(dynamic = false) {
                FeedContent(FeedState(error = FeedError.Network), listOf(card), {}, { loads++ }, VideoActions({}, {}), onNearEnd = { more++ })
            }
        }
        compose.waitForIdle()
        assertEquals(0, loads)
        // The footer's own row makes the list ask a second time.
        assertTrue(more > 0)
    }

    @Test
    fun `a chip with no match speaks of the filter`() {
        feed(FeedState(videos = Samples.videos.take(1), endReached = true), emptyList(), FeedFilter.Live)
        compose.onNodeWithText("No videos for this filter").assertExists()
    }

    @Test
    fun `the PIN field has the focus on arrival and system back cancels`() {
        var cancelled = false
        compose.setContent { MaterialiousTheme(dynamic = false) { PinScreen(Samples.tablet, null, {}, { cancelled = true }) } }
        compose.onNodeWithText("Enter PIN").assertIsFocused()
        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        assertEquals(true, cancelled)
    }

    @Test
    fun `with no channel followed the strip offers to add one`() {
        var add = false
        compose.setContent {
            MaterialiousTheme(dynamic = false) {
                SubscriptionsScreen(ChannelsState(emptyList()), Samples.settings, "https://yt.example.org", FeedState(endReached = true), ShellActions(onAddChannel = { add = true }))
            }
        }
        compose.onNodeWithTag("strip-all").assertExists()
        compose.onNodeWithTag("strip-add").performClick()
        assertEquals(true, add)
    }

    @Test fun anEmptyFeedOffersTheSearch() {
        var searches = 0
        compose.setContent {
            MaterialiousTheme(dynamic = false) { FeedContent(FeedState(endReached = true), emptyList(), {}, {}, VideoActions({}, {}), onSearch = { searches++ }) }
        }
        compose.onNodeWithText("Search").performClick()
        assertEquals(1, searches)
    }
}
