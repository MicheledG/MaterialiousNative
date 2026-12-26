package it.micheledg.materialious.player.ui

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class PhoneSidewaysTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    private fun sideways(split: Boolean = false): Boolean {
        shadowOf(rule.activity).setInMultiWindowMode(split)
        var result = false
        rule.setContent { result = rememberPhoneSideways(rule.activity) }
        rule.waitForIdle()
        return result
    }

    @Test @Config(qualifiers = "w800dp-h360dp-land") fun `a phone on its side`() = assertEquals(true, sideways())
    @Test @Config(qualifiers = "w360dp-h800dp-port") fun `a phone held upright`() = assertEquals(false, sideways())
    @Test @Config(qualifiers = "w720dp-h600dp-land") fun `an unfolded window wider than tall`() = assertEquals(false, sideways())
    @Test @Config(qualifiers = "w412dp-h380dp-land") fun `half of a split screen wider than tall`() = assertEquals(false, sideways(split = true))
    @Test @Config(qualifiers = "w1280dp-h800dp-land") fun `a tablet in landscape`() = assertEquals(false, sideways())
}
