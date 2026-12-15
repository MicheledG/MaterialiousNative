package it.micheledg.materialious.settings

import androidx.compose.ui.test.junit4.createComposeRule
import it.micheledg.materialious.network.SponsorChoice
import it.micheledg.materialious.ui.shots.shootAllLooks
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

private val sample = SettingsState(quality = 1080, captionSize = CaptionSize.Large, themeMode = ThemeMode.Dark, speed = 1.25f,
    sponsorChoices = mapOf("sponsor" to SponsorChoice.Automatic, "selfpromo" to SponsorChoice.Manual, "intro" to SponsorChoice.Manual))

private val feedSample = HomeFeedState(
    discovery = 60, follow = listOf("formula 1", "rust"), block = listOf("gossip"),
    groups = listOf(FeedGroup("g1", "Tech", listOf("a", "b")), FeedGroup("g2", "Cooking", listOf("c"))),
    imported = TakeoutResult(1240, 86, 42),
)

private fun androidx.compose.ui.test.junit4.ComposeContentTestRule.shot(device: String, page: SettingsPage) =
    shootAllLooks(device, "settings-${page.name.lowercase()}") { SettingsHarness(initial = sample, page = page, homeFeed = feedSample) }

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w400dp-h800dp-xxhdpi")
class PhoneSettingsShots {
    @get:Rule val rule = createComposeRule()
    @Test fun home() = rule.shot("phone", SettingsPage.Home)
    @Test fun account() = rule.shot("phone", SettingsPage.Account)
    @Test fun playback() = rule.shot("phone", SettingsPage.Playback)
    @Test fun captions() = rule.shot("phone", SettingsPage.Captions)
    @Test fun appearance() = rule.shot("phone", SettingsPage.Appearance)
    @Test fun content() = rule.shot("phone", SettingsPage.Content)
    @Test fun about() = rule.shot("phone", SettingsPage.About)
    @Test fun homeFeed() = rule.shot("phone", SettingsPage.HomeFeed)
    @Test fun signOutOthersDialog() = rule.shootAllLooks("phone", "settings-signout-others", windows = true) {
        androidx.compose.foundation.layout.Box {
            SettingsHarness(initial = sample, page = SettingsPage.Account)
            SignOutOthersDialog({}, {})
        }
    }
}

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w900dp-h1200dp-xxhdpi")
class TabletSettingsShots {
    @get:Rule val rule = createComposeRule()
    @Test fun home() = rule.shot("tablet", SettingsPage.Home)
    @Test fun captions() = rule.shot("tablet", SettingsPage.Captions)
    @Test fun playback() = rule.shot("tablet", SettingsPage.Playback)
    @Test fun content() = rule.shot("tablet", SettingsPage.Content)
    @Test fun signOutOthersDialog() = rule.shootAllLooks("tablet", "settings-signout-others", windows = true) {
        androidx.compose.foundation.layout.Box {
            SettingsHarness(initial = sample, page = SettingsPage.Account)
            SignOutOthersDialog({}, {})
        }
    }
}
