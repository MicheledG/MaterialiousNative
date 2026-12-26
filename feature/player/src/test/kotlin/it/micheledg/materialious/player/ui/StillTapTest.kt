package it.micheledg.materialious.player.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class StillTapTest {
    @get:Rule val rule = createComposeRule()

    @Test fun `a tap counts and a swipe does not`() {
        var taps = 0
        rule.setContent { Box(Modifier.fillMaxSize().testTag("picture").stillTap { taps++ }) }
        rule.onNodeWithTag("picture").performTouchInput { swipeUp() }
        assertEquals(0, taps)
        rule.onNodeWithTag("picture").performTouchInput { click() }
        assertEquals(1, taps)
    }
}
