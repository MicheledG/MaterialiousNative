package it.micheledg.materialious.app.design

import android.content.Context
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import it.micheledg.materialious.app.ui.ShellActions
import it.micheledg.materialious.app.ui.YouContent
import it.micheledg.materialious.data.LIKED_TITLE
import it.micheledg.materialious.data.PlaylistSummary
import it.micheledg.materialious.data.WATCH_LATER_TITLE
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Parity round 18: the Playlists shelf on You. */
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

    @Test fun youPlaylistsShelf() = compose.designShot("phone", "you", "playlists-shelf") {
        YouContent(Samples.alice, Samples.profiles, null, ShellActions(), lists)
    }

    @Test fun shelfOpensAPlaylistAndTheLibrary() {
        val went = mutableListOf<String>()
        compose.setContent {
            it.micheledg.materialious.app.ui.MaterialiousTheme(dynamic = false) {
                YouContent(Samples.alice, Samples.profiles, null, ShellActions(onOpenPlaylist = { went += it }, onOpenPlaylists = { went += "all" }), lists)
            }
        }
        compose.onNodeWithText("Rust").performClick()
        compose.onNodeWithText("View all").performClick()
        assertEquals(listOf("p3", "all"), went)
    }
}
