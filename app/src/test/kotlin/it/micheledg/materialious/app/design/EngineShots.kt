package it.micheledg.materialious.app.design

import android.content.Context
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Alignment
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.core.app.ApplicationProvider
import it.micheledg.materialious.app.data.HomeSignals
import it.micheledg.materialious.app.data.Recommendation
import it.micheledg.materialious.app.ui.ChannelMenu
import it.micheledg.materialious.app.ui.HomeActions
import it.micheledg.materialious.app.ui.ShellActions
import it.micheledg.materialious.app.ui.Tab
import it.micheledg.materialious.app.ui.TabScreen
import it.micheledg.materialious.app.ui.TabSuite
import it.micheledg.materialious.app.ui.WhySheet
import it.micheledg.materialious.data.Subscription
import it.micheledg.materialious.data.Thumbnail
import it.micheledg.materialious.data.VideoItem
import it.micheledg.materialious.feed.Group
import it.micheledg.materialious.feed.PartialWatch
import it.micheledg.materialious.feed.Priority
import it.micheledg.materialious.feed.Profile
import it.micheledg.materialious.feed.Profiles
import it.micheledg.materialious.feed.RecentWatch
import it.micheledg.materialious.feed.Source
import it.micheledg.materialious.network.FeedVideo
import it.micheledg.materialious.settings.ChannelChoice
import it.micheledg.materialious.settings.FeedGroup
import it.micheledg.materialious.settings.GroupEditor
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The Home feed engine's screens: shelves, the reason sheet, the channel menu, the group editor. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = PHONE)
class EngineShots {
    @get:Rule val compose = createComposeRule()

    @Before fun images() = Samples.fakeImages(ApplicationProvider.getApplicationContext<Context>())

    private fun shot(name: String, screen: Boolean = false, content: @androidx.compose.runtime.Composable () -> Unit) =
        compose.designShot("phone", "engine", name, screen = screen, content = content)

    private val now = Samples.NOW
    private fun thumb(i: Int) = listOf(Thumbnail("medium", "https://yt.example.org/vi/t$i/mq.jpg", 320, 180))

    private val profile: Profile = run {
        var p = Profiles.upsertGroup(Profile.EMPTY, "g1", Group("Tech", listOf("UCFLOOD")), 1)
        p = Profiles.upsertGroup(p, "g2", Group("Cooking", listOf("UC1")), 1)
        p
    }

    /** Home with every kind of shelf: a started video, a "because" shelf, a digest of a flooding channel, and explore. */
    private val shelvesFeed = it.micheledg.materialious.app.data.FeedState(
        videos = (1..7).map { i ->
            FeedVideo(videoId = "flood$i", title = "Full match replay, round $i", author = "Sports Network", authorId = "UCFLOOD", lengthSeconds = 5400, viewCount = 90_000L, published = now - i * 3_600L, videoThumbnails = listOf(it.micheledg.materialious.network.Thumbnail("medium", "https://yt.example.org/vi/t$i/mq.jpg", 320, 180)))
        } + Samples.videos.mapIndexed { i, v -> v.copy(published = now - (2 + i) * 3_600L) },
    )

    private val shelvesSignals = run {
        fun item(id: String, title: String, author: String, i: Int) = VideoItem(videoId = id, title = title, author = author, authorId = "UCR$i", lengthSeconds = 600 + i * 90, viewCount = 20_000L + i, videoThumbnails = thumb(i + 2))
        val related = (1..4).map { Recommendation(item("rel$it", "Rust ownership explained, part $it", "Crab Lab $it", it), Source.RelatedRecent, "seed1") }
        val explore = (1..5).map { Recommendation(item("exp$it", "Something new to look at $it", "Fresh Channel $it", it + 4), Source.Popular) }
        HomeSignals(
            recommendations = related + explore,
            progress = mapOf("part" to 0.4),
            partial = listOf(PartialWatch("part", "Learning Rust in an afternoon", "UCP", 0.4, now * 1000 - 5_000)),
            recentWatches = listOf(RecentWatch("seed1", "Rust ownership in ten minutes", "UCS", now * 1000 - 3_600_000, 0.9)),
            titles = mapOf("seed1" to "Rust ownership in ten minutes"),
            historyItems = mapOf("part" to item("part", "Learning Rust in an afternoon", "Crab Lab", 0)),
        )
    }

    @Test fun homeShelves() = shot("home-shelves") {
        TabSuite(Tab.Home, onSelect = {}) {
            TabScreen(
                Tab.Home, Samples.alice, Samples.profiles, Samples.settings, shelvesFeed,
                ShellActions(home = HomeActions(profile = Profiles.setDiscovery(profile, 70, 1), onSaveGroup = { _, _, _ -> })),
                home = shelvesSignals, now = now,
            )
        }
    }

    @Test fun whySheet() = shot("why-sheet", screen = true) {
        Box { WhySheet("Rust ownership explained, part 2", "because:seed1", { "Rust ownership in ten minutes" }, {}) }
    }

    @Test fun channelMenu() = shot("channel-menu", screen = true) {
        Box(androidx.compose.ui.Modifier.fillMaxSizeBox(), contentAlignment = Alignment.TopEnd) {
            ChannelMenu(Subscription("Sports Network", "UCFLOOD"), HomeActions(profile = Profiles.setPriority(profile, "UCFLOOD", Priority.Less, 1), onSetPriority = { _, _ -> }, onSaveGroup = { _, _, _ -> }), initiallyOpen = true)
        }
    }

    @Test fun groupEditor() = shot("group-editor", screen = true) {
        GroupEditor(
            FeedGroup("g1", "Tech", listOf("UC1", "UC3")), Samples.channels.map { ChannelChoice(it.authorId, it.author) }.sortedBy { it.name.lowercase() },
            onDismiss = {}, onSave = { _, _ -> }, onDelete = {},
        )
    }
}

private fun androidx.compose.ui.Modifier.fillMaxSizeBox() = this.then(androidx.compose.ui.Modifier.fillMaxSize())
