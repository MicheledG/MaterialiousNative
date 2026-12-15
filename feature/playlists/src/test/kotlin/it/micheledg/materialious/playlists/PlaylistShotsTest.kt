package it.micheledg.materialious.playlists

import androidx.compose.runtime.Composable
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.paging.PagingData
import androidx.paging.compose.collectAsLazyPagingItems
import it.micheledg.materialious.data.Fixtures
import it.micheledg.materialious.data.PlaylistProvider
import it.micheledg.materialious.data.PlaylistSummary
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

private val summaries = listOf(
    PlaylistSummary("p1", "Watch later", 12, "https://i/1", true),
    PlaylistSummary("p2", "Synth restoration, the whole series in one long list that wraps", 48, "https://i/2", false),
    PlaylistSummary("p3", "Cooking", 3, "https://i/3", false),
)
private val both = listOf(PlaylistProvider.Materialious, PlaylistProvider.Invidious)

@Composable
private fun Library(state: Load<List<PlaylistSummary>>) =
    PlaylistsContent(state, "https://yt.example", both, onOpen = {}, onRetry = {}, onCreate = { _, _, _ -> })

@Composable
private fun Page(owned: Boolean) {
    val details = Fixtures.playlist
    PlaylistContent(
        head = Load.Loaded(PlaylistViewModel.PlaylistHead(details, owned)),
        videos = flowOf(PagingData.from(details.videos)).collectAsLazyPagingItems(),
        instance = "https://yt.example", actions = PlaylistActions(VideoActions({}, {}, {}), {}),
        onRename = { _, _ -> }, onDelete = {}, onRemove = {},
    )
}

private fun ComposeContentTestRule.library(d: String) = shootAllLooks(d, "library") { Library(Load.Loaded(summaries)) }
private fun ComposeContentTestRule.empty(d: String) = shootAllLooks(d, "library-empty") { Library(Load.Loaded(emptyList())) }
private fun ComposeContentTestRule.page(d: String) = shootAllLooks(d, "page-owned") { Page(owned = true) }
private fun ComposeContentTestRule.saveTo(d: String) = shootAllLooks(d, "save-to") {
    SaveToContent(
        Load.Loaded(summaries.mapIndexed { i, s -> SaveRow(s, contains = i == 0) }), both,
        onToggle = {}, onCreate = { _, _, _ -> }, onRetry = {},
    )
}

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w400dp-h800dp-xxhdpi")
class PhonePlaylistShots {
    @get:Rule val rule = createComposeRule()
    @Before fun images() = installFakeImages()
    @Test fun library() = rule.library("phone")
    @Test fun empty() = rule.empty("phone")
    @Test fun page() = rule.page("phone")
    @Test fun saveTo() = rule.saveTo("phone")
}

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w900dp-h1200dp-xxhdpi")
class TabletPlaylistShots {
    @get:Rule val rule = createComposeRule()
    @Before fun images() = installFakeImages()
    @Test fun library() = rule.library("tablet")
    @Test fun page() = rule.page("tablet")
}

/** The two buttons under the playlist's title start the whole list. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w400dp-h800dp-xxhdpi")
class PlaylistPlayButtonsTest {
    @get:Rule val rule = createComposeRule()

    @Test fun `Play all and Shuffle ask for the list in order or mixed`() {
        val asked = mutableListOf<Boolean>()
        rule.setContent {
            MaterialTheme {
                val details = Fixtures.playlist
                PlaylistContent(
                    head = Load.Loaded(PlaylistViewModel.PlaylistHead(details, owned = false)),
                    videos = flowOf(PagingData.from(details.videos)).collectAsLazyPagingItems(),
                    instance = "https://yt.example", actions = PlaylistActions(VideoActions({}, {}, {}), {}, onPlay = { asked += it }),
                    onRename = { _, _ -> }, onDelete = {}, onRemove = {},
                )
            }
        }
        rule.onNodeWithTag("playlist-play").performClick()
        rule.onNodeWithTag("playlist-shuffle").performClick()
        org.junit.Assert.assertEquals(listOf(false, true), asked)
    }
}
