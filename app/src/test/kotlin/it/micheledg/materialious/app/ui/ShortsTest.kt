package it.micheledg.materialious.app.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.Text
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

    private fun show(
        actions: VideoActions = VideoActions({}, {}), onLoadMore: () -> Unit = {}, list: List<VideoCardModel> = shorts,
        muted: Boolean = false, onMuted: () -> Unit = {}, comments: (@androidx.compose.runtime.Composable (String, () -> Unit) -> Unit)? = null,
        likes: it.micheledg.materialious.ui.VideoLikes? = null,
    ) {
        compose.setContent {
            MaterialiousTheme(dynamic = false) {
                ShortsScreen(list, actions, onLoadMore, player = { id, m -> Box(m.testTag("player-$id")) }, muted = muted, onMuted = onMuted, comments = comments, likes = likes)
            }
        }
    }

    private fun viewer(list: ShortsList, id: String, onClose: () -> Unit = {}, onOpenChannel: (String) -> Unit = {}) = compose.setContent {
        MaterialiousTheme(dynamic = false) {
            ShortsViewer(list, id, "https://yt.example.org", VideoActions({}, onOpenChannel), null, null, onClose, { v, m -> Box(m.testTag("player-$v")) })
        }
    }

    @Test
    fun `the viewer opens at the Short that was picked and its arrow closes it`() {
        var closed = 0
        viewer(ShortsList.Fixed(shorts), shorts[2].videoId, onClose = { closed++ })
        compose.onNodeWithTag("player-${shorts[2].videoId}").assertExists()
        compose.onNodeWithContentDescription("Back").performClick()
        assertEquals(1, closed)
    }

    @Test
    fun `a linked Short goes on through the others as they come in`() {
        val items = Samples.videos.take(3).map { it.toItem(true) }
        val linked = linkedShort(it.micheledg.materialious.data.VideoDetails(videoId = "linked", title = "Linked", lengthSeconds = 40))!!
        val others = androidx.compose.runtime.mutableStateOf(emptyList<it.micheledg.materialious.data.VideoItem>())
        compose.setContent {
            MaterialiousTheme(dynamic = false) {
                ShortsViewer(linked, "linked", "https://yt.example.org", VideoActions({}, {}), null, null, {}, { v, m -> Box(m.testTag("player-$v")) }, others = others.value)
            }
        }
        compose.onNodeWithTag("player-linked").assertExists()
        others.value = items
        compose.waitForIdle()
        compose.onNodeWithTag("player-linked").assertExists().performTouchInput { swipeUp() }
        compose.waitForIdle()
        compose.onNodeWithTag("player-${items[0].videoId}").assertExists()
        others.value = items.reversed()
        compose.waitForIdle()
        compose.onNodeWithTag("player-${items[0].videoId}").assertExists()
    }

    @Test
    fun `a Shorts address of something else is an ordinary video`() {
        val video = it.micheledg.materialious.data.VideoDetails(videoId = "x", lengthSeconds = 600)
        assertEquals(null, linkedShort(video))
        assertEquals(null, linkedShort(video.copy(lengthSeconds = 40, liveNow = true)))
    }

    @Test
    fun `a list that is read in pages opens at the Short that was picked and goes on from there`() {
        val items = Samples.videos.take(4).map { it.toItem(true) }
        viewer(ShortsList.Paged(kotlinx.coroutines.flow.flowOf(androidx.paging.PagingData.from(items))), items[1].videoId)
        compose.waitForIdle()
        compose.onNodeWithTag("player-${items[1].videoId}").assertExists().performTouchInput { swipeUp() }
        compose.waitForIdle()
        compose.onNodeWithTag("player-${items[2].videoId}").assertExists()
    }

    @Test
    fun `the mute button names what it does and reports a tap`() {
        var taps = 0
        show(onMuted = { taps++ })
        compose.onNodeWithContentDescription("Mute").performClick()
        compose.onNodeWithContentDescription("Unmute").assertDoesNotExist()
        assertEquals(1, taps)
    }

    @Test
    fun `Like marks the short in view`() {
        val liked = kotlinx.coroutines.flow.MutableStateFlow(emptySet<String>())
        show(likes = it.micheledg.materialious.ui.VideoLikes(liked) { ref -> liked.value = setOf(ref.videoId) })
        compose.onNodeWithContentDescription("Like").performClick()
        assertEquals(setOf(shorts[0].videoId), liked.value)
    }

    @Test
    fun `when muted the button offers the sound back`() {
        show(muted = true)
        compose.onNodeWithContentDescription("Unmute").assertExists()
        compose.onNodeWithContentDescription("Mute").assertDoesNotExist()
    }

    @Test
    fun `the comments button opens the comments of the short in view and the sheet goes away on dismiss`() {
        val seen = mutableListOf<String>()
        show(comments = { id, dismiss -> seen += id; Text("Comments of $id", Modifier.clickable(onClick = dismiss)) })
        compose.onNodeWithContentDescription("Comments").performClick()
        compose.onNodeWithText("Comments of ${shorts[0].videoId}").assertExists()
        compose.onNodeWithText("Comments of ${shorts[0].videoId}").performClick()
        compose.onNodeWithText("Comments of ${shorts[0].videoId}").assertDoesNotExist()
        assertEquals(true, seen.all { it == shorts[0].videoId })
    }

    @Test
    fun `without a place to read comments there is no comments button`() {
        show()
        compose.onAllNodesWithContentDescription("Comments").assertCountEquals(0)
    }

    @Test
    fun `the progress line shows how far the short has played`() {
        compose.setContent { MaterialiousTheme(dynamic = false) { it.micheledg.materialious.player.ui.ShortProgressLine(0.4f) } }
        compose.onNode(androidx.compose.ui.test.hasProgressBarRangeInfo(androidx.compose.ui.semantics.ProgressBarRangeInfo(0.4f, 0f..1f))).assertExists()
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
