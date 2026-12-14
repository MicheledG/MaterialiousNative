package it.micheledg.materialious.app.ui

import it.micheledg.materialious.feed.Chips
import it.micheledg.materialious.feed.Profile

/** The topic chips of Home: what the profile has learned the viewer watches most (the engine's chip spec). */
object HomeTopics {
    const val MAX = Chips.MAX

    fun top(profile: Profile, now: Long, max: Int = MAX): List<String> = Chips.topicChips(profile, now, max)

    /** "formula one" as "Formula One". */
    fun title(token: String): String = Chips.label(token)
}
