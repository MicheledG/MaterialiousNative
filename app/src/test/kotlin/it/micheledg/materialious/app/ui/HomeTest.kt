package it.micheledg.materialious.app.ui

import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.performScrollToNode
import it.micheledg.materialious.app.data.FeedState
import it.micheledg.materialious.app.data.HomeSignals
import it.micheledg.materialious.app.data.Recommendation
import it.micheledg.materialious.app.design.PHONE
import it.micheledg.materialious.app.design.Samples
import it.micheledg.materialious.data.VideoItem
import it.micheledg.materialious.feed.Group
import it.micheledg.materialious.feed.HomeHistoryEntry
import it.micheledg.materialious.feed.HiddenKind
import it.micheledg.materialious.feed.Priority
import it.micheledg.materialious.feed.Profile
import it.micheledg.materialious.feed.Profiles
import it.micheledg.materialious.feed.Section
import it.micheledg.materialious.feed.Source
import it.micheledg.materialious.network.FeedVideo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = PHONE)
class HomeTest {
    @get:Rule val compose = createComposeRule()

    private val now = Samples.NOW
    private fun v(id: String, channel: String, age: Long = 3600, type: String = "video", length: Int = 600) =
        FeedVideo(type = type, videoId = id, title = "T-$id", author = "N-$channel", authorId = channel, lengthSeconds = length, published = now - age)
    private fun item(id: String, channel: String, length: Int = 600) = VideoItem(videoId = id, title = "T-$id", author = "N-$channel", authorId = channel, lengthSeconds = length, viewCount = 50_000)
    private fun rec(id: String, channel: String, length: Int = 600, source: Source = Source.Popular, seed: String? = null) = Recommendation(item(id, channel, length), source, seed)

    private fun feedOf(
        videos: List<FeedVideo> = emptyList(), recs: List<Recommendation> = emptyList(), home: HomeSignals = HomeSignals(recs),
        profile: Profile = Profile.EMPTY, chip: HomeChip = HomeChip.Filter(FeedFilter.All),
    ) = homeFeed(videos, home, profile, chip, now)

    private fun order(
        videos: List<FeedVideo> = emptyList(), recs: List<Recommendation> = emptyList(), home: HomeSignals = HomeSignals(recs),
        profile: Profile = Profile.EMPTY, chip: HomeChip = HomeChip.Filter(FeedFilter.All),
    ) = feedOf(videos, recs, home, profile, chip).sections.filter { it is Section.ForYou || it is Section.Group }.flatMap { it.items.map { i -> i.videoId } }

    @Test fun `a prolific channel does not flood the front of Home`() {
        val flood = (1..12).map { v("d$it", "DAZN", it * 600L) }
        val others = (1..10).map { v("o$it", "C$it", 8 * 86_400L + it * 3600L) }
        val first = order(flood + others).take(10)
        assertTrue(first.count { it.startsWith("d") } <= 2)
    }

    @Test fun `hidden videos and channels, watched videos and Shorts stay off`() {
        val subs = listOf(v("a", "A"), v("b", "B"), v("c", "C"), v("w", "W"), v("sh", "S", type = "shortVideo", length = 30), v("ok", "OK"))
        val profile = Profiles.setHidden(Profiles.setHidden(Profile.EMPTY, HiddenKind.Videos, "a", true, 1), HiddenKind.Channels, "B", true, 1)
        val out = order(subs, home = HomeSignals(history = listOf(HomeHistoryEntry("w", "T-w", "W", 100, 95.0, 1L))), profile = profile)
        assertEquals(setOf("c", "ok"), out.toSet())
    }

    @Test fun `a recommendation of a minute or less is taken for a Short`() {
        val wanted = Profiles.setPriority(Profiles.setPriority(Profile.EMPTY, "A", Priority.More, 1), "B", Priority.More, 1)
        assertEquals(listOf("long"), order(recs = listOf(rec("short", "A", 45), rec("long", "B", 300)), profile = wanted))
    }

