package it.micheledg.materialious.settings

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import it.micheledg.materialious.network.SponsorChoice
import it.micheledg.materialious.network.CaptionAction
import it.micheledg.materialious.network.CaptionRuleSpec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w400dp-h800dp-xxhdpi")
class SettingsScreensTest {
    @get:Rule val rule = createComposeRule()

    /** Dialogs with a field blink a cursor forever, so those tests move the clock by hand. */
    private fun settle() = repeat(8) { rule.mainClock.advanceTimeBy(100); org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle() }
    private fun tap(tag: String) { rule.onNodeWithTag(tag).performClick(); settle() }
    private fun tapText(text: String) { rule.onNodeWithText(text).performClick(); settle() }

    private fun open(calls: Calls, page: SettingsPage, initial: SettingsState = SettingsState(), profile: ProfileRow = alice, manual: Boolean = false) {
        if (manual) rule.mainClock.autoAdvance = false
        rule.setContent { SettingsHarness(calls, initial, page, profile) }
        if (manual) settle()
    }

    @Test fun `resetting hidden channels is offered only while some are hidden`() {
        var reset = 0
        rule.setContent { SettingsHarness(page = SettingsPage.Content, content = ContentActions(0) { reset++ }) }
        rule.onNodeWithTag("reset-hidden").assertIsNotEnabled()
    }

    @Test fun `the reset row shows how many are hidden and brings them back`() {
        var reset = 0
        rule.setContent { SettingsHarness(page = SettingsPage.Content, content = ContentActions(3) { reset++ }) }
        rule.onNodeWithTag("reset-hidden").performScrollTo()
        rule.onNodeWithText("3").assertIsDisplayed()
        rule.onNodeWithTag("reset-hidden").performClick()
        assertEquals(1, reset)
    }

    @Test fun `the home lists the pages and one opens`() {
        val calls = Calls()
        open(calls, SettingsPage.Home)
        SettingsPage.entries.filter { it != SettingsPage.Home }.forEach { rule.onNodeWithTag("page-${it.name}").assertIsDisplayed() }
        rule.onNodeWithTag("page-Playback").performClick()
        rule.onNodeWithTag("switch-autoplay").assertIsDisplayed()
    }

    @Test fun `a switch writes the new state`() {
        val calls = Calls()
        open(calls, SettingsPage.Playback)
        rule.onNodeWithTag("switch-autoplay").performClick()
        assertTrue(calls.states.last().autoplayNext)
        rule.onNodeWithTag("switch-resume").performClick()
        assertFalse(calls.states.last().resume)
        rule.onNodeWithTag("switch-pip").performClick()
        assertFalse(calls.states.last().pictureInPicture)
    }

    @Test fun `quality and speed open a list and the pick is written`() {
        val calls = Calls()
        open(calls, SettingsPage.Playback)
        rule.onNodeWithTag("choice-quality").performClick()
        rule.onNodeWithText("1080p").performClick()
        assertEquals(1080, calls.states.last().quality)
        rule.onNodeWithTag("choice-speed").performClick()
        rule.onNodeWithText("1.25x").performClick()
        assertEquals(1.25f, calls.states.last().speed)
    }

    @Test fun `theme and start tab are picked from lists`() {
        val calls = Calls()
        open(calls, SettingsPage.Appearance)
        rule.onNodeWithTag("choice-theme").performClick()
        rule.onNodeWithText("Dark").performClick()
        assertEquals(ThemeMode.Dark, calls.states.last().themeMode)
        rule.onNodeWithTag("switch-dynamic").performClick()
        assertFalse(calls.states.last().dynamicColor)
        rule.onNodeWithTag("choice-start-tab").performClick()
        rule.onNodeWithText("Subscriptions").performClick()
        assertEquals(StartTab.Channels, calls.states.last().startTab)
    }

    @Test fun `hide shorts is a content switch`() {
        val calls = Calls()
        open(calls, SettingsPage.Content, SettingsState(hideShorts = false))
        rule.onNodeWithTag("switch-hide-shorts").performClick()
        assertTrue(calls.states.last().hideShorts)
    }

    @Test fun `the dependent content switches follow their parent`() {
        val calls = Calls()
        open(calls, SettingsPage.Content, SettingsState(sponsorBlock = false, deArrow = false))
        rule.onNodeWithTag("switch-sponsorblock-toast").assertIsNotEnabled()
        rule.onNodeWithTag("switch-dearrow-titles").assertIsNotEnabled()
        rule.onNodeWithTag("switch-sponsorblock").performClick()
        rule.onNodeWithTag("switch-sponsorblock-toast").assertIsEnabled()
    }

