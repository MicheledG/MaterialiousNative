package it.micheledg.materialious.app.ui

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.longClick
import it.micheledg.materialious.app.data.HomeHidden
import it.micheledg.materialious.app.data.HomeSignals
import it.micheledg.materialious.app.design.PHONE
import it.micheledg.materialious.app.design.Samples
import it.micheledg.materialious.data.VideoItem
import it.micheledg.materialious.network.FeedVideo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = PHONE)
class HomeTest {
    @get:Rule val compose = createComposeRule()

    private val now = Samples.NOW
    private fun v(id: String, channel: String, age: Long = 3600, type: String = "video", length: Int = 600) =
        FeedVideo(type = type, videoId = id, title = "T-$id", author = "N-$channel", authorId = channel, lengthSeconds = length, published = now - age)
    private fun rec(id: String, channel: String, length: Int = 600) = VideoItem(videoId = id, title = "T-$id", author = "N-$channel", authorId = channel, lengthSeconds = length)

    private fun order(
        videos: List<FeedVideo> = emptyList(), recs: List<VideoItem> = emptyList(), home: HomeSignals = HomeSignals(recs),
        hidden: HomeHidden = HomeHidden(), filter: FeedFilter = FeedFilter.All,
    ) = homeOrder(videos, recs, home, hidden, filter, now).map { it.videoId }

    @Test fun `a prolific channel does not flood the front of Home`() {
        val flood = (1..12).map { v("d$it", "DAZN", it * 600L) }
        val others = (1..10).map { v("o$it", "C$it", 8 * 86_400L + it * 3600L) }
        val first = order(flood + others).take(10)
        assertEquals(2, first.count { it.startsWith("d") })
    }

    @Test fun `recommendations are laid in one slot in three`() {
        val subs = (1..6).map { v("s$it", "S$it", it * 3600L) }
        val out = order(subs, listOf(rec("r1", "R1"), rec("r2", "R2")))
        assertEquals(listOf(2, 5), out.indices.filter { out[it].startsWith("r") })
    }

    @Test fun `hidden videos and channels, watched videos and Shorts stay off`() {
        val subs = listOf(v("a", "A"), v("b", "B"), v("c", "C"), v("w", "W"), v("sh", "S", type = "shortVideo", length = 30), v("ok", "OK"))
        val out = order(subs, home = HomeSignals(watched = setOf("w")), hidden = HomeHidden(listOf("a"), setOf("B")))
        assertEquals(setOf("c", "ok"), out.toSet())
    }

    @Test fun `a recommendation of a minute or less is taken for a Short`() {
        assertEquals(listOf("long"), order(recs = listOf(rec("short", "A", 45), rec("long", "B", 300))))
    }

    @Test fun `the Today chip takes no recommendation, it has no date`() {
        val out = order(listOf(v("new", "A", 600), v("old", "B", 3 * 86_400L)), listOf(rec("r", "R")), filter = FeedFilter.Today)
        assertEquals(listOf("new"), out)
    }

    @Test fun `the Live chip lists every live video, the plain feed only one`() {
        val subs = listOf(FeedVideo(videoId = "l1", authorId = "A", liveNow = true, published = now), FeedVideo(videoId = "l2", authorId = "B", liveNow = true, published = now))
        assertEquals(1, order(subs).size)
        assertEquals(2, order(subs, filter = FeedFilter.Live).size)
    }

    private fun home(actions: ShellActions, feed: it.micheledg.materialious.app.data.FeedState = it.micheledg.materialious.app.data.FeedState(videos = listOf(v("a", "A"), v("b", "B")))) =
        compose.setContent {
            MaterialiousTheme(dynamic = false) {
                TabScreen(Tab.Home, Samples.alice, Samples.profiles, Samples.settings, feed, actions, now = now)
            }
        }

    @Test fun `the card menu offers Not interested and Don't recommend channel when the shell does`() {
        val hid = mutableListOf<String>()
        val channels = mutableListOf<String>()
        home(ShellActions(onNotInterested = { hid += it.videoId }, onDontRecommendChannel = { channels += it.authorId }))
        compose.onNodeWithText("T-a").performTouchInput { longClick() }
        compose.onNodeWithText("Not interested").performClick()
        assertEquals(listOf("a"), hid)
        compose.onNodeWithText("T-b").performTouchInput { longClick() }
        compose.onNodeWithText("Don't recommend channel").performClick()
        assertEquals(listOf("B"), channels)
    }

    @Test fun `without the actions the menu has neither entry`() {
        home(ShellActions())
        compose.onNodeWithText("T-a").performTouchInput { longClick() }
        compose.onNodeWithText("Share").assertExists()
        compose.onNodeWithText("Not interested").assertDoesNotExist()
    }

    @Test fun `a hidden video leaves the screen`() {
        compose.setContent {
            val hidden = androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(HomeHidden()) }
            MaterialiousTheme(dynamic = false) {
                TabScreen(Tab.Home, Samples.alice, Samples.profiles, Samples.settings, it.micheledg.materialious.app.data.FeedState(videos = listOf(v("a", "A"), v("b", "B"))),
                    ShellActions(onNotInterested = { hidden.value = HomeHidden(listOf(it.videoId)) }), hidden = hidden.value, now = now)
            }
        }
        compose.onNodeWithText("T-a").assertExists()
        compose.onNodeWithText("T-a").performTouchInput { longClick() }
        compose.onNodeWithText("Not interested").performClick()
        compose.onNodeWithText("T-a").assertDoesNotExist()
        compose.onNodeWithText("T-b").assertExists()
    }
}
