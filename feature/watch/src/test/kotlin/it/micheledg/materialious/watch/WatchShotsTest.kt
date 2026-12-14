package it.micheledg.materialious.watch

import androidx.compose.runtime.Composable
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.paging.PagingData
import androidx.paging.compose.collectAsLazyPagingItems
import it.micheledg.materialious.data.CommentSort
import it.micheledg.materialious.data.Fixtures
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

@Composable
private fun Screen(state: WatchState, sheet: Boolean = false, description: Boolean = false, liked: Boolean? = null, comments: List<it.micheledg.materialious.data.Comment> = Fixtures.comments) {
    WatchContent(
        state = state,
        related = flowOf(PagingData.from(Fixtures.video.recommendedVideos)).collectAsLazyPagingItems(),
        comments = flowOf(PagingData.from(comments)).collectAsLazyPagingItems(),
        commentSort = CommentSort.Top, commentCount = 9792, instance = "https://yt.example",
        actions = VideoActions({}, {}, {}, likes = liked?.let { on -> it.micheledg.materialious.ui.VideoLikes(kotlinx.coroutines.flow.MutableStateFlow(if (on) setOf(Fixtures.video.videoId) else emptySet())) {} }), onSubscribe = {}, onRetry = {}, onCommentSort = {}, commentsOpen = sheet, descriptionOpen = description,
    )
}

private fun loaded(subscribed: Boolean?) = WatchState.Loaded(Fixtures.video, subscribed)

private fun ComposeContentTestRule.details(d: String) = shootAllLooks(d, "details") { Screen(loaded(false)) }
private fun ComposeContentTestRule.likedShot(d: String, on: Boolean) = shootAllLooks(d, if (on) "details-liked" else "details-like") { Screen(loaded(false), liked = on) }
private fun ComposeContentTestRule.subscribed(d: String) = shootAllLooks(d, "details-subscribed") { Screen(loaded(true)) }
private fun ComposeContentTestRule.comments(d: String) = shootAllLooks(d, "comments") { Screen(loaded(false), sheet = true) }
private val badged = listOf(
    it.micheledg.materialious.data.Comment("a", "Creator", authorIsChannelOwner = true, content = "Thanks for watching, links are in the description.", likeCount = 1200, publishedText = "2 days ago", isPinned = true),
    it.micheledg.materialious.data.Comment("b", "Viewer", content = "Chapter two made it click for me. Great pacing.", likeCount = 48, publishedText = "1 day ago", creatorHeart = it.micheledg.materialious.data.CreatorHeart("", "Creator"), replies = it.micheledg.materialious.data.CommentReplies(3, "t")),
    it.micheledg.materialious.data.Comment("c", "Someone", content = "Plain comment.", publishedText = "5 hours ago", isEdited = true),
)
private fun ComposeContentTestRule.commentBadges(d: String) = shootAllLooks(d, "comments-badges") { Screen(loaded(false), sheet = true, comments = badged) }
private fun chaptered(subscribed: Boolean?) = WatchState.Loaded(
    Fixtures.video.copy(description = "Chapters below.\n0:00 Intro\n1:30 Setting up the scene\n5:10 Modelling\n9:00 Render and wrap up\n\nThanks for watching."), subscribed,
)

private fun ComposeContentTestRule.description(d: String) = shootAllLooks(d, "description") { Screen(chaptered(false), description = true) }
private fun ComposeContentTestRule.failed(d: String) = shootAllLooks(d, "error") { Screen(WatchState.Failed(java.io.IOException())) }

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w400dp-h800dp-xxhdpi")
class PhoneWatchShots {
    @get:Rule val rule = createComposeRule()
    @Before fun images() = installFakeImages()
    @Test fun details() = rule.details("phone")
    @Test fun subscribed() = rule.subscribed("phone")
    @Test fun liked() = rule.likedShot("phone", true)
    @Test fun notLiked() = rule.likedShot("phone", false)
    @Test fun comments() = rule.comments("phone")
    @Test fun description() = rule.description("phone")
    @Test fun commentBadges() = rule.commentBadges("phone")
    @Test fun error() = rule.failed("phone")
}

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w900dp-h1200dp-xxhdpi")
class TabletWatchShots {
    @get:Rule val rule = createComposeRule()
    @Before fun images() = installFakeImages()
    @Test fun details() = rule.details("tablet")
}
