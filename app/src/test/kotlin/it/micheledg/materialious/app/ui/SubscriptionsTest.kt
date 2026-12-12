package it.micheledg.materialious.app.ui

import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import it.micheledg.materialious.app.design.PHONE
import it.micheledg.materialious.app.design.Samples
import it.micheledg.materialious.data.Subscription
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = PHONE)
class SubscriptionsTest {
    @get:Rule val compose = createComposeRule()

    private val subs = listOf(Subscription("Beta", "B"), Subscription("alpha", "A"), Subscription("Gamma", "G"), Subscription("Delta", "D"))
    private fun video(id: String, author: String, published: Long) = Samples.videos[0].copy(videoId = id, author = author, authorId = author.uppercase().take(1), published = published)

    @Test
    fun `channels with the newest video come first and the silent ones follow by name`() {
        val videos = listOf(video("v1", "Gamma", 100), video("v2", "Beta", 300), video("v3", "Gamma", 200))
        assertEquals(listOf("B", "G", "A", "D"), orderChannels(subs, videos).map { it.authorId })
    }

    @Test
    fun `without a selection every video stays, with one only that channel's`() {
        val videos = listOf(video("v1", "Gamma", 1), video("v2", "Beta", 2))
        assertEquals(2, videosOf(videos, null).size)
        assertEquals(listOf("v2"), videosOf(videos, "B").map { it.videoId })
    }

    @Test
    fun `a tap on a channel narrows the feed to it and a second tap brings the feed back`() {
        val opened = mutableListOf<String>()
        val videos = listOf(video("v1", "Gamma", 1).copy(title = "From Gamma"), video("v2", "Beta", 2).copy(title = "From Beta"))
        compose.setContent {
            MaterialiousTheme(dynamic = false) {
                SubscriptionsFeed(subs, Samples.settings, "https://yt.example.org", Samples.feed.copy(videos = videos), ShellActions(onOpenChannel = { opened += it }))
            }
        }
        compose.onNodeWithText("From Gamma").assertExists()
        compose.onNodeWithText("From Beta").assertExists()
        compose.onNodeWithText("Gamma").performClick()
        compose.onNodeWithText("Gamma").assertIsSelected()
        compose.onNodeWithText("From Gamma").assertExists()
        compose.onNodeWithText("From Beta").assertDoesNotExist()
        compose.onNodeWithText("Gamma").performClick()
        compose.onNodeWithText("From Beta").assertExists()
    }

    @Test
    fun `All lists every channel and a tap on one opens it`() {
        val opened = mutableListOf<String>()
        compose.setContent {
            MaterialiousTheme(dynamic = false) {
                SubscriptionsFeed(subs, Samples.settings, "https://yt.example.org", Samples.feed, ShellActions(onOpenChannel = { opened += it }))
            }
        }
        compose.onNodeWithTag("channels-all").performClick()
        // The strip and the sheet both name the channel; the sheet is drawn last.
        compose.onAllNodesWithText("Delta").assertCountEquals(2)
        compose.onAllNodesWithText("Delta").onLast().performClick()
        assertEquals(listOf("D"), opened)
    }
}
