package it.micheledg.materialious.channel

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.paging.PagingData
import androidx.paging.compose.collectAsLazyPagingItems
import it.micheledg.materialious.data.ChannelSort
import it.micheledg.materialious.data.ChannelTab
import it.micheledg.materialious.data.Fixtures
import it.micheledg.materialious.ui.VideoActions
import it.micheledg.materialious.ui.shots.installFakeImages
import kotlinx.coroutines.flow.flowOf
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w400dp-h800dp-xxhdpi")
class UnsubscribeTest {
    @get:Rule val rule = createComposeRule()
    @Before fun images() = installFakeImages()

    private var toggles = 0

    private fun show(subscribed: Boolean) = rule.setContent {
        ChannelContent(
            header = ChannelHeader.Loaded(Fixtures.channel, subscribed), tab = ChannelTab.Videos, sort = ChannelSort.Newest,
            videos = flowOf(PagingData.from(Fixtures.channelVideos)).collectAsLazyPagingItems(),
            playlists = flowOf(PagingData.from(emptyList<it.micheledg.materialious.data.PlaylistItem>())).collectAsLazyPagingItems(),
            instance = "https://yt.example", actions = ChannelActions(VideoActions({}, {}, {}), {}),
            onTab = {}, onSort = {}, onToggleSubscribe = { toggles++ }, onRetry = {},
        )
    }

    @Test fun unsubscribingAsksFirstAndCancelKeepsTheSubscription() {
        show(subscribed = true)
        rule.onNodeWithText("Subscribed").performClick()
        assertEquals(0, toggles)
        rule.onNodeWithText("Cancel").performClick()
        assertEquals(0, toggles)
    }

    @Test fun confirmingUnsubscribes() {
        show(subscribed = true)
        rule.onNodeWithText("Subscribed").performClick()
        rule.onNodeWithText("Unsubscribe").performClick()
        assertEquals(1, toggles)
    }

    @Test fun subscribingNeedsNoQuestion() {
        show(subscribed = false)
        rule.onNodeWithText("Subscribe").performClick()
        assertEquals(1, toggles)
    }
}
