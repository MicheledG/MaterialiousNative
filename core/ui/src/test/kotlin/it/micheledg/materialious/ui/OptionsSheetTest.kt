package it.micheledg.materialious.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import it.micheledg.materialious.data.Fixtures
import it.micheledg.materialious.data.SearchItem
import it.micheledg.materialious.ui.shots.installFakeImages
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
class OptionsSheetTest {
    @get:Rule val rule = createComposeRule()
    @Before fun images() = installFakeImages()

    private val model = Fixtures.searchAll.filterIsInstance<SearchItem.Video>().first().let { VideoCardModel.from(it.video, "https://yt.example") }

    @Test fun aLongPressOnACardOpensTheSheetAndTheEntriesAct() {
        val saved = mutableListOf<String>()
        var channel: String? = null
        val actions = VideoActions(onOpen = {}, onOpenChannel = { channel = it }, onAddToPlaylist = { saved += it.videoId })
        rule.setContent { VideoCard(model, actions) }
        rule.onNodeWithText("Add to playlist").assertDoesNotExist()
        rule.onNodeWithContentDescription("Open ${model.title}", substring = true).performTouchInput { longClick() }
        rule.onNodeWithText("Add to playlist").assertExists()
        rule.onNodeWithText("Go to channel").performClick()
        assertEquals(model.channelId, channel)
        rule.onNodeWithText("Add to playlist").assertDoesNotExist()
    }

    @Test fun theDotsOpenTheSameSheetOnARow() {
        val saved = mutableListOf<String>()
        val actions = VideoActions(onOpen = {}, onOpenChannel = {}, onAddToPlaylist = { saved += it.videoId })
        rule.setContent { VideoListItem(model, actions) }
        rule.onNodeWithContentDescription("More options").performClick()
        rule.onNodeWithText("Add to playlist").performClick()
        assertEquals(listOf(model.videoId), saved)
    }

    @Test fun saveToWatchLaterIsOneTapAndOnlyWhenTheProfileCanKeepPlaylists() {
        val saved = mutableListOf<String>()
        rule.setContent { VideoListItem(model, VideoActions(onOpen = {}, onOpenChannel = {})) }
        rule.onNodeWithContentDescription("More options").performClick()
        rule.onNodeWithText("Save to Watch later").assertDoesNotExist()
    }

    @Test fun theWatchLaterEntryActsOnTheVideoAndClosesTheSheet() {
        val saved = mutableListOf<String>()
        rule.setContent { VideoListItem(model, VideoActions(onOpen = {}, onOpenChannel = {}, onAddToPlaylist = {}, onSaveToWatchLater = { saved += it.videoId })) }
        rule.onNodeWithContentDescription("More options").performClick()
        rule.onNodeWithText("Save to Watch later").performClick()
        assertEquals(listOf(model.videoId), saved)
        rule.onNodeWithText("Save to Watch later").assertDoesNotExist()
    }
}
