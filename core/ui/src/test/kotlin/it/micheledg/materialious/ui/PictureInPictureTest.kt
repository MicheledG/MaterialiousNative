package it.micheledg.materialious.ui

import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class PictureInPictureTest {
    @get:Rule val rule = createComposeRule()

    @Test fun `a dialog is gone in picture in picture and comes back after it`() {
        var pip by mutableStateOf(false)
        rule.setContent {
            CompositionLocalProvider(LocalPictureInPicture provides pip) { UnsubscribeDialog("Somebody", onConfirm = {}, onDismiss = {}) }
        }
        rule.onNodeWithText("Somebody", substring = true).assertIsDisplayed()
        pip = true
        rule.onNodeWithText("Somebody", substring = true).assertDoesNotExist()
        pip = false
        rule.onNodeWithText("Somebody", substring = true).assertIsDisplayed()
    }

    @Test fun `what the window saved is still there when it comes back`() {
        var pip by mutableStateOf(false)
        rule.setContent {
            CompositionLocalProvider(LocalPictureInPicture provides pip) {
                OutOfPictureInPicture {
                    var presses by rememberSaveable { mutableStateOf(0) }
                    TextButton(onClick = { presses++ }) { Text("pressed $presses") }
                }
            }
        }
        rule.onNodeWithText("pressed 0").performClick()
        pip = true
        rule.onNodeWithText("pressed 1").assertDoesNotExist()
        pip = false
        rule.onNodeWithText("pressed 1").assertIsDisplayed()
    }
}
