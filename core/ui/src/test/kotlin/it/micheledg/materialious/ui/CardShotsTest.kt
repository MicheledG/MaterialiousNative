package it.micheledg.materialious.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import it.micheledg.materialious.data.Fixtures
import it.micheledg.materialious.data.SearchItem
import it.micheledg.materialious.ui.shots.installFakeImages
import it.micheledg.materialious.ui.shots.shootAllLooks
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The shared video row and card, the channel and playlist rows, on a phone. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w400dp-h800dp-xxhdpi")
class CardShotsTest {
    @get:Rule val rule = createComposeRule()

    @Before fun images() = installFakeImages()

    private val instance = "https://yt.example"
    private val actions = VideoActions(onOpen = {}, onOpenChannel = {}, onAddToPlaylist = {})
    private val videos = Fixtures.searchAll.filterIsInstance<SearchItem.Video>().map { VideoCardModel.from(it.video, instance) }

    @Test fun videoRows() = rule.shootAllLooks("phone", "video-rows") {
        Column { videos.take(4).forEach { VideoListItem(it, actions) } }
    }

    @Test fun videoCard() = rule.shootAllLooks("phone", "video-card") {
        Column(Modifier.padding(16.dp)) {
            VideoCard(videos.first(), actions)
            VideoCard(videos.first().copy(live = true, duration = null, published = "", title = "A live stream"), actions, Modifier.padding(top = 16.dp))
        }
    }

    @Test fun channelAndPlaylistRows() = rule.shootAllLooks("phone", "channel-playlist-rows") {
        val channel = Fixtures.searchChannels.filterIsInstance<SearchItem.Channel>().first().channel
        val list = Fixtures.searchPlaylists.filterIsInstance<SearchItem.Playlist>().first().playlist
        Column {
            ChannelListItem(channel.author, null, channel.subCount, {}, handle = channel.channelHandle)
            PlaylistListItem(PlaylistRowModel.from(list, instance), {})
        }
    }
}
