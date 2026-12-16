package it.micheledg.materialious.channel

import androidx.compose.runtime.Composable
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.paging.PagingData
import androidx.paging.compose.collectAsLazyPagingItems
import it.micheledg.materialious.data.ChannelSort
import it.micheledg.materialious.data.ChannelTab
import it.micheledg.materialious.data.Fixtures
import it.micheledg.materialious.data.PlaylistItem
import it.micheledg.materialious.data.VideoItem
import it.micheledg.materialious.ui.VideoActions
import it.micheledg.materialious.ui.shots.installFakeImages
import it.micheledg.materialious.ui.shots.shootAllLooks
import kotlinx.coroutines.flow.flowOf
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

private val actions = ChannelActions(VideoActions(onOpen = {}, onOpenChannel = {}, onAddToPlaylist = {}), onOpenPlaylist = {}, onPlayUploads = { _, _, _ -> })

@Composable
private fun Screen(header: ChannelHeader, tab: ChannelTab, videos: List<VideoItem> = emptyList(), playlists: List<PlaylistItem> = emptyList(), sort: ChannelSort = ChannelSort.Newest) {
    ChannelContent(
        header = header, tab = tab, sort = sort,
        videos = flowOf(PagingData.from(videos)).collectAsLazyPagingItems(),
        playlists = flowOf(PagingData.from(playlists)).collectAsLazyPagingItems(),
        instance = "https://yt.example", actions = actions, onTab = {}, onSort = {}, onToggleSubscribe = {}, onRetry = {},
    )
}

private fun loaded(subscribed: Boolean?) = ChannelHeader.Loaded(Fixtures.channel, subscribed)

private fun ComposeContentTestRule.all(d: String) {
    shootAllLooks(d, "videos") { Screen(loaded(false), ChannelTab.Videos, videos = Fixtures.channelVideos) }
}

private fun ComposeContentTestRule.subscribed(d: String) {
    shootAllLooks(d, "videos-subscribed") { Screen(loaded(true), ChannelTab.Videos, videos = Fixtures.channelVideos, sort = ChannelSort.Popular) }
}

private fun ComposeContentTestRule.shorts(d: String) {
    shootAllLooks(d, "shorts") { Screen(loaded(false), ChannelTab.Shorts, videos = Fixtures.channelShorts) }
}

private fun ComposeContentTestRule.playlists(d: String) {
    shootAllLooks(d, "playlists") { Screen(loaded(false), ChannelTab.Playlists, playlists = Fixtures.channelPlaylists) }
}

private fun ComposeContentTestRule.about(d: String) {
    shootAllLooks(d, "about") { Screen(loaded(null), ChannelTab.About) }
}

private fun ComposeContentTestRule.failed(d: String) {
    shootAllLooks(d, "error") { Screen(ChannelHeader.Failed(java.io.IOException()), ChannelTab.Videos) }
}

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w400dp-h800dp-xxhdpi")
class PhoneChannelShots {
    @get:Rule val rule = createComposeRule()
    @Before fun images() = installFakeImages()
    @Test fun videos() = rule.all("phone")
    @Test fun videosSubscribed() = rule.subscribed("phone")
    @Test fun shorts() = rule.shorts("phone")
    @Test fun playlists() = rule.playlists("phone")
    @Test fun about() = rule.about("phone")
    @Test fun error() = rule.failed("phone")
}

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w900dp-h1200dp-xxhdpi")
class TabletChannelShots {
    @get:Rule val rule = createComposeRule()
    @Before fun images() = installFakeImages()
    @Test fun videos() = rule.all("tablet")
    @Test fun playlists() = rule.playlists("tablet")
    @Test fun about() = rule.about("tablet")
}
