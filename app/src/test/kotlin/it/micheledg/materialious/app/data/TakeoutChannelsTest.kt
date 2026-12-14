package it.micheledg.materialious.app.data

import it.micheledg.materialious.feed.ChannelEntry
import it.micheledg.materialious.feed.Profile
import org.junit.Assert.assertEquals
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
}
