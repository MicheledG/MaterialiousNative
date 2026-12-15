package it.micheledg.materialious.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import it.micheledg.materialious.data.DataSettings
import it.micheledg.materialious.data.FakeAccountApi
import it.micheledg.materialious.data.Fixtures
import it.micheledg.materialious.data.HistoryRepository
import it.micheledg.materialious.data.WatchProgress
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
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

    /** The red bar comes from the profile's history on any list, not only History: rows and a card, watched a quarter, half and nearly all of the way. */
    @Test fun watchedBars() = rule.shootAllLooks("phone", "watched-bars") {
        val watch = remember {
            WatchProgress(HistoryRepository(FakeAccountApi(), DataSettings()), CoroutineScope(Dispatchers.Unconfined)).also { w ->
                w.record(videos[0].videoId, 25, 100); w.record(videos[1].videoId, 50, 100); w.record(videos[2].videoId, 97, 100)
            }
        }
        CompositionLocalProvider(LocalWatchProgress provides watch) {
            Column {
                videos.take(3).forEach { VideoListItem(it, actions) }
                VideoCard(videos[1], actions, Modifier.padding(16.dp))
            }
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
