package it.micheledg.materialious.app.ui

import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.height
import it.micheledg.materialious.app.data.FeedState
import it.micheledg.materialious.ui.VideoActions
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Rows that arrive above a list already on screen. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w412dp-h915dp")
class FeedTopTest {
    @get:Rule val compose = createComposeRule()

    private var chips by mutableStateOf(false)
    private val grid = LazyGridState()

    private fun show() = compose.setContent {
        MaterialTheme {
            FeedContent(
                FeedState(endReached = true), emptyList(), {}, {}, VideoActions({}, {}), grid = grid,
                chipRow = if (chips) { _ -> Text("Chips") } else null,
                body = { items(30, key = { "row-$it" }) { Text("Row $it", Modifier.height(200.dp)) } },
            )
        }
    }

    @Test fun `chips that arrive after the list are on screen`() {
        show()
        compose.runOnIdle { chips = true }
        compose.onNodeWithText("Chips").assertIsDisplayed()
    }

    @Test fun `chips that arrive under a scrolled list do not move it`() {
        show()
        compose.runOnIdle { runBlocking { grid.scrollToItem(6) } }
        compose.runOnIdle { chips = true }
        compose.onNodeWithText("Row 6").assertIsDisplayed()
        compose.runOnIdle { assertEquals(7, grid.firstVisibleItemIndex) }
    }
}
