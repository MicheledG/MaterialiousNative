package it.micheledg.materialious.app.design

import android.content.Context
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.core.app.ApplicationProvider
import it.micheledg.materialious.app.data.FeedState
import it.micheledg.materialious.app.data.HomeSignals
import it.micheledg.materialious.app.ui.HomeActions
import it.micheledg.materialious.app.ui.ShellActions
import it.micheledg.materialious.app.ui.Tab
import it.micheledg.materialious.app.ui.TabScreen
import it.micheledg.materialious.app.ui.TabSuite
import it.micheledg.materialious.app.ui.toItem
import it.micheledg.materialious.feed.Group
import it.micheledg.materialious.feed.Profile
import it.micheledg.materialious.feed.Profiles
import it.micheledg.materialious.feed.TopicEntry
import it.micheledg.materialious.network.FeedVideo
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Home with the topic chips of the profile after All, the groups after them and the plus at the end. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = PHONE)
class Parity10Shots {
    @get:Rule val compose = createComposeRule()

    @Before fun images() = Samples.fakeImages(ApplicationProvider.getApplicationContext<Context>())

    private val now = Samples.NOW
    private val minute = now * 1000 / 60_000
    private fun topic(w: Double) = mapOf("d1" to TopicEntry(w, minute))

    private val profile: Profile = Profiles.upsertGroup(
        Profile(topics = mapOf(
            "formula one" to topic(9.0), "pasta" to topic(8.0), "rust" to topic(7.0), "cycling" to topic(6.0),
            "home lab" to topic(5.0), "espresso" to topic(4.0), "chess" to topic(3.0), "synthesizers" to topic(2.0), "gardening" to topic(1.0),
        )),
        "g1", Group("Tech", listOf("UC1")), 1,
    )

    private val feed = FeedState(videos = Samples.videos.mapIndexed { i, v -> v.copy(published = now - (i + 1) * 3_600L) })

    @Test fun homeTopicChips() = compose.designShot("phone", "home", "topic-chips") {
        TabSuite(Tab.Home, onSelect = {}) {
            TabScreen(Tab.Home, Samples.alice, Samples.profiles, Samples.settings, feed, ShellActions(home = HomeActions(profile = profile, onSaveGroup = { _, _, _ -> })), now = now)
        }
    }

    /** The Shorts of Home: upright covers in a row, with the title and the views over the foot. */
    @Test fun homeShortsShelf() = compose.designShot("phone", "home", "shorts-shelf") {
        val shorts = Samples.videos.take(5).map { it.toItem().copy(videoId = "s" + it.videoId.drop(1), type = "shortVideo") }
        androidx.compose.foundation.layout.Box {
            TabScreen(
                Tab.Home, Samples.alice, Samples.profiles, Samples.settings, feed.copy(videos = feed.videos.take(1)), ShellActions(home = HomeActions(profile = Profile())),
                home = HomeSignals(shorts = shorts), now = now,
            )
        }
    }
}
