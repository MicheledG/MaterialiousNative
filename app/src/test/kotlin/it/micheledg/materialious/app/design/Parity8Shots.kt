package it.micheledg.materialious.app.design

import it.micheledg.materialious.ui.VideoLikes
import kotlinx.coroutines.flow.MutableStateFlow
import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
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
import it.micheledg.materialious.player.ui.ShortProgressLine
import it.micheledg.materialious.player.ui.rememberColumnPane
import it.micheledg.materialious.player.ui.rememberPlayerSheetState
import it.micheledg.materialious.player.ui.rememberSidePane
import it.micheledg.materialious.ui.VideoActions
import it.micheledg.materialious.ui.VideoCardModel
import it.micheledg.materialious.ui.VideoOptionsSheet
import it.micheledg.materialious.watch.CommentsPanel
import it.micheledg.materialious.watch.WatchContent
import it.micheledg.materialious.watch.WatchState
import kotlinx.coroutines.flow.flowOf
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The watch page as the app builds it, on whatever window it gets: one column, columns under the video, or the side pane. */
@Composable
private fun WatchPage(commentsTab: Boolean) {
    val sheet = rememberPlayerSheetState()
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val density = LocalDensity.current
        val w = with(density) { maxWidth.toPx() }
        val h = with(density) { maxHeight.toPx() }
        PlayerSheet(
            state = sheet, dock = SheetDock(0f, w, h), videoAspect = 16f / 9, full = false, onClose = {},
            sidePane = rememberSidePane(), columns = rememberColumnPane(),
            miniBar = {},
            below = {
                WatchContent(
                    state = WatchState.Loaded(Fixtures.video, false),
                    related = flowOf(PagingData.from(Fixtures.video.recommendedVideos)).collectAsLazyPagingItems(),
                    comments = flowOf(PagingData.from(Fixtures.comments)).collectAsLazyPagingItems(),
                    commentSort = CommentSort.Top, commentCount = 9792, instance = "https://yt.example",
                    actions = VideoActions({}, {}, {}), onSubscribe = {}, onRetry = {}, onCommentSort = {},
                    modifier = Modifier.weight(1f), commentsTab = commentsTab,
                )
            },
        ) {
            Box(Modifier.fillMaxSize().background(Brush.linearGradient(listOf(Color(0xFF1B3A63), Color(0xFFE08A3C)))))
        }
    }
}

/** The comments sheet of Shorts, as the app draws it, over fixture comments. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun FixtureComments(dismiss: () -> Unit) {
    ModalBottomSheet(onDismissRequest = dismiss) {
        CommentsPanel(
            flowOf(PagingData.from(Fixtures.comments)).collectAsLazyPagingItems(), CommentSort.Top, 9792, {}, { flowOf(PagingData.empty()) }, null,
            title = true, fill = false,
        )
    }
}

private val THREE_LOOKS = listOf(ShotVariant.Light, ShotVariant.Dark, ShotVariant.Font20)

/** The parity-8 cases: the two-column watch page, the feed grid, the options menu, Shorts with its line, comments and mute. */
abstract class Parity8Suite(private val device: String) {
    @get:Rule val compose = createComposeRule()

    @Before fun images() = Samples.fakeImages(ApplicationProvider.getApplicationContext<Context>())

    private fun shot(name: String, screen: Boolean = false, content: @Composable () -> Unit) =
        compose.designShot(device, "parity8", name, THREE_LOOKS, screen = screen, content = content)

    private val shorts get() = Samples.videos.take(3).map { VideoCardModel.from(it.toItem(false), "https://yt.example.org") }

    private val picture: @Composable (String, Modifier) -> Unit = { _, m ->
        Box(m.background(Color(0xFF305F9E))) { ShortProgressLine(0.4f, Modifier.align(Alignment.BottomCenter)) }
    }

    @Test fun watch() = shot("watch") { WatchPage(commentsTab = false) }

    @Test fun watchComments() = shot("watch-comments") { WatchPage(commentsTab = true) }

    @Test fun feed() = shot("feed") {
        TabSuite(Tab.Home, onSelect = {}) {
            TabScreen(Tab.Home, Samples.alice, Samples.profiles, Samples.settings, Samples.feed, ShellActions())
        }
    }

    @Test fun options() = shot("options", screen = true) {
        VideoOptionsSheet(
            VideoCardModel.from(Samples.videos.first().toItem(false), "https://yt.example.org"),
            VideoActions({}, {}, onAddToPlaylist = {}, onSaveToWatchLater = {}), onDismiss = {},
        )
    }

    @Test fun shorts() = shot("shorts") {
        TabSuite(Tab.Shorts, onSelect = {}) {
            ShortsScreen(shorts, VideoActions({}, {}, onAddToPlaylist = {}), {}, picture, likes = VideoLikes(MutableStateFlow(emptySet())) {}, comments = { _, d -> FixtureComments(d) })
        }
    }

    @Test fun shortsMuted() = shot("shorts-muted") {
        TabSuite(Tab.Shorts, onSelect = {}) {
            ShortsScreen(shorts, VideoActions({}, {}, onAddToPlaylist = {}), {}, picture, muted = true, likes = VideoLikes(MutableStateFlow(setOf(shorts.first().videoId))) {}, comments = { _, d -> FixtureComments(d) })
        }
    }

    @Test fun shortsComments() = shot("shorts-comments", screen = true) {
        TabSuite(Tab.Shorts, onSelect = {}) {
            ShortsScreen(shorts, VideoActions({}, {}, onAddToPlaylist = {}), {}, picture, likes = VideoLikes(MutableStateFlow(emptySet())) {}, comments = { _, d -> FixtureComments(d) }, commentsOpen = true)
        }
    }
}

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = PHONE)
class PhoneParity8 : Parity8Suite("phone")

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = TABLET_PORTRAIT)
class TabletPortraitParity8 : Parity8Suite("tablet-portrait")

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = TABLET_LANDSCAPE)
class TabletLandscapeParity8 : Parity8Suite("tablet-landscape")
