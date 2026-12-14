package it.micheledg.materialious.app.data

import it.micheledg.materialious.feed.ChannelEntry
import it.micheledg.materialious.feed.Profile
import it.micheledg.materialious.feed.Candidate
import it.micheledg.materialious.feed.FeedContext
import it.micheledg.materialious.feed.Section
import it.micheledg.materialious.feed.Shelves
import it.micheledg.materialious.feed.Source
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TakeoutChannelsTest {
    private val now = 1_000_000_000_000L
    private fun entry(n: Double) = ChannelEntry(n, n, 0.0, now / 86_400_000, now / 60_000, 0, 0)

    private val profile = Profile(
        channels = mapOf(
            "UCa" to mapOf("tk" to entry(2.0)),
            "UCb" to mapOf("tk" to entry(20.0)),
            "UCsub" to mapOf("tk" to entry(50.0)),
            "UCown" to mapOf("phone" to entry(50.0)),
        ),
    )

    @Test fun `only imported channels that are not subscribed, strongest first`() {
        assertEquals(listOf("UCb", "UCa"), TakeoutChannels.pick(profile, setOf("UCsub"), now))
    }

    @Test fun `the list is capped`() {
        assertEquals(listOf("UCb"), TakeoutChannels.pick(profile, setOf("UCsub"), now, count = 1))
    }

    @Test fun `enough channels feed the first twenty, so no channel needs more than two of them`() {
        // The shape of a cold start: a subscription feed with one prolific channel and a few single videos, plus the takeout lists.
        val nowMs = now
        val subs = (0 until 12).map { Candidate("s$it", "sub $it", "UCprolific", nowMs - it * 3_600_000L, source = Source.Subscription) } +
            (0 until 4).map { Candidate("o$it", "one $it", "UCone$it", nowMs - it * 3_600_000L, source = Source.Subscription) }
        val takeout = (0 until TakeoutChannels.COUNT).flatMap { c ->
            (0 until TakeoutChannels.PER_CHANNEL).map { Candidate("t$c-$it", "tk $c $it", "UCtk$c", nowMs - it * 86_400_000L, source = Source.TakeoutChannel) }
        }
        val forYou = Shelves.build(subs + takeout, Profile.EMPTY, FeedContext(now = nowMs)).filterIsInstance<Section.ForYou>().single()
        val perChannel = forYou.items.take(20).groupingBy { it.channelId }.eachCount()
        assertEquals(20, forYou.items.take(20).size)
        assertTrue("a channel has ${perChannel.values.max()} of the first 20", perChannel.values.max() <= 2)
    }
}
