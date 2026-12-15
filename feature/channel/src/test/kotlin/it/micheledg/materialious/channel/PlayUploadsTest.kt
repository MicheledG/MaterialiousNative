package it.micheledg.materialious.channel

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.paging.PagingData
import androidx.paging.compose.collectAsLazyPagingItems
import it.micheledg.materialious.data.ChannelSort
import it.micheledg.materialious.data.ChannelTab
import it.micheledg.materialious.data.Fixtures
import it.micheledg.materialious.ui.VideoActions
import kotlinx.coroutines.flow.flowOf
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w400dp-h800dp-xxhdpi")
class PlayUploadsTest {
    @get:Rule val rule = createComposeRule()

    private fun show(tab: ChannelTab, play: ((String, Boolean) -> Unit)?) = rule.setContent {
        ChannelContent(
            header = ChannelHeader.Loaded(Fixtures.channel, false), tab = tab, sort = ChannelSort.Newest,
            videos = flowOf(PagingData.from(Fixtures.channelVideos)).collectAsLazyPagingItems(),
            playlists = flowOf(PagingData.from(Fixtures.channelPlaylists)).collectAsLazyPagingItems(),
            instance = "https://yt.example",
            actions = ChannelActions(VideoActions(onOpen = {}, onOpenChannel = {}, onAddToPlaylist = {}), onOpenPlaylist = {}, onPlayUploads = play),
            onTab = {}, onSort = {}, onToggleSubscribe = {}, onRetry = {},
        )
    }

    @Test fun `the Videos tab plays the uploads in order or shuffled`() {
        val went = mutableListOf<Pair<String, Boolean>>()
        show(ChannelTab.Videos) { id, shuffle -> went += id to shuffle }
        rule.onNodeWithTag("channel-play").performClick()
        rule.onNodeWithTag("channel-shuffle").performClick()
        assertEquals(listOf(Fixtures.channel.authorId to false, Fixtures.channel.authorId to true), went)
    }

    @Test fun `no buttons without a way to play or on another tab`() {
        show(ChannelTab.Videos, null)
        rule.onNodeWithTag("channel-play").assertDoesNotExist()
    }

    @Test fun `Shorts has no play buttons`() {
        show(ChannelTab.Shorts) { _, _ -> }
        rule.onNodeWithTag("channel-play").assertDoesNotExist()
    }
}
