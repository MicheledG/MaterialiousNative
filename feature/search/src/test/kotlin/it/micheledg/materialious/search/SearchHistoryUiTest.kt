package it.micheledg.materialious.search

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.paging.PagingData
import androidx.paging.compose.collectAsLazyPagingItems
import it.micheledg.materialious.data.SearchFilters
import it.micheledg.materialious.ui.VideoActions
import kotlinx.coroutines.flow.flowOf
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w400dp-h800dp-xxhdpi")
class SearchHistoryUiTest {
    @get:Rule val rule = createComposeRule()

    private val submitted = mutableListOf<String>()
    private val forgotten = mutableListOf<String>()

    private fun show(text: String, submittedQuery: String?, suggestions: List<String> = emptyList(), history: List<String>) = rule.setContent {
        SearchContent(
            text = text, submitted = submittedQuery, filters = SearchFilters(), suggestions = suggestions,
            results = flowOf(PagingData.empty<it.micheledg.materialious.data.SearchItem>()).collectAsLazyPagingItems(),
            instance = "https://yt.example", actions = SearchActions(VideoActions({}, {}, {}), {}),
            onText = {}, onSubmit = { submitted += it }, onClear = {}, onFilters = {},
            history = history, onForget = { forgotten += it },
        )
    }

    @Test fun theEmptyPageListsEarlierSearchesAndTappingOneRunsIt() {
        show("", null, history = listOf("kotlin", "blender"))
        rule.onNodeWithText("blender").performClick()
        assertEquals(listOf("blender"), submitted)
    }

    @Test fun anEarlierSearchCanBeForgotten() {
        show("", null, history = listOf("kotlin", "blender"))
        rule.onNodeWithContentDescription("Remove kotlin from earlier searches").performClick()
        assertEquals(listOf("kotlin"), forgotten)
    }

    @Test fun whileTypingMatchingEarlierSearchesComeBeforeSuggestions() {
        show("ko", null, suggestions = listOf("kodi", "kotlin tutorial"), history = listOf("kotlin", "blender"))
        rule.onNodeWithContentDescription("Remove kotlin from earlier searches").assertExists()
        rule.onNodeWithContentDescription("Remove blender from earlier searches").assertDoesNotExist()
        rule.onNodeWithContentDescription("Edit kodi").assertExists()
    }

    @Test fun wordsWithNoSuggestionCanStillBeTapped() {
        show("gcn trex", null, history = emptyList())
        rule.onNodeWithContentDescription("Edit gcn trex").assertExists()
        rule.onAllNodesWithText("gcn trex")[1].performClick()
        assertEquals(listOf("gcn trex"), submitted)
    }

    @Test fun filtersAppearOnlyOnceASearchHasRun() {
        show("", null, history = emptyList())
        rule.onNodeWithText("Duration").assertDoesNotExist()
    }
}
