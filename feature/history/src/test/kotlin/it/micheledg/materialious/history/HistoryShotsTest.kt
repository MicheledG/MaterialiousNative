package it.micheledg.materialious.history

import androidx.compose.runtime.Composable
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.paging.LoadState
import androidx.paging.LoadStates
import androidx.paging.PagingData
import androidx.paging.compose.collectAsLazyPagingItems
import it.micheledg.materialious.data.HistoryEntry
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

// A fixed noon: the headings and the "Watched ..." labels never move with the day or hour a run starts.
private val now = java.time.LocalDate.of(2026, 12, 10).atTime(12, 0).atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
private val entries = listOf(
    HistoryEntry("a1", "Why the sky is blue, in one long title that wraps onto a second line", "Kurzgesagt", "UC1", "https://i/a1", 612, 480, now - 3_600_000),
    HistoryEntry("a2", "Tiny house tour", "Home Channel", "UC2", "https://i/a2", 1450, 120, now - 90_000_000),
    HistoryEntry("a3", "Short documentary", "Docs", "UC3", "https://i/a3", 300, 300, now - 3 * 86_400_000),
    HistoryEntry("a4", "Live set recording", "Music", "UC4", "https://i/a4", 5400, 10, now - 9 * 86_400_000),
)

/** Both ends loaded: without it an empty list reads as still loading. */
private val loaded = LoadStates(LoadState.NotLoading(true), LoadState.NotLoading(true), LoadState.NotLoading(true))

@Composable
private fun Screen(list: List<HistoryEntry>, available: Boolean = true) {
    HistoryContent(
        available = available, entries = flowOf(groupByDay(PagingData.from(list, loaded))).collectAsLazyPagingItems(),
        actions = VideoActions(onOpen = {}, onOpenChannel = {}, onAddToPlaylist = {}), onDelete = {}, onClear = {}, nowMillis = now,
    )
}

private fun ComposeContentTestRule.list(d: String) = shootAllLooks(d, "list") { Screen(entries) }
private fun ComposeContentTestRule.empty(d: String) = shootAllLooks(d, "empty") { Screen(emptyList()) }
private fun ComposeContentTestRule.off(d: String) = shootAllLooks(d, "off") { Screen(emptyList(), available = false) }

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w400dp-h800dp-xxhdpi")
class PhoneHistoryShots {
    @get:Rule val rule = createComposeRule()
    @Before fun images() = installFakeImages()
    @Test fun list() = rule.list("phone")
    @Test fun empty() = rule.empty("phone")
    @Test fun off() = rule.off("phone")
}

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w900dp-h1200dp-xxhdpi")
class TabletHistoryShots {
    @get:Rule val rule = createComposeRule()
    @Before fun images() = installFakeImages()
    @Test fun list() = rule.list("tablet")
}