    @Test fun `the Today chip takes no recommendation, it has no date`() {
        val out = order(listOf(v("new", "A", 600), v("old", "B", 3 * 86_400L)), listOf(rec("r", "R")), chip = HomeChip.Filter(FeedFilter.Today))
        assertEquals(listOf("new"), out)
    }

    @Test fun `the Live chip lists every live video, the plain feed only one`() {
        val subs = listOf(FeedVideo(videoId = "l1", authorId = "A", liveNow = true, published = now), FeedVideo(videoId = "l2", authorId = "B", liveNow = true, published = now))
        assertEquals(1, order(subs).size)
        assertEquals(2, order(subs, chip = HomeChip.Filter(FeedFilter.Live)).size)
    }

    @Test fun `the Shorts chip lists the Shorts the plain feed drops`() {
        val subs = listOf(v("sh", "S", type = "shortVideo", length = 30), v("long", "L"))
        assertEquals(listOf("sh"), order(subs, chip = HomeChip.Filter(FeedFilter.Shorts)))
        assertEquals(listOf("long"), order(subs))
    }

    @Test fun `a group chip shows only the channels of the group`() {
        val subs = listOf(v("a", "A"), v("b", "B"), v("c", "C"))
        val profile = Profiles.upsertGroup(Profile.EMPTY, "g", Group("News", listOf("A", "C")), 1)
        assertEquals(setOf("a", "c"), order(subs, profile = profile, chip = HomeChip.Group("g")).toSet())
    }

    @Test fun `a channel set to never is off Home and one set to more comes first`() {
        val subs = listOf(v("a", "A"), v("b", "B"), v("c", "C"))
        val never = Profiles.setPriority(Profile.EMPTY, "A", Priority.Never, 1)
        assertEquals(setOf("b", "c"), order(subs, profile = never).toSet())
        val more = Profiles.setPriority(Profile.EMPTY, "C", Priority.More, 1)
        assertEquals("c", order(subs, profile = more).first())
    }

    @Test fun `what was started shows under Continue watching and not again in the list`() {
        val home = HomeSignals(history = listOf(HomeHistoryEntry("a", "T-a", "A", 1000, 400.0, now * 1000 - 1000)))
        val sections = feedOf(listOf(v("a", "A"), v("b", "B")), home = home).sections
        assertEquals(listOf("a"), sections.filterIsInstance<Section.Continue>().single().items.map { it.videoId })
        assertEquals(listOf("b"), sections.filterIsInstance<Section.ForYou>().single().items.map { it.videoId })
    }

    @Test fun `the first rows stay where they are when the order changes below them`() {
        val shown = listOf("a", "b", "c", "d")
        val ranked = listOf("r", "a", "c", "b", "e", "d")
        assertEquals(listOf("a", "b", "r", "c", "e", "d"), keepingPrefix(shown, 2, ranked))
        assertEquals(ranked, keepingPrefix(shown, 0, ranked))
        // What the new ranking dropped is not kept.
        assertEquals(listOf("a", "c", "r"), keepingPrefix(listOf("a", "gone", "c"), 3, listOf("c", "r", "a")))
    }

    private fun home(actions: ShellActions, feed: FeedState = FeedState(videos = listOf(v("a", "A"), v("b", "B")))) =
        compose.setContent {
            MaterialiousTheme(dynamic = false) {
                TabScreen(Tab.Home, Samples.alice, Samples.profiles, Samples.settings, feed, actions, now = now)
            }
        }

    /** The clips of the shelf come from the channels' own lists, so none of them is among the feed's videos. */
    private fun homeWithShorts(hide: Boolean, onOpen: (ShortsList, String) -> Unit = { _, _ -> }) = compose.setContent {
        MaterialiousTheme(dynamic = false) {
            TabScreen(
                Tab.Home, Samples.alice, Samples.profiles, Samples.settings.copy(hideShorts = hide), FeedState(videos = listOf(v("a", "A"))),
                ShellActions(onOpenShorts = onOpen), home = HomeSignals(shorts = listOf(item("s1", "S", 30), item("s2", "S", 30))), now = now,
            )
        }
    }

