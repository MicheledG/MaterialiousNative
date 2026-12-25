package it.micheledg.materialious.feed

/**
 * Topic chips: the strongest topics seen in at least 3 watched videos from at least 2 channels,
 * bigrams first, each sharing no word with a stronger one ("fisica quantistica" leaves out "quantistica spiegata"),
 * then the unigrams no chosen bigram holds. Fewer than 2 eligible topics: none.
 */
object Chips {
    const val MAX = 8

    fun topicChips(profile: Profile, now: Long, max: Int = MAX): List<String> {
        val weights = Profiles.topicWeights(profile, now).entries.filter {
            if (Topics.isWeakTopic(it.key) || Topics.isFillerPair(it.key)) return@filter false
            val s = Profiles.topicSupport(profile, it.key)
            s.videos >= FeedConstants.CHIP_MIN_VIDEOS && s.channels >= FeedConstants.CHIP_MIN_CHANNELS
        }
        if (weights.size < FeedConstants.CHIP_MIN_TOPICS) return emptyList()
        val order = compareByDescending<Map.Entry<String, Double>> { it.value }.thenBy { it.key }
        val bigrams = weights.filter { ' ' in it.key }.sortedWith(order)
        val unigrams = weights.filter { ' ' !in it.key }.sortedWith(order)
        val out = ArrayList<String>()
        val used = HashSet<String>()
        for (b in bigrams) {
            if (out.size >= max) return out
            val words = b.key.split(' ')
            if (words.any { it in used }) continue
            out.add(b.key)
            used.addAll(words)
        }
        for (u in unigrams) {
            if (out.size >= max) break
            if (u.key in used) continue
            out.add(u.key)
        }
        return out
    }

    private val DIGIT = Regex("\\p{N}")
    private val DIGITS_ONLY = Regex("\\p{N}+")

    /**
     * The word that goes with a topic most often, in the title or the channel's name, among the [videos] (title to
     * channel) the viewer watched or follows ("formula" for "grand prix"); null when none stands out. A short word
     * counts when it holds a digit ("f1").
     */
    fun companion(topic: String, videos: Collection<Pair<String, String>>): String? {
        val own = topic.split(' ')
        val counts = HashMap<String, Int>()
        var held = 0
        for ((title, author) in videos) {
            val inTitle = Topics.words(title)
            if (!Topics.containsPhrase(inTitle.joinToString(" "), topic)) continue
            held++
            for (w in (inTitle + Topics.words(author)).toSet()) {
                if (w in own || DIGITS_ONLY.matches(w) || Topics.isWeakTopic(w)) continue
                if (w.length < 3 && !(w.length == 2 && DIGIT.containsMatchIn(w))) continue
                counts.merge(w, 1, Int::plus)
            }
        }
        val best = counts.entries.sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }.thenBy { it.key }).firstOrNull() ?: return null
        val telling = best.value >= FeedConstants.TOPIC_COMPANION_MIN_TITLES && best.value >= held * FeedConstants.TOPIC_COMPANION_MIN_SHARE
        return if (telling) best.key else null
    }

    /** What to search for a topic: with its companion, so that "grand prix" does not find any prize. */
    fun query(topic: String, videos: Collection<Pair<String, String>>): String = companion(topic, videos)?.let { "$topic $it" } ?: topic

    /** Does a video found outside the subscriptions carry the topic's companion too? */
    fun carries(title: String, author: String, companion: String): Boolean = companion in Topics.words("$title $author")

    fun label(token: String): String =
        token.split(' ').joinToString(" ") { w -> w.replaceFirstChar { it.uppercase() } }

    fun matches(c: Candidate, topic: String, profile: Profile): Boolean =
        topic in Topics.tokenize((listOf(c.title) + c.keywords).joinToString(" "), Signals.knownBigrams(profile))

    /** [next] with the chips already on screen in the order they had: a chip never moves under a finger. */
    fun steady(shown: List<String>, next: List<String>): List<String> = shown.filter { it in next } + next.filter { it !in shown }
}
