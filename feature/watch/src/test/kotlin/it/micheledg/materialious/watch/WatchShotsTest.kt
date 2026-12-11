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
private fun Screen(state: WatchState, sheet: Boolean = false, description: Boolean = false) {
    WatchContent(
        state = state,
        related = flowOf(PagingData.from(Fixtures.video.recommendedVideos)).collectAsLazyPagingItems(),
        comments = flowOf(PagingData.from(Fixtures.comments)).collectAsLazyPagingItems(),
        commentSort = CommentSort.Top, commentCount = 9792, instance = "https://yt.example",
        actions = VideoActions({}, {}, {}), onSubscribe = {}, onRetry = {}, onCommentSort = {}, commentsOpen = sheet, descriptionOpen = description,
    )
}

private fun loaded(subscribed: Boolean?) = WatchState.Loaded(Fixtures.video, subscribed)

private fun ComposeContentTestRule.details(d: String) = shootAllLooks(d, "details") { Screen(loaded(false)) }
private fun ComposeContentTestRule.subscribed(d: String) = shootAllLooks(d, "details-subscribed") { Screen(loaded(true)) }
private fun ComposeContentTestRule.comments(d: String) = shootAllLooks(d, "comments") { Screen(loaded(false), sheet = true) }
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
    @Test fun comments() = rule.comments("phone")
    @Test fun description() = rule.description("phone")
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
