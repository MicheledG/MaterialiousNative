package it.micheledg.materialious.watch

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.paging.PagingData
import androidx.paging.compose.collectAsLazyPagingItems
import it.micheledg.materialious.data.CommentSort
import it.micheledg.materialious.data.Fixtures
import it.micheledg.materialious.ui.Bell
import it.micheledg.materialious.ui.ChannelBell
import it.micheledg.materialious.ui.LocalChannelBell
import it.micheledg.materialious.ui.VideoActions
import it.micheledg.materialious.ui.shots.a11yProblems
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
class SubscriptionBellTest {
    @get:Rule val rule = createComposeRule()
    @Before fun images() = installFakeImages()

    private val set = mutableListOf<Pair<String, Bell>>()

    private fun show(bell: ChannelBell?, unsubscribed: () -> Unit = {}) = rule.setContent {
        CompositionLocalProvider(LocalChannelBell provides bell) {
            WatchContent(
                state = WatchState.Loaded(Fixtures.video, subscribed = true),
                related = flowOf(PagingData.from(Fixtures.video.recommendedVideos)).collectAsLazyPagingItems(),
                comments = flowOf(PagingData.from(Fixtures.comments)).collectAsLazyPagingItems(),
                commentSort = CommentSort.Top, commentCount = 1, instance = "https://yt.example",
                actions = VideoActions({}, {}, {}), onSubscribe = unsubscribed, onRetry = {}, onCommentSort = {},
            )
        }
    }

    @Test fun theSubscribedButtonOffersAllPersonalizedAndNone() {
        show(ChannelBell(of = { Bell.Personalized }, onSet = { id, b -> set += id to b }))
        rule.onNodeWithTag("subscribed-button").performClick()
        rule.onNodeWithTag("bell-All").assertExists()
        rule.onNodeWithTag("bell-Personalized").assertExists()
        rule.onNodeWithTag("bell-None").performClick()
        assertEquals(listOf(Fixtures.video.authorId to Bell.None), set)
    }

    @Test fun unsubscribeStaysInTheMenuAndAsksFirst() {
        show(ChannelBell(of = { Bell.All }, onSet = { _, _ -> }))
        rule.onNodeWithTag("subscribed-button").performClick()
        rule.onNodeWithTag("bell-unsubscribe").performClick()
        rule.onNodeWithText("Unsubscribe from ${Fixtures.video.author}?").assertExists()
    }

    @Test fun withoutAStoredBellTheButtonAsksToUnsubscribeAtOnce() {
        show(null)
        rule.onNodeWithText("Subscribed").performClick()
        rule.onNodeWithText("Unsubscribe from ${Fixtures.video.author}?").assertExists()
    }
}

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w400dp-h800dp-xxhdpi")
class WatchAccessibilityTest {
    @get:Rule val rule = createComposeRule()
    @Before fun images() = installFakeImages()

    private fun check(scale: Float) {
        rule.setContent {
            val d = androidx.compose.ui.platform.LocalDensity.current
            CompositionLocalProvider(androidx.compose.ui.platform.LocalDensity provides androidx.compose.ui.unit.Density(d.density, scale), LocalChannelBell provides ChannelBell({ Bell.Personalized }, { _, _ -> })) {
                WatchContent(
                    state = WatchState.Loaded(Fixtures.video, subscribed = true),
                    related = flowOf(PagingData.from(Fixtures.video.recommendedVideos)).collectAsLazyPagingItems(),
                    comments = flowOf(PagingData.from(Fixtures.comments)).collectAsLazyPagingItems(),
                    commentSort = CommentSort.Top, commentCount = 1, instance = "https://yt.example",
                    actions = VideoActions({}, {}, {}), onSubscribe = {}, onRetry = {}, onCommentSort = {},
                )
            }
        }
        rule.waitForIdle()
        assertEquals(emptyList<String>(), rule.a11yProblems())
    }

    @Test fun theWatchPageAtNormalText() = check(1f)
    @Test fun theWatchPageAtDoubleText() = check(2f)
}
