package it.micheledg.materialious.search

import androidx.compose.runtime.Composable
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.paging.LoadState
import androidx.paging.LoadStates
import androidx.paging.PagingData
import androidx.paging.compose.collectAsLazyPagingItems
import it.micheledg.materialious.data.Fixtures
import it.micheledg.materialious.data.SearchFilters
import it.micheledg.materialious.data.SearchItem
import it.micheledg.materialious.data.SearchType
import it.micheledg.materialious.ui.VideoActions
import it.micheledg.materialious.ui.shots.installFakeImages
import it.micheledg.materialious.ui.shots.shootAllLooks
import kotlinx.coroutines.flow.flowOf
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

private val actions = SearchActions(VideoActions(onOpen = {}, onOpenChannel = {}, onAddToPlaylist = {}), onOpenPlaylist = {})

@Composable
private fun Screen(text: String, submitted: String?, filters: SearchFilters, suggestions: List<String>, data: PagingData<SearchItem>, history: List<String> = emptyList()) {
    val results = flowOf(data).collectAsLazyPagingItems()
    SearchContent(text, submitted, filters, suggestions, results, "https://yt.example", actions, {}, {}, {}, {}, history = history, onBack = {})
}

private fun errorData(): PagingData<SearchItem> {
    val failed = LoadStates(LoadState.Error(java.io.IOException("offline")), LoadState.NotLoading(false), LoadState.NotLoading(false))
    return PagingData.empty(failed)
}

private fun ComposeContentTestRule.search(device: String) {
    shootAllLooks(device, "results") { Screen("blender", "blender", SearchFilters(), emptyList(), PagingData.from(Fixtures.searchAll)) }
}

private fun ComposeContentTestRule.filtered(device: String) {
    shootAllLooks(device, "results-filtered") {
        Screen("blender", "blender", SearchFilters(type = SearchType.Video, sort = it.micheledg.materialious.data.SearchSort.ViewCount), emptyList(), PagingData.from(Fixtures.searchVideos))
    }
}

private fun ComposeContentTestRule.suggestions(device: String) {
    shootAllLooks(device, "suggestions") { Screen("kotl", null, SearchFilters(), Fixtures.suggestions.take(8), PagingData.empty()) }
}

private fun ComposeContentTestRule.noSuggestions(device: String) {
    shootAllLooks(device, "no-suggestions") { Screen("gcn trex", null, SearchFilters(), emptyList(), PagingData.empty()) }
}

private fun ComposeContentTestRule.history(device: String) {
    shootAllLooks(device, "history") { Screen("", null, SearchFilters(), emptyList(), PagingData.empty(), history = listOf("kotlin compose", "blender donut tutorial", "gcn tech")) }
}

private fun ComposeContentTestRule.failed(device: String) {
    shootAllLooks(device, "error") { Screen("blender", "blender", SearchFilters(), emptyList(), errorData()) }
}

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w400dp-h800dp-xxhdpi")
class PhoneSearchShots {
    @get:Rule val rule = createComposeRule()
    @Before fun images() = installFakeImages()
    @Test fun results() = rule.search("phone")
    @Test fun filtered() = rule.filtered("phone")
    @Test fun suggestions() = rule.suggestions("phone")
    @Test fun noSuggestions() = rule.noSuggestions("phone")
    @Test fun history() = rule.history("phone")
    @Test fun error() = rule.failed("phone")
}

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w900dp-h1200dp-xxhdpi")
class TabletSearchShots {
    @get:Rule val rule = createComposeRule()
    @Before fun images() = installFakeImages()
    @Test fun results() = rule.search("tablet")
    @Test fun suggestions() = rule.suggestions("tablet")
}
