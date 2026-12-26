package it.micheledg.materialious.watch

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.paging.PagingData
import androidx.paging.compose.collectAsLazyPagingItems
import it.micheledg.materialious.data.CommentSort
import it.micheledg.materialious.data.Fixtures
import it.micheledg.materialious.player.ui.LocalWatchPane
import it.micheledg.materialious.player.ui.WatchPane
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

/** The watch page in two columns: the comments sit in the side column next to Up next, not behind a teaser and a sheet. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w800dp-h1280dp-xhdpi")
class WatchColumnsTest {
    @get:Rule val rule = createComposeRule()
    @Before fun images() = installFakeImages()

    private val sorts = mutableListOf<CommentSort>()
    private val seeks = mutableListOf<Long>()

    private fun show(pane: WatchPane?) {
        rule.setContent {
            MaterialTheme {
                CompositionLocalProvider(LocalWatchPane provides pane) {
                    Box(Modifier.fillMaxSize()) {
                        WatchContent(
                            state = WatchState.Loaded(Fixtures.video, false),
                            related = flowOf(PagingData.from(Fixtures.video.recommendedVideos)).collectAsLazyPagingItems(),
                            comments = flowOf(PagingData.from(Fixtures.comments)).collectAsLazyPagingItems(),
                            commentSort = CommentSort.Top, commentCount = 9792, instance = "https://yt.example",
                            actions = VideoActions({}, {}, {}), onSubscribe = {}, onRetry = {}, onCommentSort = { sorts += it }, onSeek = { seeks += it },
                        )
                    }
                }
            }
        }
    }

    private val first get() = Fixtures.comments.first().content.take(20)

    @Test fun `in one column the comments stay a teaser that opens a sheet`() {
        show(null)
        rule.onNodeWithText("Comments · 9.7K").assertExists()
        rule.onNodeWithText("Up next").assertExists()
    }

    @Test fun `in two columns Up next and Comments are tabs, Up next first, and the teaser is gone`() {
        show(WatchPane(360.dp, 0.dp, beside = false))
        rule.onNodeWithText("Up next").assertIsSelected()
        rule.onNodeWithText("Comments").assertExists()
        rule.onAllNodesWithText("Comments · 9.7K").assertCountEquals(0)
        rule.onNodeWithText(Fixtures.video.recommendedVideos.first().title).assertExists()
    }

    @Test fun `the Comments tab lists the comments in place and the sort chips report`() {
        show(WatchPane(360.dp, 0.dp, beside = false))
        rule.onNodeWithText("Comments").performClick()
        rule.onNodeWithText("Comments").assertIsSelected()
        rule.onNodeWithText(first, substring = true).assertExists()
        rule.onNodeWithText("Newest").performClick()
        assertEquals(listOf(CommentSort.New), sorts)
        rule.onNodeWithText("Up next").performClick()
        rule.onNodeWithText(Fixtures.video.recommendedVideos.first().title).assertExists()
    }

    @Test fun `the side column of a wide window has the same tabs`() {
        show(WatchPane(400.dp, 300.dp, beside = true))
        rule.onNodeWithText("Up next").assertIsSelected()
        rule.onNodeWithText("Comments").performClick()
        rule.onNodeWithText(first, substring = true).assertExists()
    }
}
