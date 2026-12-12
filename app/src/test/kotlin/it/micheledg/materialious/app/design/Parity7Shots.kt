package it.micheledg.materialious.app.design

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.paging.PagingData
import androidx.paging.compose.collectAsLazyPagingItems
import androidx.test.core.app.ApplicationProvider
import it.micheledg.materialious.app.ui.ShellActions
import it.micheledg.materialious.app.ui.ShortsScreen
import it.micheledg.materialious.app.ui.Tab
import it.micheledg.materialious.app.ui.TabScreen
import it.micheledg.materialious.app.ui.TabSuite
import it.micheledg.materialious.app.ui.toItem
import it.micheledg.materialious.data.CommentSort
import it.micheledg.materialious.data.Fixtures
import it.micheledg.materialious.player.ui.PlayerSheet
import it.micheledg.materialious.player.ui.SheetDock
import it.micheledg.materialious.player.ui.rememberPlayerSheetState
import it.micheledg.materialious.player.ui.rememberSidePane
import it.micheledg.materialious.ui.VideoActions
import it.micheledg.materialious.ui.VideoCardModel
import it.micheledg.materialious.watch.WatchContent
import it.micheledg.materialious.watch.WatchState
import kotlinx.coroutines.flow.flowOf
import org.junit.Before
import org.junit.Rule
import org.junit.runner.RunWith
import org.junit.Test
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

const val TABLET_LANDSCAPE = "w1280dp-h800dp-xhdpi"
const val TABLET_PORTRAIT = "w800dp-h1280dp-xhdpi"

/** The watch page as the app builds it: the player sheet open, the details of the video in its `below` slot. */
@Composable
private fun WatchPage() {
    val sheet = rememberPlayerSheetState()
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val density = LocalDensity.current
        val w = with(density) { maxWidth.toPx() }
        val h = with(density) { maxHeight.toPx() }
        PlayerSheet(
            state = sheet, dock = SheetDock(0f, w, h), videoAspect = 16f / 9, full = false, onClose = {}, sidePane = rememberSidePane(),
            miniBar = {},
            below = {
                WatchContent(
                    state = WatchState.Loaded(Fixtures.video, false),
                    related = flowOf(PagingData.from(Fixtures.video.recommendedVideos)).collectAsLazyPagingItems(),
                    comments = flowOf(PagingData.from(Fixtures.comments)).collectAsLazyPagingItems(),
                    commentSort = CommentSort.Top, commentCount = 9792, instance = "https://yt.example",
                    actions = VideoActions({}, {}, {}), onSubscribe = {}, onRetry = {}, onCommentSort = {},
                    modifier = Modifier.weight(1f),
                )
            },
        ) {
            // A surface view draws nothing on the JVM: a gradient stands for the picture.
            Box(Modifier.fillMaxSize().background(Brush.linearGradient(listOf(Color(0xFF1B3A63), Color(0xFFE08A3C)))))
        }
    }
}

/** The tablet cases of the parity-7 audit: the watch page in both directions, the feed with the rail, Shorts. */
abstract class Parity7Suite(private val device: String) {
    @get:Rule val compose = createComposeRule()

    @Before fun images() = Samples.fakeImages(ApplicationProvider.getApplicationContext<Context>())

    private fun shot(name: String, content: @Composable () -> Unit) = compose.designShot(device, "parity7", name, screen = false, content = content)

    @Test fun watch() = shot("watch") { WatchPage() }

    @Test fun feed() = shot("feed") {
        TabSuite(Tab.Home, onSelect = {}) {
            TabScreen(Tab.Home, Samples.alice, Samples.profiles, Samples.settings, Samples.feed, ShellActions())
        }
    }

    @Test fun shorts() = shot("shorts") {
        val shorts = Samples.videos.take(3).map { VideoCardModel.from(it.toItem(false), "https://yt.example.org") }
        TabSuite(Tab.Shorts, onSelect = {}) {
            ShortsScreen(shorts, VideoActions({}, {}, onAddToPlaylist = {}), {}, { _, m -> Box(m.background(Color(0xFF305F9E))) })
        }
    }
}

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = TABLET_LANDSCAPE)
class TabletLandscapeParity7 : Parity7Suite("tablet-landscape")

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = TABLET_PORTRAIT)
class TabletPortraitParity7 : Parity7Suite("tablet-portrait")
