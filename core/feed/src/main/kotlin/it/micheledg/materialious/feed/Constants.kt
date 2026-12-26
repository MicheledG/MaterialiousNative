package it.micheledg.materialious.feed

/**
 * Every tunable of the feed engine. The values are part of the spec (the web fork's
 * `docs/home-feed-engine.md`); the golden vectors fail when one drifts.
 */
object FeedConstants {
    const val DAY_MS = 86_400_000L
    const val MINUTE_MS = 60_000L

    const val AFFINITY_HALF_LIFE_DAYS = 90.0
    const val FRESHNESS_HALF_LIFE_DAYS = 3.0
    const val FRESHNESS_UNKNOWN = 0.35
    const val FRESHNESS_FLOOR = 0.05
    const val SUBS_UNSEEN_BOOST = 0.2

    const val WATCH_MIN_SECONDS = 10.0
    const val TAKEOUT_COMPLETION = 0.7

    const val IMPRESSION_MIN_RATIO = 0.5
    const val IMPRESSION_MIN_MS = 1000L

    const val AFFINITY_K = 8.0
    const val LIKE_AFFINITY = 2.0
    const val LIKE_TOPIC_WEIGHT = 1.0

    const val CTR_PRIOR_CLICKS = 1.0
    const val CTR_PRIOR_IMPRESSIONS = 5.0
    const val CTR_FACTOR_MIN = 0.2
    const val CTR_FACTOR_MAX = 1.25

    const val AFFINITY_SCALE = 0.85

    const val FOLLOW_TOPIC_FACTOR = 1.5
    const val TOPIC_BOOST_MAX = 0.5
    const val TOPIC_SIM_SATURATION = 1.0
    const val TOPIC_REASON_MIN_SIM = 0.5

    const val DISCOVERY_DEFAULT = 30
    const val DISCOVERY_PERMILLE_PER_POINT = 5
    const val MMR_LAMBDA_MAX = 0.85
    const val MMR_LAMBDA_PER_POINT = 0.003

    const val CANDIDATE_CAP = 600
    /** A suggestion ages slower than a followed channel's upload: a good explainer is still good next month. */
    const val DISCOVER_HALF_LIFE_DAYS = 30.0
    const val DISCOVER_FRESHNESS_FLOOR = 0.2
    /**
     * Evidence of interest in a video from outside the subscriptions, in [0, 1): the best of the channel's affinity
     * and of these weights. Below EVIDENCE_MIN the video is not shown at all: popularity is not a reason. A viewer who
     * raises the discovery setting above its default lowers the bar, down to none at 100.
     */
    const val EVIDENCE_MIN = 0.3
    /** Times topicSim: one strong topic is not enough, two are. */
    const val EVIDENCE_TOPIC = 0.6
    /** The title shares one, or two or more, telling words with the watched video it is related to. */
    const val EVIDENCE_SEED_ONE = 0.35
    const val EVIDENCE_SEED_TWO = 0.55
    /** Two or more watched videos lead to it. */
    const val EVIDENCE_SEEDS = 0.5
    /** A Takeout channel's upload older than this is not news from it. */
    const val TAKEOUT_MAX_AGE_DAYS = 30
    /** Videos of one channel outside the subscriptions in the whole list. */
    const val OUTSIDE_CHANNEL_MAX = 2
    /** A card shown this often without being opened starts to lose score, by SEEN_FACTOR for each time more. */
    const val SEEN_FREE = 2
    const val SEEN_FACTOR = 0.6
    /** Half-life of a watched video as a seed for related lists, in days. */
    const val SEED_HALF_LIFE_DAYS = 7.0
    const val DEFAULT_LIMIT = 100
    const val CHANNEL_CAP_WINDOW = 20
    const val CHANNEL_CAP = 2
    const val DIGEST_MAX_SHELVES = 2
    const val MAX_LIVE = 1
    /** Discovery quality floor: a stranger's video needs this many views... */
    const val DISCOVERY_MIN_VIEWS = 1000L
    /** ...and, while it is younger than [DISCOVERY_FRESH_MS], this many. */
    const val DISCOVERY_FRESH_MS = DAY_MS
    const val DISCOVERY_FRESH_MIN_VIEWS = 300L
    /** A title with this many hashtags, or a hashtag share of its words above [SPAM_HASHTAG_SHARE], is spam. */
    const val SPAM_HASHTAGS_MIN = 3
    const val SPAM_HASHTAG_SHARE = 0.4
    /** Weight taken from each known topic of a video the viewer is not interested in. */
    const val NOT_INTERESTED_TOPIC_PENALTY = 0.5
    /** ...or this share of what the topic weighs, when that is more. */
    const val NOT_INTERESTED_TOPIC_SHARE = 0.25
    const val WATCHED_DROP = 0.9

    const val CONTINUE_MIN = 0.05
    const val CONTINUE_MAX = 0.9
    /** A very long video stays on the shelf by time: this much watched is enough... */
    const val CONTINUE_MIN_SECONDS = 600
    /** ...and past [CONTINUE_MAX] it is finished only with less than this left. */
    const val CONTINUE_END_SECONDS = 600
    const val CONTINUE_LIMIT = 10
    const val BECAUSE_SHELVES = 2
    const val BECAUSE_MIN_ITEMS = 3
    const val BECAUSE_MAX_ITEMS = 8
    const val BECAUSE_SEED_MIN_COMPLETION = 0.5
    const val DIGEST_MIN_UPLOADS = 6
    const val DIGEST_WINDOW_DAYS = 7
    const val DIGEST_MAX_ITEMS = 12
    const val EXPLORE_MIN_DISCOVERY = 50
    const val EXPLORE_MIN_ITEMS = 4
    const val EXPLORE_MAX_ITEMS = 8

    const val CHIP_MIN_VIDEOS = 3
    const val CHIP_MIN_CHANNELS = 2
    const val CHIP_MIN_TOPICS = 2
    /** A word joins a topic's search when it is in this many watched titles with the topic, and in this share of them. */
    const val TOPIC_COMPANION_MIN_TITLES = 3
    const val TOPIC_COMPANION_MIN_SHARE = 0.4
    const val TOPIC_CHANNEL_HASHES = 2

    const val MAX_CHANNELS = 500
    const val MAX_TOPICS = 300
    const val MAX_PROFILE_BYTES = 60_000
    const val KEYVALUE_CHUNK = 2000
    const val TOPICS_PER_TITLE = 12
    const val BIGRAM_MIN_COUNT = 3
    const val HISTORY_SEED_MAX = 200
    const val TAKEOUT_DEVICE = "tk"

    fun affinityBase(s: Source): Double = when (s) {
        Source.Subscription -> 0.15
        else -> 0.05
    }

    fun sourceBoost(s: Source): Double = when (s) {
        Source.Subscription -> 1.0
        Source.TakeoutChannel -> 0.6
        Source.RelatedRecent, Source.RelatedLiked -> 0.8
        Source.Trending -> 0.5
        Source.Popular -> 0.4
    }

    fun priorityFactor(p: Priority): Double = when (p) {
        Priority.More -> 1.6
        Priority.Normal -> 1.0
        Priority.Less -> 0.4
        Priority.Never -> 0.0
    }
}
