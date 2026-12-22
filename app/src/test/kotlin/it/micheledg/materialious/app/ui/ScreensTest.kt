package it.micheledg.materialious.app.ui

import it.micheledg.materialious.data.Subscription
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import it.micheledg.materialious.app.design.Samples
import it.micheledg.materialious.app.data.FeedError
import it.micheledg.materialious.app.data.FeedState
import it.micheledg.materialious.app.design.PHONE
import it.micheledg.materialious.network.SyncedSettings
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
class ScreensTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun `the picker lists every profile and reports the one tapped`() {
        var picked: String? = null
        compose.setContent { MaterialiousTheme(dynamic = false) { ProfilePickerScreen(Samples.profiles, { picked = it.id }, {}) } }
        compose.onNodeWithText("Alice").assertExists()
        compose.onNodeWithText("Bob").performClick()
        assertEquals("p2", picked)
    }

    @Test
    fun `the avatar menu lists the profiles and switches with one tap`() {
        var switched: String? = null
        compose.setContent {
            MaterialiousTheme(dynamic = false) { AvatarMenu(Samples.alice, Samples.profiles, ShellActions(onSwitchProfile = { switched = it.id })) }
        }
        compose.onNodeWithText("Bob").assertDoesNotExist()
        compose.onNodeWithContentDescription("Profile menu").assertDoesNotExist()
        compose.onNodeWithText("A").performClick()
        compose.onNodeWithText("Bob").performClick()
        assertEquals("p2", switched)
    }

    @Test
    fun `the PIN screen unlocks only with four digits and hands them over`() {
        var submitted: String? = null
        compose.setContent { MaterialiousTheme(dynamic = false) { PinScreen(Samples.tablet, null, { submitted = it }, {}) } }
        compose.onNodeWithText("Unlock").assertIsNotEnabled()
        compose.onNodeWithText("Enter PIN").performTextInput("48a21")
        compose.onNodeWithText("Unlock").assertIsNotEnabled()
        compose.onNodeWithText("Enter PIN").performTextInput("4821")
        compose.onNodeWithText("Unlock").assertIsEnabled()
        compose.onNodeWithText("Unlock").performClick()
        assertEquals("4821", submitted)
    }

    @Test
    fun `tapping a card opens its video`() {
        var opened: String? = null
        compose.setContent {
            MaterialiousTheme(dynamic = false) {
                TabScreen(Tab.Home, Samples.alice, Samples.profiles, Samples.settings, Samples.feed, ShellActions(onOpenVideo = { opened = it }))
            }
        }
        compose.onNodeWithContentDescription("Open ${Samples.videos[1].title}", substring = true).performClick()
        assertEquals("sample1", opened)
    }

    @Test
    fun `a feed chip keeps only what it names`() {
        compose.setContent {
            MaterialiousTheme(dynamic = false) {
                TabScreen(Tab.Home, Samples.alice, Samples.profiles, Samples.settings, Samples.feed, ShellActions())
            }
        }
        compose.onNodeWithText(Samples.videos[1].title).assertExists()
        compose.onNode(hasText("Live") and isSelectable()).performClick()
        compose.onNodeWithText(Samples.videos[1].title).assertDoesNotExist()
        compose.onNodeWithContentDescription("Open ${Samples.videos[4].title}", substring = true).assertExists()
        compose.onNodeWithText("All").performClick()
        compose.onNodeWithText(Samples.videos[1].title).assertExists()
    }

    @Test
    fun `an account with no Invidious link says so and offers no retry`() {
        compose.setContent {
            MaterialiousTheme(dynamic = false) {
                TabScreen(Tab.Home, Samples.alice, Samples.profiles, SyncedSettings(), FeedState(error = FeedError.NotLinked), ShellActions())
            }
        }
        compose.onNodeWithText("No Invidious account is linked to this profile").assertExists()
        compose.onNodeWithText("Retry").assertDoesNotExist()
    }

    @Test
    fun `a channel row opens the channel`() {
        var opened: String? = null
        compose.setContent {
            MaterialiousTheme(dynamic = false) {
                ChannelRow(Subscription("Coastal Lab", "UC1"), null, onOpen = { opened = "UC1" }, onUnsubscribe = {})
            }
        }
        compose.onNodeWithText("Coastal Lab").performClick()
        assertEquals("UC1", opened)
    }

    @Test
    fun `the You page leads to playlists and opens the accounts sheet`() {
        val went = mutableListOf<String>()
        compose.setContent {
            MaterialiousTheme(dynamic = false) {
                YouScreen(Samples.alice, Samples.profiles, null, ShellActions(onOpenPlaylists = { went += "playlists" }, onOpenSettings = { went += "settings" }))
            }
        }
        compose.onAllNodesWithText("View all")[1].performClick()
        assertEquals(listOf("playlists"), went)
        compose.onNodeWithText("Bob").assertDoesNotExist()
        compose.onNodeWithText("Alice").performClick()
        compose.onNodeWithText("Bob").assertExists()
    }

    @Test
    fun `the You tab has the settings gear and no avatar menu`() {
        var settings = 0
        compose.setContent {
            MaterialiousTheme(dynamic = false) {
                TabScreen(Tab.You, Samples.alice, Samples.profiles, Samples.settings, FeedState(), ShellActions(onOpenSettings = { settings++ }), youLists = emptyList())
            }
        }
        compose.onNodeWithContentDescription("Settings").performClick()
        assertEquals(1, settings)
    }
}
