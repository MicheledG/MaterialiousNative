package it.micheledg.materialious.app.design

import android.content.Context
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import it.micheledg.materialious.app.ui.ShellActions
import it.micheledg.materialious.app.data.FeedState
import it.micheledg.materialious.app.ui.Tab
import it.micheledg.materialious.app.ui.TabScreen
import it.micheledg.materialious.app.ui.YouContent
import it.micheledg.materialious.data.HistoryEntry
import it.micheledg.materialious.data.LIKED_TITLE
import it.micheledg.materialious.data.PlaylistSummary
import it.micheledg.materialious.data.WATCH_LATER_TITLE
import it.micheledg.materialious.ui.ProblemKind
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Parity round 18: the You tab, its shelves and the Accounts sheet. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = PHONE)
class Parity18Shots {
    @get:Rule val compose = createComposeRule()

    @Before fun images() = Samples.fakeImages(ApplicationProvider.getApplicationContext<Context>())

    private val lists = listOf(
        PlaylistSummary("w", WATCH_LATER_TITLE, 4, "", false),
        PlaylistSummary("l", LIKED_TITLE, 9, "", false),
        PlaylistSummary("p1", "Espresso machine repair", 12, "", false),
        PlaylistSummary("p2", "Long train rides: ambient mixes, field recordings and slow cinema", 31, "", true),
        PlaylistSummary("p3", "Rust", 7, "", false),
    )

    @Test fun shelfOpensAPlaylistAndTheLibrary() {
        val went = mutableListOf<String>()
        compose.setContent {
            it.micheledg.materialious.app.ui.MaterialiousTheme(dynamic = false) {
                YouContent(Samples.alice, Samples.profiles, null, ShellActions(onOpenPlaylist = { went += it }, onOpenPlaylists = { went += "all" }), lists)
            }
        }
        compose.onNodeWithText("Rust").performClick()
        compose.onAllNodesWithText("View all")[1].performClick()
        assertEquals(listOf("p3", "all"), went)
    }

    private val watched = Samples.videos.mapIndexed { i, v ->
        HistoryEntry(v.videoId, v.title, v.author, v.authorId, Samples.url(i), v.lengthSeconds, if (i % 2 == 0) v.lengthSeconds / 3 else 0, 1_800_000_000_000L - i * 3_600_000L)
    }

    @Test fun youTab() = compose.designShot("phone", "you", "you-tab", variants = listOf(ShotVariant.Light, ShotVariant.Dark, ShotVariant.Font13), screen = true) {
        TabScreen(Tab.You, Samples.alice, Samples.profiles, Samples.settings, FeedState(), ShellActions(), services = null, youLists = lists, youHistory = watched)
    }

    @Test fun youAccountsSheet() = compose.designShot("phone", "you", "accounts-sheet", variants = listOf(ShotVariant.Light, ShotVariant.Dark), screen = true) {
        YouContent(Samples.alice, Samples.profiles, null, ShellActions(), lists, watched, accountsOpen = true)
    }

    @Test fun historyHeaderStaysWithoutAShelf() {
        var opened = 0
        compose.setContent {
            it.micheledg.materialious.app.ui.MaterialiousTheme(dynamic = false) {
                YouContent(Samples.alice, Samples.profiles, null, ShellActions(onOpenHistory = { opened++ }), lists, emptyList())
            }
        }
        compose.onAllNodesWithText("View all").assertCountEquals(2)
        compose.onAllNodesWithText("View all")[0].performClick()
        assertEquals(1, opened)
    }

    @Test fun youUnreachable() = compose.designShot("phone", "you", "you-unreachable", variants = listOf(ShotVariant.Light), screen = true) {
        YouContent(Samples.alice, Samples.profiles, null, ShellActions(), emptyList(), emptyList(), historyProblem = ProblemKind.Network, playlistsProblem = ProblemKind.Network)
    }

    @Test fun aShelfThatCouldNotBeReadSaysSoOnceAndIsReadAgain() {
        var retries = 0
        compose.setContent {
            it.micheledg.materialious.app.ui.MaterialiousTheme(dynamic = false) {
                YouContent(Samples.alice, Samples.profiles, null, ShellActions(), emptyList(), emptyList(), historyProblem = ProblemKind.Network, playlistsProblem = ProblemKind.Network, onRetry = { retries++ })
            }
        }
        compose.onNodeWithText("Could not load. Check the connection.").assertExists()
        compose.onNodeWithText("Try again").performClick()
        assertEquals(1, retries)
    }

    @Test fun shelfOpensAVideoAndTheFullHistory() {
        val went = mutableListOf<String>()
        compose.setContent {
            it.micheledg.materialious.app.ui.MaterialiousTheme(dynamic = false) {
                YouContent(Samples.alice, Samples.profiles, null, ShellActions(onOpenVideo = { went += it }, onOpenHistory = { went += "all" }), emptyList(), watched)
            }
        }
        compose.onNodeWithText(watched[2].title).performClick()
        compose.onAllNodesWithText("View all")[0].performClick()
        assertEquals(listOf(watched[2].videoId, "all"), went)
    }

    @Test fun accountsSheetListsProfilesSwitchesAndAdds() {
        val went = mutableListOf<String>()
        compose.setContent {
            it.micheledg.materialious.app.ui.MaterialiousTheme(dynamic = false) {
                YouContent(Samples.alice, Samples.profiles, null, ShellActions(onSwitchProfile = { went += it.id }, onAddProfile = { went += "add" }), lists, watched)
            }
        }
        compose.onNodeWithText("Alice").performClick()
        compose.onNodeWithText("Accounts").assertExists()
        compose.onNodeWithText("Bob").performClick()
        compose.onNodeWithText("Alice").performClick()
        compose.onNodeWithText("Add profile").performClick()
        assertEquals(listOf("p2", "add"), went)
    }
}
