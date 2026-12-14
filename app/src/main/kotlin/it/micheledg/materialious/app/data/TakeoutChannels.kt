package it.micheledg.materialious.app.data

import it.micheledg.materialious.feed.Profile
import it.micheledg.materialious.feed.Profiles

/**
 * The channels a Takeout import says were watched that the account does not subscribe to: Home reads the latest
 * uploads of the best few, as `takeoutChannel` candidates (home feed engine, "Candidates").
 */
object TakeoutChannels {
    const val COUNT = 10
    const val PER_CHANNEL = 5

    /** The reserved device id the Takeout import writes under. */
    private const val TAKEOUT_DEVICE = "tk"

    fun pick(profile: Profile, subscribed: Set<String>, now: Long, count: Int = COUNT): List<String> =
        profile.channels.filter { (id, devices) -> TAKEOUT_DEVICE in devices && id !in subscribed }
            .keys.map { it to Profiles.affinityNorm(Profiles.channelView(profile, it, now)) }
            .sortedWith(compareByDescending<Pair<String, Double>> { it.second }.thenBy { it.first })
            .take(count).map { it.first }
}
