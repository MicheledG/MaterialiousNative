package it.micheledg.materialious.watch

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performFirstLinkClick
import androidx.compose.ui.test.performScrollToIndex
import androidx.paging.PagingData
import androidx.paging.compose.collectAsLazyPagingItems
import it.micheledg.materialious.data.Comment
import it.micheledg.materialious.data.CommentReplies
import it.micheledg.materialious.data.CommentSort
import kotlinx.coroutines.flow.flowOf
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w400dp-h800dp")
class RepliesTest {
    @get:Rule val rule = createComposeRule()

    private val comments = (0 until 60).map { Comment("c$it", "Author $it", content = "Comment number $it", replies = CommentReplies(1, "more")) }
    private val replies = listOf(Comment("r1", "Replier", content = "3:45 is the good part"))
    private val seeks = mutableListOf<Long>()

    @Test fun comingBackFromRepliesKeepsThePlaceAndTheirTimesSeek() {
        val top = flowOf(PagingData.from(comments))
        rule.setContent {
            MaterialTheme {
                CommentsPanel(
                    top.collectAsLazyPagingItems(), CommentSort.Top, 60, onSort = {}, repliesOf = { flowOf(PagingData.from(replies)) },
                    onSeek = { seeks += it }, title = false, fill = true,
                )
            }
        }
        rule.onNode(hasScrollToIndexAction()).performScrollToIndex(40)
        rule.onNodeWithText("Comment number 40").performClick()
        rule.onNodeWithText("3:45 is the good part").performFirstLinkClick()
        assertEquals(listOf(225_000L), seeks)
        rule.onNodeWithContentDescription("Back").performClick()
        rule.onNodeWithText("Comment number 40").assertIsDisplayed()
    }
}