    @Test fun `each sponsorblock category picks off, button or automatic`() {
        val calls = Calls()
        open(calls, SettingsPage.Content, SettingsState())
        rule.onNodeWithTag("choice-sb-sponsor").assertIsEnabled()
        rule.onNodeWithTag("choice-sb-intro").performClick()
        rule.onNodeWithText("Show skip button").performClick()
        assertEquals(SponsorChoice.Manual, calls.states.last().sponsorChoices["intro"])
        rule.onNodeWithTag("choice-sb-sponsor").performClick()
        rule.onAllNodesWithText("Off").onLast().performClick()
        assertEquals(null, calls.states.last().sponsorChoices["sponsor"])
    }

    @Test fun `the category rows follow the sponsorblock switch`() {
        open(Calls(), SettingsPage.Content, SettingsState(sponsorBlock = false))
        rule.onNodeWithTag("choice-sb-sponsor").assertIsNotEnabled()
    }

    @Test fun `a caption rule is added and another deleted`() {
        val calls = Calls()
        open(calls, SettingsPage.Captions, manual = true)
        tap("rule-add")
        tap("rule-save")
        assertEquals(3, calls.states.last().captionRules.size)
        tap("rule-0")
        tap("rule-delete")
        assertEquals(listOf("*", "*"), calls.states.last().captionRules.map { it.match })
    }

    @Test fun `an off rule hides the caption language`() {
        open(Calls(), SettingsPage.Captions, manual = true)
        tap("rule-0")
        rule.onNodeWithTag("dropdown-lang").assertDoesNotExist()
    }

    @Test fun `caption size and background are picked`() {
        val calls = Calls()
        open(calls, SettingsPage.Captions)
        rule.onNodeWithTag("choice-caption-size").performClick()
        rule.onNodeWithText("Extra large").performClick()
        assertEquals(CaptionSize.ExtraLarge, calls.states.last().captionSize)
        rule.onNodeWithTag("choice-caption-bg").performClick()
        rule.onNodeWithText("Solid").performClick()
        assertEquals(CaptionBackground.Solid, calls.states.last().captionBackground)
        rule.onNodeWithTag("caption-sample").assertIsDisplayed()
    }

    @Test fun `the account page switches, adds and signs out after a confirmation`() {
        val calls = Calls()
        open(calls, SettingsPage.Account)
        rule.onNodeWithTag("profile-p2").performClick()
        rule.onNodeWithTag("add-profile").performClick()
        rule.onNodeWithTag("sign-out").performClick()
        assertEquals(listOf("switch:p2", "add"), calls.log)
        rule.onNodeWithText("The profile and its saved sign-in are removed from this device.").assertIsDisplayed()
    }

    @Test fun `a profile with a PIN can change or remove it`() {
        val calls = Calls()
        open(calls, SettingsPage.Account, profile = alice.copy(hasPin = true))
        rule.onNodeWithText("Change PIN").assertIsDisplayed()
        rule.onNodeWithTag("pin-remove").performClick()
        rule.onNodeWithText("Remove").performClick()
        assertEquals(listOf("clearpin"), calls.log)
    }

    @Test fun `about shows the version and the licences`() {
        open(Calls(), SettingsPage.About)
        rule.onNodeWithText("0.4.0 (4)").assertIsDisplayed()
        rule.onNodeWithTag("licences").performClick()
        rule.onNodeWithText("Kotlin and kotlinx (coroutines, serialization)").assertIsDisplayed()
    }

    @Test fun `back from a page returns to the list`() {
        val calls = Calls()
        open(calls, SettingsPage.Home)
        rule.onNodeWithTag("page-About").performClick()
        rule.onNodeWithTag("licences").assertIsDisplayed()
    }

    @Test fun `signing out the other devices asks once with the one consequence and reports how many ended`() {
        val calls = Calls()
        open(calls, SettingsPage.Account)
        rule.onNodeWithTag("sign-out-others").performClick()
        rule.onNodeWithText("Sign out all other devices?").assertIsDisplayed()
        rule.onNodeWithText("Every other device using this account has to sign in again. This one stays signed in.").assertIsDisplayed()
        assertEquals(emptyList<String>(), calls.log)
        tap("sign-out-others-confirm")
        assertEquals(listOf("others"), calls.log)
        rule.onNodeWithText("2 other devices signed out").assertIsDisplayed()
    }

    private fun signOutOthers(ended: Int?, expected: String) {
        open(Calls().apply { others = ended }, SettingsPage.Account)
        tap("sign-out-others")
        tap("sign-out-others-confirm")
        rule.onNodeWithText(expected).assertIsDisplayed()
    }

    @Test fun `the notice counts one device`() = signOutOthers(1, "1 other device signed out")

    @Test fun `the notice says none was signed in`() = signOutOthers(0, "No other devices were signed in")

    @Test fun `the notice says when it failed`() = signOutOthers(null, "Couldn't sign out the other devices. Try again.")

    @Test fun `cancelling the sign out of the other devices does nothing`() {
        val calls = Calls()
        open(calls, SettingsPage.Account)
        rule.onNodeWithTag("sign-out-others").performClick()
        rule.onNodeWithText("Cancel").performClick()
        assertEquals(emptyList<String>(), calls.log)
    }
}
