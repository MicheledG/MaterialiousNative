package it.micheledg.materialious.feed

import it.micheledg.materialious.feed.FeedConstants.DAY_MS
import it.micheledg.materialious.feed.FeedConstants.MINUTE_MS
import kotlin.math.max
import kotlin.math.min

data class WatchSignal(
    val channelId: String,
    val title: String,
    val keywords: List<String> = emptyList(),
    val watchedSeconds: Double,
    val durationSeconds: Double,
)

/** Folds playback, likes, clicks and impressions into a profile; every function returns a new one. */
object Signals {
    private fun minutes(ms: Long) = Math.floorDiv(ms, MINUTE_MS)

    /** Bigram tokens (containing a space) already present in the profile. */
    fun knownBigrams(p: Profile): Set<String> = p.topics.keys.filterTo(HashSet()) { ' ' in it }

    /** [watchedFrom] is the channel of a watched video: it adds one video and its hash. Likes add weight only. */
    private fun addTopic(topics: MutableMap<String, MutableMap<String, TopicEntry>>, dev: String, token: String, weight: Double, now: Long, watchedFrom: String? = null) {
        val devs = topics.getOrPut(token) { LinkedHashMap() }
        val cur = devs[dev]
        val f = if (cur != null) Maths.decay(now - cur.updatedAtMin * MINUTE_MS) else 1.0
        // A legacy entry becomes a tracked one from its own lower bound.
        val videos = when {
            cur == null -> 0L
            cur.videos == null -> kotlin.math.ceil(cur.weight - 1e-9).toLong()
            else -> cur.videos
        }
        val hashes = ArrayList(if (cur?.videos != null) cur.channelHashes else emptyList())
        if (watchedFrom != null) {
            val h = Profiles.channelHash(watchedFrom)
            if (hashes.size < FeedConstants.TOPIC_CHANNEL_HASHES && h !in hashes) hashes.add(h)
        }
        devs[dev] = TopicEntry(
            Maths.r3((if (cur != null) cur.weight * f else 0.0) + weight), minutes(now),
            videos + if (watchedFrom != null) 1 else 0, hashes,
        )
    }

    private fun mutableTopics(p: Profile): MutableMap<String, MutableMap<String, TopicEntry>> =
        p.topics.mapValuesTo(LinkedHashMap()) { LinkedHashMap(it.value) }

    private fun bump(
        channels: MutableMap<String, MutableMap<String, ChannelEntry>>,
        dev: String, channelId: String, now: Long, dn: Double, dc: Double, dl: Double, watchedAt: Long?,
    ) {
        val s = channels.getOrPut(channelId) { LinkedHashMap() }
        val cur = s[dev]
        val f = if (cur != null) Maths.decay(now - cur.updatedAtMin * MINUTE_MS) else 1.0
        val lw = max(cur?.lastWatchedDay ?: 0L, if (watchedAt == null) 0L else Math.floorDiv(watchedAt, DAY_MS))
        s[dev] = ChannelEntry(
            Maths.r3((if (cur != null) cur.n * f else 0.0) + dn),
            Maths.r3((if (cur != null) cur.c * f else 0.0) + dc),
            Maths.r3((if (cur != null) cur.l * f else 0.0) + dl),
            lw, minutes(now), cur?.impressions ?: 0, cur?.clicks ?: 0,
        )
    }

    private fun mutableChannels(p: Profile): MutableMap<String, MutableMap<String, ChannelEntry>> =
        p.channels.mapValuesTo(LinkedHashMap()) { LinkedHashMap(it.value) }

    /** completion = watched / duration capped at 1; null when the watch is ignored. */
    fun completionOf(watchedSeconds: Double, durationSeconds: Double): Double? {
        if (!(durationSeconds > 0) || !(watchedSeconds >= FeedConstants.WATCH_MIN_SECONDS)) return null
        return min(1.0, watchedSeconds / durationSeconds)
    }

    fun recordWatch(p: Profile, dev: String, now: Long, w: WatchSignal): Profile {
        val completion = completionOf(w.watchedSeconds, w.durationSeconds)
        if (completion == null || w.channelId.isEmpty()) return p
        val channels = mutableChannels(p)
        bump(channels, dev, w.channelId, now, 1.0, completion, 0.0, now)
        val topics = mutableTopics(p)
        for (t in Topics.tokenize((listOf(w.title) + w.keywords).joinToString(" "), knownBigrams(p))) addTopic(topics, dev, t, completion, now, w.channelId)
        return p.copy(channels = channels, topics = topics)
    }

    fun recordLike(p: Profile, dev: String, now: Long, channelId: String, title: String): Profile {
        val channels = mutableChannels(p)
        bump(channels, dev, channelId, now, 0.0, 0.0, 1.0, null)
        val topics = mutableTopics(p)
        for (t in Topics.tokenize(title, knownBigrams(p))) addTopic(topics, dev, t, FeedConstants.LIKE_TOPIC_WEIGHT, now)
        return p.copy(channels = channels, topics = topics)
    }

