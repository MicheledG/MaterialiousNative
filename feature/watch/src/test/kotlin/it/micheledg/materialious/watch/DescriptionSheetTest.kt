package it.micheledg.materialious.watch

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.paging.PagingData
import androidx.paging.compose.collectAsLazyPagingItems
import it.micheledg.materialious.data.Comment
import it.micheledg.materialious.data.CommentReplies
import it.micheledg.materialious.data.CommentSort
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
class DescriptionSheetTest {
    @get:Rule val rule = createComposeRule()
    @Before fun images() = installFakeImages()

    private val chaptered = Fixtures.video.copy(
        description = "Intro text.\n0:00 Opening\n1:30 Setting up\n5:10 Modelling\n9:00 Wrap up\n\nThanks for watching.",
        lengthSeconds = 700,
    )

    private fun show(details: it.micheledg.materialious.data.VideoDetails, comments: List<Comment> = Fixtures.comments, seek: ((Long) -> Unit)? = null,
                     replies: (Comment) -> kotlinx.coroutines.flow.Flow<PagingData<Comment>> = { flowOf(PagingData.empty()) }) = rule.setContent {
        WatchContent(
            state = WatchState.Loaded(details, subscribed = false),
            related = flowOf(PagingData.from(details.recommendedVideos)).collectAsLazyPagingItems(),
            comments = flowOf(PagingData.from(comments)).collectAsLazyPagingItems(),
            commentSort = CommentSort.Top, commentCount = 12, instance = "https://yt.example",
            actions = VideoActions({}, {}, {}), onSubscribe = {}, onRetry = {}, onCommentSort = {}, repliesOf = replies, onSeek = seek,
        )
    }

    @Test fun theTitleBlockOpensTheDescriptionWithItsChapters() {
        var sought: Long? = null
        show(chaptered, seek = { sought = it })
        rule.onNodeWithText("Chapters · 4").assertExists()
        rule.onNodeWithText("Thanks for watching.", substring = true).assertDoesNotExist()
        rule.onNodeWithText("…more", substring = true).performClick()
        rule.onNodeWithText("Thanks for watching.", substring = true).assertExists()
        rule.onNodeWithText("Modelling").performClick()
        assertEquals(310_000L, sought)
    }

    @Test fun aDescriptionWithoutChaptersShowsNoChapterRow() {
        show(Fixtures.video.copy(description = "Just words."))
        rule.onNodeWithText("Chapters", substring = true).assertDoesNotExist()
        rule.onNodeWithText("…more", substring = true).performClick()
        rule.onNodeWithText("Just words.").assertExists()
    }

    @Test fun aCommentWithRepliesOpensThemAndBackReturns() {
        val parent = Comment(commentId = "p", author = "Asker", content = "Parent comment text", replies = CommentReplies(2, "tok"))
        val reply = Comment(commentId = "r", author = "Answerer", content = "A reply text")
        show(Fixtures.video, comments = listOf(parent), replies = { c -> flowOf(PagingData.from(if (c.commentId == "p") listOf(reply) else emptyList())) })
        rule.onNodeWithText("Comments · 12").performClick()
        // The teaser under the player repeats the first comment; the row in the sheet is the last match.
        rule.onAllNodesWithText("Parent comment text").onLast().performClick()
        rule.onNodeWithText("A reply text").assertExists()
        rule.onNodeWithText("Replies").assertExists()
    }
}
