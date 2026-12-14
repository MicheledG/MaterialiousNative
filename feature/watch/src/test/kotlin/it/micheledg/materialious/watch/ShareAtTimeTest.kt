package it.micheledg.materialious.watch

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.paging.PagingData
import androidx.paging.compose.collectAsLazyPagingItems
import it.micheledg.materialious.data.CommentSort
import it.micheledg.materialious.data.Fixtures
import it.micheledg.materialious.ui.LocalPlaybackPosition
import it.micheledg.materialious.ui.PlaybackPosition
import it.micheledg.materialious.ui.VideoActions
import it.micheledg.materialious.ui.shots.installFakeImages
import kotlinx.coroutines.flow.flowOf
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
class ShareAtTimeTest {
    @get:Rule val rule = createComposeRule()
    @Before fun images() = installFakeImages()

    private fun show(position: PlaybackPosition?) = rule.setContent {
        CompositionLocalProvider(LocalPlaybackPosition provides position) {
            WatchContent(
                state = WatchState.Loaded(Fixtures.video, subscribed = false),
                related = flowOf(PagingData.from(Fixtures.video.recommendedVideos)).collectAsLazyPagingItems(),
                comments = flowOf(PagingData.from(Fixtures.comments)).collectAsLazyPagingItems(),
                commentSort = CommentSort.Top, commentCount = 1, instance = "https://yt.example",
                actions = VideoActions({}, {}, {}), onSubscribe = {}, onRetry = {}, onCommentSort = {},
            )
        }
    }

    @Test fun sharingAfterTheStartOffersToStartWhereTheVideoIs() {
        show(PlaybackPosition().also { it.videoId = Fixtures.video.videoId; it.positionMs = 83_000 })
        rule.onNodeWithText("Share").performClick()
        rule.onNodeWithText("Start at 1:23").assertExists()
    }

    @Test fun anotherVideosPositionIsNotOffered() {
        show(PlaybackPosition().also { it.videoId = "other"; it.positionMs = 83_000 })
        rule.onNodeWithText("Share").performClick()
        rule.onNodeWithText("Start at 1:23").assertDoesNotExist()
    }
}
