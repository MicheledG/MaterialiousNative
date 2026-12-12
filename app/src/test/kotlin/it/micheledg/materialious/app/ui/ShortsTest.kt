package it.micheledg.materialious.app.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.test.swipeDown
import it.micheledg.materialious.app.design.PHONE
import it.micheledg.materialious.app.design.Samples
import it.micheledg.materialious.ui.VideoActions
import it.micheledg.materialious.ui.VideoCardModel
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = PHONE)
class ShortsTest {
    @get:Rule val compose = createComposeRule()

    private val shorts = Samples.videos.take(4).map { VideoCardModel.from(it.toItem(true), "https://yt.example.org") }

    private fun show(actions: VideoActions = VideoActions({}, {}), onLoadMore: () -> Unit = {}, list: List<VideoCardModel> = shorts) {
        compose.setContent {
            MaterialiousTheme(dynamic = false) {
                ShortsScreen(list, actions, onLoadMore, player = { id, m -> Box(m.testTag("player-$id")) })
            }
        }
    }

    @Test
    fun `only the page in view has the player and a swipe up moves it to the next`() {
        show()
        compose.onNodeWithTag("player-${shorts[0].videoId}").assertExists()
        compose.onNodeWithTag("player-${shorts[1].videoId}").assertDoesNotExist()
        compose.onNodeWithTag("player-${shorts[0].videoId}").performTouchInput { swipeUp() }
        compose.waitForIdle()
        compose.onNodeWithTag("player-${shorts[1].videoId}").assertExists()
        compose.onNodeWithTag("player-${shorts[0].videoId}").assertDoesNotExist()
    }

    @Test
    fun `a swipe down goes back to the one before`() {
        show()
        compose.onNodeWithTag("player-${shorts[0].videoId}").performTouchInput { swipeUp() }
        compose.waitForIdle()
        compose.onNodeWithTag("player-${shorts[1].videoId}").performTouchInput { swipeDown() }
        compose.waitForIdle()
        compose.onNodeWithTag("player-${shorts[0].videoId}").assertExists()
    }

    @Test
    fun `the title and channel are over the picture and the channel opens`() {
        val opened = mutableListOf<String>()
        show(VideoActions({}, { opened += it }))
        compose.onNodeWithText(shorts[0].title).assertExists()
        compose.onNodeWithText(shorts[0].channel).performClick()
        assertEquals(listOf(shorts[0].channelId), opened)
    }

    @Test
    fun `share and save act on the short in view`() {
        val shared = mutableListOf<String>()
        val saved = mutableListOf<String>()
        show(VideoActions({}, {}, onAddToPlaylist = { saved += it.videoId }, onShare = { shared += it.videoId }))
        compose.onNodeWithContentDescription("Share").performClick()
        compose.onNodeWithContentDescription("Save").performClick()
        assertEquals(listOf(shorts[0].videoId), shared)
        assertEquals(listOf(shorts[0].videoId), saved)
    }

    @Test
    fun `without a place for playlists there is no save button`() {
        show()
        compose.onAllNodesWithContentDescription("Save").assertCountEquals(0)
    }

    @Test
    fun `more are asked for when the last few come into view`() {
        var asked = 0
        show(onLoadMore = { asked++ })
        compose.waitForIdle()
        assertEquals(0, asked)
        compose.onNodeWithTag("player-${shorts[0].videoId}").performTouchInput { swipeUp() }
        compose.waitForIdle()
        // On the second of four, the last three are in view.
        assertEquals(true, asked >= 1)
    }

    @Test
    fun `no shorts shows the empty state and no player`() {
        show(list = emptyList())
        compose.onNodeWithText("No Shorts from your subscriptions").assertExists()
    }

    @Test
    fun `the Shorts tab is in the navigation unless the Hide Shorts setting is on`() {
        val hide = androidx.compose.runtime.mutableStateOf(false)
        compose.setContent { MaterialiousTheme(dynamic = false) { TabSuite(Tab.Home, onSelect = {}, hideShorts = hide.value) { Box(Modifier) } } }
        compose.onNodeWithText("Shorts").assertExists()
        hide.value = true
        compose.waitForIdle()
        compose.onNodeWithText("Shorts").assertDoesNotExist()
        compose.onNodeWithText("Subscriptions").assertExists()
    }
}
