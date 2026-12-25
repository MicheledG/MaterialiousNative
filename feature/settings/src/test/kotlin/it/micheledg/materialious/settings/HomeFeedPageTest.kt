package it.micheledg.materialious.settings

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w400dp-h1600dp-xxhdpi")
class HomeFeedPageTest {
    @get:Rule val rule = createComposeRule()

    private fun settle() = repeat(8) { rule.mainClock.advanceTimeBy(100); org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle() }

    private val state = HomeFeedState(
        follow = listOf("formula 1"), block = listOf("gossip"),
        groups = listOf(FeedGroup("g1", "Tech", listOf("a"))),
        channels = listOf(ChannelChoice("a", "Alpha"), ChannelChoice("b", "Beta")),
        imported = TakeoutResult(1, 2, 3),
    )

    @Test fun `topics are added and removed, and the import result is listed`() {
        val log = mutableListOf<String>()
        rule.mainClock.autoAdvance = false
        rule.setContent {
            SettingsHarness(page = SettingsPage.HomeFeed, homeFeed = state, homeFeedActions = HomeFeedActions(
                onAddTopic = { b, p -> log += "add:$b:$p" }, onRemoveTopic = { b, p -> log += "rm:$b:$p" },
            ))
        }
        settle()
        rule.onNodeWithText("1 video, 2 channels, 3 subscriptions").assertIsDisplayed()
        rule.onNodeWithTag("topic-follow-field").performTextInput("rust")
        settle()
        rule.onAllNodesWithContentDescription("Add")[0].performClick()
        rule.onNodeWithTag("topic-block-gossip").performClick()
        assertEquals(listOf("add:false:rust", "rm:true:gossip"), log)
    }

    @Test fun `a group is saved from the editor and the reset asks first`() {
        val log = mutableListOf<String>()
        rule.mainClock.autoAdvance = false
        rule.setContent {
            SettingsHarness(page = SettingsPage.HomeFeed, homeFeed = state, homeFeedActions = HomeFeedActions(
                onSaveGroup = { id, n, ids -> log += "save:$id:$n:$ids" }, onReset = { log += "reset" },
            ))
        }
        settle()
        rule.onNodeWithTag("group-new").performClick(); settle()
        rule.onNodeWithTag("group-name").performTextInput("News"); settle()
        rule.onNodeWithTag("group-channel-b").performClick()
        rule.onNodeWithTag("group-save").performClick(); settle()
        rule.onNodeWithTag("feed-reset").performClick(); settle()
        assertEquals(listOf("save:null:News:[b]"), log)
        rule.onNodeWithTag("feed-reset-confirm").performClick()
        assertEquals(listOf("save:null:News:[b]", "reset"), log)
    }

    @Test fun `a group editor without channels offers to read them again`() {
        var retried = false
        rule.setContent { androidx.compose.material3.MaterialTheme { GroupEditor(null, null, onDismiss = {}, onSave = { _, _ -> }, onDelete = null, failed = true, onRetry = { retried = true }) } }
        rule.onNodeWithText("Could not load your channels").assertIsDisplayed()
        rule.onNodeWithText("Try again").performClick()
        assertEquals(true, retried)
    }
}
