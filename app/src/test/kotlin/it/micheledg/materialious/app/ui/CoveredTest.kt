package it.micheledg.materialious.app.ui

import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class CoveredTest {
    @get:Rule val rule = createComposeRule()

    @Test fun `covered content is not shown and keeps its state`() {
        var covered by mutableStateOf(false)
        var made = 0
        rule.setContent {
            Covered(covered) {
                remember { ++made }
                Text("page")
            }
        }
        rule.onNodeWithText("page").assertIsDisplayed()
        covered = true
        rule.onNodeWithText("page").assertIsNotDisplayed()
        covered = false
        rule.onNodeWithText("page").assertIsDisplayed()
        assertEquals(1, made)
    }
}