    @Test fun `the Shorts of the channels show in a row of Home and open the viewer where they were tapped`() {
        var opened: Pair<ShortsList, String>? = null
        homeWithShorts(hide = false) { list, id -> opened = list to id }
        compose.waitUntil { compose.onAllNodesWithContentDescription("T-s2", substring = true).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithContentDescription("T-s2", substring = true).performClick()
        assertEquals("s2", opened?.second)
        assertEquals(listOf("s1", "s2"), (opened?.first as ShortsList.Fixed).shorts.map { it.videoId })
    }

    @Test fun `Home has no row of Shorts when they are hidden`() {
        homeWithShorts(hide = true)
        compose.waitUntil { compose.onAllNodesWithText("T-a").fetchSemanticsNodes().isNotEmpty() }
        compose.onAllNodesWithContentDescription("T-s1", substring = true).assertCountEquals(0)
    }

    @Test fun `a new group opened from Home says when the channels could not be read and reads them again`() {
        var retries = 0
        home(ShellActions(home = HomeActions(channels = null, channelsFailed = true, onRetryChannels = { retries++ }, onSaveGroup = { _, _, _ -> })))
        compose.waitUntil { compose.onAllNodesWithTag("home-chips").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("home-chips").performScrollToNode(hasTestTag("chip-group-new"))
        compose.onNodeWithTag("chip-group-new").performClick()
        compose.onNodeWithText("Could not load your channels").assertExists()
        compose.onNodeWithText("Try again").performClick()
        assertEquals(1, retries)
    }

    @Test fun `the card menu offers the controls when the shell does`() {
        val hid = mutableListOf<String>()
        val channels = mutableListOf<String>()
        val more = mutableListOf<String>()
        val less = mutableListOf<String>()
        home(ShellActions(
            onNotInterested = { hid += it.videoId }, onDontRecommendChannel = { channels += it.authorId },
            onShowMore = { more += it.authorId }, onShowLess = { less += it.authorId },
        ))
        compose.onNodeWithText("T-a").performTouchInput { longClick() }
        compose.onNodeWithText("Not interested").performClick()
        assertEquals(listOf("a"), hid)
        compose.onNodeWithText("T-b").performTouchInput { longClick() }
        compose.onNodeWithText("Don't recommend channel").performClick()
        assertEquals(listOf("B"), channels)
        compose.onNodeWithText("T-a").performTouchInput { longClick() }
        compose.onNodeWithText("Show more from this channel").performClick()
        compose.onNodeWithText("T-b").performTouchInput { longClick() }
        compose.onNodeWithText("Show less from this channel").performClick()
        assertEquals(listOf("A"), more)
        assertEquals(listOf("B"), less)
    }

    @Test fun `without the actions the menu has none of the controls`() {
        home(ShellActions())
        compose.onNodeWithText("T-a").performTouchInput { longClick() }
        compose.onNodeWithText("Share").assertExists()
        compose.onNodeWithText("Not interested").assertDoesNotExist()
        compose.onNodeWithText("Show more from this channel").assertDoesNotExist()
        compose.onNodeWithText("Why this video").assertExists()
    }

    @Test fun `Why this video says where the video comes from`() {
        home(ShellActions())
        compose.onNodeWithText("T-a").performTouchInput { longClick() }
        compose.onNodeWithText("Why this video").performClick()
        compose.onNodeWithTag("why-sheet").assertExists()
        compose.onNodeWithText("From your subscriptions").assertExists()
    }

    @Test fun `a click on a card is counted for its channel`() {
        val clicked = mutableListOf<String>()
        val opened = mutableListOf<String>()
        home(ShellActions(onOpenVideo = { opened += it }, home = HomeActions(onCardOpened = { clicked += it })))
        compose.onNodeWithText("T-a").performClick()
        assertEquals(listOf("a"), opened)
        assertEquals(listOf("A"), clicked)
    }

    @Test fun `a hidden video leaves the screen`() {
        compose.setContent {
            val profile = androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(Profile.EMPTY) }
            MaterialiousTheme(dynamic = false) {
                TabScreen(Tab.Home, Samples.alice, Samples.profiles, Samples.settings, FeedState(videos = listOf(v("a", "A"), v("b", "B"))),
                    ShellActions(onNotInterested = { profile.value = Profiles.setHidden(profile.value, HiddenKind.Videos, it.videoId, true, 1) }, home = HomeActions(profile = profile.value)), now = now)
            }
        }
        compose.onNodeWithText("T-a").assertExists()
        compose.onNodeWithText("T-a").performTouchInput { longClick() }
        compose.onNodeWithText("Not interested").performClick()
        compose.onNodeWithText("T-a").assertDoesNotExist()
        compose.onNodeWithText("T-b").assertExists()
    }

    @Test fun `the group chips come after the topics and the plus opens the editor`() {
        val profile = Profiles.upsertGroup(Profile.EMPTY, "g1", Group("News", listOf("A")), 1)
        home(ShellActions(home = HomeActions(profile = profile, onSaveGroup = { _, _, _ -> })))
        compose.onNodeWithText("News").assertExists()
        compose.onNodeWithText("News").performClick()
        compose.onNodeWithText("T-a").assertExists()
        compose.onNodeWithText("T-b").assertDoesNotExist()
        compose.onNodeWithTag("home-chips").performScrollToNode(androidx.compose.ui.test.hasTestTag("chip-group-new"))
        compose.onNodeWithTag("chip-group-new").performClick()
        compose.onNodeWithTag("group-name").assertExists()
    }

    private val topicProfile = Profile(topics = mapOf(
        "formula qualifying" to mapOf("d1" to it.micheledg.materialious.feed.TopicEntry(5.0, now * 1000 / 60_000)),
        "pasta" to mapOf("d1" to it.micheledg.materialious.feed.TopicEntry(3.0, now * 1000 / 60_000)),
    ))
    private fun titled(id: String, title: String) = FeedVideo(type = "video", videoId = id, title = title, author = "N", authorId = "C$id", lengthSeconds = 600, published = now - 3600)

    @Test fun `the topic chips follow All and a chip narrows Home to its topic`() {
        val feed = FeedState(videos = listOf(titled("a", "Formula qualifying recap"), titled("b", "Pasta alla carbonara"), titled("c", "Gadget unboxing")))
        home(ShellActions(home = HomeActions(profile = topicProfile)), feed)
        compose.onNodeWithText("Formula Qualifying").assertExists()
        compose.onNodeWithText("Pasta").assertExists()
        compose.onNodeWithText("Formula Qualifying").performClick()
        compose.onNodeWithText("Formula qualifying recap").assertExists()
        compose.onNodeWithText("Pasta alla carbonara").assertDoesNotExist()
        compose.onNodeWithText("Gadget unboxing").assertDoesNotExist()
    }

    @Test fun `a topic chip adds what the search finds for it`() {
        val asked = mutableListOf<String>()
        val feed = FeedState(videos = listOf(titled("a", "Pasta alla carbonara")))
        home(ShellActions(home = HomeActions(profile = topicProfile, onTopic = { asked += it; listOf(item("s1", "S1").copy(title = "Pasta perfetta in dieci minuti")) })), feed)
        compose.onNodeWithText("Pasta").performClick()
        compose.waitForIdle()
        assertEquals(listOf("pasta"), asked)
        compose.onNodeWithText("Pasta perfetta in dieci minuti").assertExists()
    }

    @Test fun `the engine ranks a topic chip like the others`() {
        val feed = feedOf(
            videos = listOf(titled("a", "Formula qualifying recap"), titled("b", "Gadget unboxing")),
            profile = topicProfile, chip = HomeChip.Topic("formula qualifying"),
        )
        assertEquals(listOf("a"), feed.sections.flatMap { it.items.map { i -> i.videoId } })
    }
}
