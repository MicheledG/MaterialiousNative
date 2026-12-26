package it.micheledg.materialious.app.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import it.micheledg.materialious.app.data.FeedState
import it.micheledg.materialious.app.data.HomeSignals
import it.micheledg.materialious.network.SyncedSettings
import it.micheledg.materialious.network.FeedVideo
import it.micheledg.materialious.ui.LocalRankingDispatcher
import it.micheledg.materialious.ui.RankedSlot
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Runnable
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.concurrent.ConcurrentLinkedQueue
import kotlin.coroutines.CoroutineContext

/** What Home shows while a ranking is on its way: each one waits here until the test lets it run. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w412dp-h915dp")
class HomeRankingTest {
    @get:Rule val compose = createComposeRule()

    private class Held : CoroutineDispatcher() {
        val waiting = ConcurrentLinkedQueue<Runnable>()
        override fun dispatch(context: CoroutineContext, block: Runnable) { waiting += block }
        fun release() { while (true) (waiting.poll() ?: return).run() }
    }

    private val now = 1_800_000_000L
    private val held = Held()
    private var feed by mutableStateOf(FeedState(loading = true))
    private var visible by mutableStateOf(true)
    private val empty = "Videos from the channels you follow show up here"

    private fun video(id: String, title: String, short: Boolean = false) =
        FeedVideo(videoId = id, title = title, author = "Chan $id", authorId = "UC$id", lengthSeconds = if (short) 30 else 600, published = now - 60, type = if (short) "shortVideo" else "video")

    private fun release() { compose.waitForIdle(); held.release(); compose.waitForIdle() }

    private fun show() {
        val actions = ShellActions(home = HomeActions(ranking = RankedSlot(), order = ShownOrder()))
        compose.setContent {
            CompositionLocalProvider(LocalRankingDispatcher provides held) {
                MaterialTheme { if (visible) HomeTab(SyncedSettings(), "https://example.test", feed, HomeSignals(), actions, nowSeconds = now) }
            }
        }
    }

    @Test fun `a list ranked before the videos arrived is not an empty Home`() {
        show()
        release()
        compose.runOnIdle { feed = FeedState(videos = listOf(video("a", "First upload")), endReached = true) }
        compose.waitForIdle()
        assertEquals(0, compose.onAllNodesWithText(empty).fetchSemanticsNodes().size)
        assertEquals(1, compose.onAllNodesWithTag("skeleton").fetchSemanticsNodes().size)
        release()
        compose.onNodeWithText("First upload").assertIsDisplayed()
    }

    @Test fun `a chip does not show the list of the chip before it`() {
        feed = FeedState(videos = listOf(video("a", "Long upload"), video("s", "Tiny clip", short = true)), endReached = true)
        show()
        release()
        compose.onNodeWithText("Long upload").assertIsDisplayed()
        compose.onNodeWithText("Today").performClick()
        compose.waitForIdle()
        assertEquals(0, compose.onAllNodesWithText("Long upload").fetchSemanticsNodes().size)
        release()
        compose.onNodeWithText("Long upload").assertIsDisplayed()
    }

    @Test fun `an empty account says so once it is ranked`() {
        feed = FeedState(endReached = true)
        show()
        assertEquals(0, compose.onAllNodesWithText(empty).fetchSemanticsNodes().size)
        release()
        compose.onNodeWithText(empty).assertIsDisplayed()
    }
}
