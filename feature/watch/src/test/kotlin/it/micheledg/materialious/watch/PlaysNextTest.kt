package it.micheledg.materialious.watch

import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.paging.PagingData
import androidx.paging.compose.collectAsLazyPagingItems
import it.micheledg.materialious.data.CommentSort
import it.micheledg.materialious.ui.VideoActions
import it.micheledg.materialious.data.Fixtures
import kotlinx.coroutines.flow.flowOf
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w400dp-h800dp-xxhdpi")
class PlaysNextTest {
    @get:Rule val rule = createComposeRule()

    private fun show(next: PlaysNext?) = rule.setContent {
        WatchContent(
            state = WatchState.Loaded(Fixtures.video, subscribed = true),
            related = flowOf(PagingData.from(Fixtures.video.recommendedVideos)).collectAsLazyPagingItems(),
            comments = flowOf(PagingData.from(Fixtures.comments)).collectAsLazyPagingItems(),
            commentSort = CommentSort.Top, commentCount = 1, instance = "https://yt.example",
            actions = VideoActions({}, {}, {}), onSubscribe = {}, onRetry = {}, onCommentSort = {}, playsNext = next,
        )
    }

    private fun scrollTo(text: String) = rule.onAllNodes(hasScrollToNodeAction()).onFirst().performScrollToNode(hasText(text))

    @Test fun thePlaylistsNextVideoIsNamedAndOpensTheQueue() {
        var opened = 0
        show(PlaysNext("Second of the list", "Trips · 2/9") { opened++ })
        scrollTo("Second of the list")
        rule.onNodeWithText("Trips · 2/9", useUnmergedTree = true).assertExists()
        rule.onNodeWithText("Second of the list").performClick()
        assertEquals(1, opened)
        scrollTo("Suggested")
    }

    @Test fun withoutAQueueTheSuggestionsAreUpNext() {
        show(null)
        scrollTo("Up next")
        rule.onNodeWithText("Suggested").assertDoesNotExist()
    }
}