    /**
     * "Not interested" in a video: the video is hidden, the channel is pushed down a step (anything above Less often becomes
     * Less often; a second one on a channel already there makes it Never on Home), and every topic of the title the profile
     * already knows loses NOT_INTERESTED_TOPIC_SHARE of its weight, and at least NOT_INTERESTED_TOPIC_PENALTY, on this
     * device. A topic the profile has never seen is left alone.
     */
    fun recordNotInterested(p: Profile, dev: String, now: Long, videoId: String, channelId: String, title: String, keywords: List<String> = emptyList()): Profile {
        var out = Profiles.setHidden(p, HiddenKind.Videos, videoId, true, now)
        if (channelId.isNotEmpty()) {
            val before = Profiles.priorityOf(out, channelId)
            out = Profiles.setPriority(out, channelId, if (before == Priority.Normal || before == Priority.More) Priority.Less else Priority.Never, now)
        }
        return withTopicWeight(out, dev, now, title, keywords) {
            -max(FeedConstants.NOT_INTERESTED_TOPIC_PENALTY, FeedConstants.NOT_INTERESTED_TOPIC_SHARE * it)
        }
    }

    /** "Don't recommend channel": Never on Home at once, and listed among the hidden channels so a reset brings it back. */
    fun recordDontRecommend(p: Profile, now: Long, channelId: String): Profile {
        if (channelId.isEmpty()) return p
        return Profiles.setPriority(Profiles.setHidden(p, HiddenKind.Channels, channelId, true, now), channelId, Priority.Never, now)
    }

    /** Takes back a "Not interested": the video shows again, the channel returns to [before], the topics get their weight back. */
    fun undoNotInterested(p: Profile, dev: String, now: Long, videoId: String, channelId: String, title: String, before: Priority, keywords: List<String> = emptyList()): Profile {
        var out = Profiles.setHidden(p, HiddenKind.Videos, videoId, false, now)
        if (channelId.isNotEmpty()) out = Profiles.setPriority(out, channelId, before, now)
        // The share was taken from the weight before: what is left is (1 - share) of it.
        val back = FeedConstants.NOT_INTERESTED_TOPIC_SHARE / (1 - FeedConstants.NOT_INTERESTED_TOPIC_SHARE)
        return withTopicWeight(out, dev, now, title, keywords) { max(FeedConstants.NOT_INTERESTED_TOPIC_PENALTY, back * it) }
    }

    /** Adds [change] of its present weight to every token of the title that the profile already holds. */
    private fun withTopicWeight(p: Profile, dev: String, now: Long, title: String, keywords: List<String>, change: (Double) -> Double): Profile {
        val topics = mutableTopics(p)
        val weights = Profiles.topicWeights(p, now)
        for (t in Topics.tokenize((listOf(title) + keywords).joinToString(" "), knownBigrams(p))) if (t in topics) addTopic(topics, dev, t, change(weights[t] ?: 0.0), now)
        return p.copy(topics = topics)
    }

    private fun counter(channels: MutableMap<String, MutableMap<String, ChannelEntry>>, dev: String, channelId: String, now: Long, edit: (ChannelEntry) -> ChannelEntry) {
        val s = channels.getOrPut(channelId) { LinkedHashMap() }
        val cur = s[dev] ?: ChannelEntry(0.0, 0.0, 0.0, 0, minutes(now), 0, 0)
        s[dev] = edit(cur)
    }

    fun recordClick(p: Profile, dev: String, now: Long, channelId: String): Profile {
        val channels = mutableChannels(p)
        counter(channels, dev, channelId, now) { it.copy(clicks = it.clicks + 1) }
        return p.copy(channels = channels)
    }

    /** One entry per counted impression. */
    fun recordImpressions(p: Profile, dev: String, now: Long, channelIds: List<String>): Profile {
        if (channelIds.isEmpty()) return p
        val channels = mutableChannels(p)
        for (id in channelIds) counter(channels, dev, id, now) { it.copy(impressions = it.impressions + 1) }
        return p.copy(channels = channels)
    }
}

/**
 * Impression state machine. A card counts once per session when it has been at least half visible
 * for a second without interruption. Feed it visibility reports.
 */
class ImpressionTracker {
    private val since = HashMap<String, Long>()
    private val counted = HashSet<String>()

    /** True when this report completes an impression. */
    fun report(videoId: String, ratio: Double, nowMs: Long): Boolean {
        if (videoId in counted) return false
        if (ratio < FeedConstants.IMPRESSION_MIN_RATIO) {
            since.remove(videoId)
            return false
        }
        val start = since[videoId]
        if (start == null) {
            since[videoId] = nowMs
            return false
        }
        if (nowMs - start >= FeedConstants.IMPRESSION_MIN_MS) {
            since.remove(videoId)
            counted.add(videoId)
            return true
        }
        return false
    }
}
