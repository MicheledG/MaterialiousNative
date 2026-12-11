package it.micheledg.materialious.settings

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w400dp-h800dp-xxhdpi")
class UpdateUiTest {
    @get:Rule val rule = createComposeRule()

    private fun about(updates: UpdateActions) = rule.setContent {
        SettingsRoute(
            state = SettingsState(), onChange = {}, profile = alice, profiles = listOf(alice),
            account = AccountActions(), about = aboutInfo, onBack = {},
            avatar = { row, size -> TestAvatar(row, size) }, initialPage = SettingsPage.About, updates = updates,
        )
    }

    @Test fun `check for updates runs the check and shows nothing before it`() {
        var checks = 0
        about(UpdateActions(onCheck = { checks++ }))
        rule.onNodeWithText("You have the latest version").assertDoesNotExist()
        rule.onNodeWithTag("check-updates").performClick()
        assertEquals(1, checks)
    }

    @Test fun `each answer has its line`() {
        about(UpdateActions(status = UpdateStatus.UpToDate))
        rule.onNodeWithText("You have the latest version").assertIsDisplayed()
    }

    @Test fun `a failed check says so`() {
        about(UpdateActions(status = UpdateStatus.Failed))
        rule.onNodeWithText("Could not check. Try again later.").assertIsDisplayed()
    }

    @Test fun `an available version offers the download`() {
        var downloads = 0
        about(UpdateActions(status = UpdateStatus.Available("0.2.0", ""), onDownload = { downloads++ }))
        rule.onNodeWithText("Version 0.2.0 is available").assertIsDisplayed()
        rule.onNodeWithTag("update-download").performClick()
        assertEquals(1, downloads)
    }

    @Test fun `the notice offers download and later`() {
        var log = ""
        rule.setContent { UpdateDialog(UpdateStatus.Available("0.2.0", "Faster feed"), onDownload = { log += "d" }, onLater = { log += "l" }) }
        rule.onNodeWithText("Update available").assertIsDisplayed()
        rule.onNodeWithText("Version 0.2.0 is available", substring = true).assertIsDisplayed()
        rule.onNodeWithTag("update-later").performClick()
        rule.onNodeWithTag("update-download").performClick()
        assertEquals("ld", log)
    }
}
