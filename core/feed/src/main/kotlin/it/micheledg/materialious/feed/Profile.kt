package it.micheledg.materialious.feed

import it.micheledg.materialious.feed.FeedConstants.DAY_MS
import it.micheledg.materialious.feed.FeedConstants.MINUTE_MS
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.longOrNull
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

enum class Priority(val wire: String) {
    More("more"), Normal("normal"), Less("less"), Never("never");

    companion object {
        fun of(wire: String?): Priority = entries.firstOrNull { it.wire == wire } ?: Normal
    }
}

/** Last-writer-wins register: a value and the ms timestamp of its write. */
data class Reg<T>(val value: T, val at: Long)

data class Group(val name: String, val channelIds: List<String>)

/**
 * One device's numbers for one channel, written only by that device. `n`, `c`, `l` are decayed
 * counters as of [updatedAtMin]; [impressions] and [clicks] are G-counters (merge = max).
 */
data class ChannelEntry(
    val n: Double,
    val c: Double,
    val l: Double,
    val lastWatchedDay: Long,
    val updatedAtMin: Long,
    val impressions: Long,
    val clicks: Long,
)

/**
 * One device's numbers for one topic. [videos] counts the watched videos that contributed the topic
 * and [channelHashes] holds up to TOPIC_CHANNEL_HASHES distinct [Profiles.channelHash] values.
 * [videos] null marks a legacy entry stored before support was tracked (two numbers in JSON).
 */
data class TopicEntry(
    val weight: Double,
    val updatedAtMin: Long,
    val videos: Long? = null,
    val channelHashes: List<Long> = emptyList(),
)

/** How widely a topic is backed: watched videos over all devices, distinct channels. */
data class TopicSupport(val videos: Long, val channels: Int)

data class Prefs(
    val priority: Map<String, Reg<Priority>> = emptyMap(),
    val groups: Map<String, Reg<Group?>> = emptyMap(),
    val discovery: Reg<Int>? = null,
    val follow: Map<String, Reg<Boolean>> = emptyMap(),
    val block: Map<String, Reg<Boolean>> = emptyMap(),
    val hiddenVideos: Map<String, Reg<Boolean>> = emptyMap(),
    val hiddenChannels: Map<String, Reg<Boolean>> = emptyMap(),
)

data class Profile(
    val channels: Map<String, Map<String, ChannelEntry>> = emptyMap(),
    /** token -> device id -> accumulator. */
    val topics: Map<String, Map<String, TopicEntry>> = emptyMap(),
    val prefs: Prefs = Prefs(),
    /** Reset epoch, a millisecond timestamp; 0 is absent. The higher epoch wins a merge and the lower side's counters and topics are dropped. */
    val epoch: Long = 0,
    /** Minute (since epoch) the app's own watch history seeded this profile; 0 is never. A seeded profile is not seeded again; merged by max. */
    val seeded: Long = 0,
) {
    companion object {
        val EMPTY = Profile()
    }
}

data class ChannelView(val n: Double, val c: Double, val l: Double, val lastWatched: Long, val imp: Double, val clk: Double) {
    companion object {
        val NONE = ChannelView(0.0, 0.0, 0.0, 0, 0.0, 0.0)
    }
}

data class GroupInfo(val id: String, val name: String, val channelIds: List<String>)

object Maths {
    /** Round to 3 decimals, half up. Stored numbers are always rounded. */
    fun r3(x: Double): Double = floor(x * 1000 + 0.5) / 1000
    fun round6(x: Double): Double = floor(x * 1e6 + 0.5) / 1e6

    /** 0.5 ^ (ageMs / halfLife). */
    fun decay(ageMs: Long, halfLifeDays: Double = FeedConstants.AFFINITY_HALF_LIFE_DAYS): Double {
        if (ageMs <= 0) return 1.0
        return 0.5.pow(ageMs.toDouble() / (halfLifeDays * DAY_MS))
    }
}

object Profiles {
    fun channelView(p: Profile, id: String, now: Long): ChannelView {
        val s = p.channels[id] ?: return ChannelView.NONE
        var n = 0.0
        var c = 0.0
        var l = 0.0
        var lw = 0L
        var imp = 0.0
        var clk = 0.0
        for (dev in s.keys.sorted()) {
            val e = s.getValue(dev)
            val f = Maths.decay(now - e.updatedAtMin * MINUTE_MS)
            n += e.n * f
            c += e.c * f
            l += e.l * f
            lw = max(lw, e.lastWatchedDay * DAY_MS)
            imp += e.impressions
            clk += e.clicks
        }
        return ChannelView(n, c, l, lw, imp, clk)
    }

    fun affinityRaw(v: ChannelView): Double {
        val avg = if (v.n > 0) min(1.0, v.c / v.n) else 0.0
        return v.n * (0.5 + 0.5 * avg) + FeedConstants.LIKE_AFFINITY * v.l
    }

    /** Affinity in [0, 1): raw / (raw + K). */
    fun affinityNorm(v: ChannelView): Double {
        if (v.n <= 0 && v.l <= 0) return 0.0
        val raw = affinityRaw(v)
        return raw / (raw + FeedConstants.AFFINITY_K)
    }

    /** Profile-wide Bayesian click-through rate. */
    fun meanCtr(p: Profile, now: Long): Double {
        var clk = 0.0
        var imp = 0.0
        for (id in p.channels.keys.sorted()) {
            val v = channelView(p, id, now)
            clk += v.clk
            imp += v.imp
        }
        return (clk + 1) / (imp + 5)
    }

    /** FNV-1a 32 bit over the UTF-8 bytes of a channel id, unsigned. */
    fun channelHash(channelId: String): Long {
        var h = 0x811c9dc5L
        for (b in channelId.toByteArray(Charsets.UTF_8)) {
            h = h xor (b.toLong() and 0xff)
            h = (h * 0x01000193L) and 0xffffffffL
        }
        return h
    }

    /**
     * Videos summed over devices and the union of channel hashes. A legacy entry counts
     * ceil(weight) videos and stands for CHIP_MIN_CHANNELS channels.
     */
    fun topicSupport(p: Profile, token: String): TopicSupport {
        var videos = 0L
        var legacy = false
        val hashes = HashSet<Long>()
        for (dev in p.topics[token].orEmpty().keys.sorted()) {
            val e = p.topics.getValue(token).getValue(dev)
            if (e.videos == null) {
                legacy = true
                videos += kotlin.math.ceil(e.weight - 1e-9).toLong()
            } else {
                videos += e.videos
                hashes.addAll(e.channelHashes)
            }
        }
        return TopicSupport(videos, hashes.size + if (legacy) FeedConstants.CHIP_MIN_CHANNELS else 0)
    }

    fun topicWeights(p: Profile, now: Long): Map<String, Double> {
        val out = HashMap<String, Double>()
        for (token in p.topics.keys.sorted()) {
            val devs = p.topics.getValue(token)
            var w = 0.0
            for (dev in devs.keys.sorted()) {
                val e = devs.getValue(dev)
                w += e.weight * Maths.decay(now - e.updatedAtMin * MINUTE_MS)
            }
            if (w > 0) out[token] = w
        }
        return out
    }

    // ---- prefs ----

    fun priorityOf(p: Profile, channelId: String): Priority = p.prefs.priority[channelId]?.value ?: Priority.Normal
    fun discoveryOf(p: Profile): Int = p.prefs.discovery?.value ?: FeedConstants.DISCOVERY_DEFAULT

    fun activeGroups(p: Profile): List<GroupInfo> =
        p.prefs.groups.keys.sorted().mapNotNull { id -> p.prefs.groups.getValue(id).value?.let { GroupInfo(id, it.name, it.channelIds) } }

    fun activePhrases(p: Profile, kind: PhraseKind): List<String> {
        val m = if (kind == PhraseKind.Follow) p.prefs.follow else p.prefs.block
        return m.keys.sorted().filter { m.getValue(it).value }
    }

    fun isHidden(p: Profile, kind: HiddenKind, id: String): Boolean =
        (if (kind == HiddenKind.Videos) p.prefs.hiddenVideos else p.prefs.hiddenChannels)[id]?.value == true

    fun setPriority(p: Profile, channelId: String, priority: Priority, now: Long): Profile =
        p.copy(prefs = p.prefs.copy(priority = p.prefs.priority + (channelId to Reg(priority, now))))

    fun setDiscovery(p: Profile, value: Int, now: Long): Profile =
        p.copy(prefs = p.prefs.copy(discovery = Reg(value.coerceIn(0, 100), now)))

    fun upsertGroup(p: Profile, id: String, group: Group, now: Long): Profile =
        p.copy(prefs = p.prefs.copy(groups = p.prefs.groups + (id to Reg<Group?>(group.copy(channelIds = group.channelIds.toList()), now))))

    fun deleteGroup(p: Profile, id: String, now: Long): Profile =
        p.copy(prefs = p.prefs.copy(groups = p.prefs.groups + (id to Reg<Group?>(null, now))))

    fun setTopicPref(p: Profile, kind: PhraseKind, phrase: String, on: Boolean, now: Long): Profile {
        val key = Topics.normalizePhrase(phrase)
        if (key.isEmpty()) return p
        return if (kind == PhraseKind.Follow) p.copy(prefs = p.prefs.copy(follow = p.prefs.follow + (key to Reg(on, now))))
        else p.copy(prefs = p.prefs.copy(block = p.prefs.block + (key to Reg(on, now))))
    }

    fun setHidden(p: Profile, kind: HiddenKind, id: String, on: Boolean, now: Long): Profile =
        if (kind == HiddenKind.Videos) p.copy(prefs = p.prefs.copy(hiddenVideos = p.prefs.hiddenVideos + (id to Reg(on, now))))
        else p.copy(prefs = p.prefs.copy(hiddenChannels = p.prefs.hiddenChannels + (id to Reg(on, now))))

    // ---- merge ----

    private fun <T> regWins(a: Reg<T>, b: Reg<T>, json: (T) -> JsonElement): Boolean {
        if (a.at != b.at) return a.at > b.at
        return CanonicalJson.write(json(a.value)) >= CanonicalJson.write(json(b.value))
    }

    private fun <T> mergeRegs(a: Map<String, Reg<T>>, b: Map<String, Reg<T>>, json: (T) -> JsonElement): Map<String, Reg<T>> {
        val out = LinkedHashMap<String, Reg<T>>()
        for (k in a.keys + b.keys) {
            val x = a[k]
            val y = b[k]
            out[k] = if (x != null && y != null) (if (regWins(x, y, json)) x else y) else (x ?: y)!!
        }
        return out
    }

    private fun mergeChannel(a: Map<String, ChannelEntry>, b: Map<String, ChannelEntry>): Map<String, ChannelEntry> {
        val out = LinkedHashMap<String, ChannelEntry>()
        for (d in a.keys + b.keys) {
            val x = a[d]
            val y = b[d]
            if (x == null || y == null) {
                out[d] = (x ?: y)!!
                continue
            }
            val base = if (x.updatedAtMin != y.updatedAtMin) {
                if (x.updatedAtMin > y.updatedAtMin) x else y
            } else if (CanonicalJson.write(ProfileJson.entry(x)) >= CanonicalJson.write(ProfileJson.entry(y))) x else y
            out[d] = base.copy(impressions = max(x.impressions, y.impressions), clicks = max(x.clicks, y.clicks))
        }
        return out
    }

    private fun mergeTopic(a: Map<String, TopicEntry>, b: Map<String, TopicEntry>): Map<String, TopicEntry> {
        val out = LinkedHashMap<String, TopicEntry>()
        for (d in a.keys + b.keys) {
            val x = a[d]
            val y = b[d]
            out[d] = if (x != null && y != null) {
                if (x.updatedAtMin != y.updatedAtMin) {
                    if (x.updatedAtMin > y.updatedAtMin) x else y
                } else if (CanonicalJson.write(ProfileJson.topic(x)) >= CanonicalJson.write(ProfileJson.topic(y))) x else y
            } else (x ?: y)!!
        }
        return out
    }

    /** Commutative, associative, idempotent merge of two profiles. */
    fun merge(a: Profile, b: Profile): Profile {
        val epoch = maxOf(a.epoch, b.epoch)
        // A side behind the winning epoch contributes no counters and no topics.
        val ca = if (a.epoch == epoch) a.channels else emptyMap()
        val cb = if (b.epoch == epoch) b.channels else emptyMap()
        val ta = if (a.epoch == epoch) a.topics else emptyMap()
        val tb = if (b.epoch == epoch) b.topics else emptyMap()
        val channels = LinkedHashMap<String, Map<String, ChannelEntry>>()
        for (id in ca.keys + cb.keys) channels[id] = mergeChannel(ca[id].orEmpty(), cb[id].orEmpty())
        val topics = LinkedHashMap<String, Map<String, TopicEntry>>()
        for (t in ta.keys + tb.keys) topics[t] = mergeTopic(ta[t].orEmpty(), tb[t].orEmpty())
        val pa = a.prefs
        val pb = b.prefs
        val bool: (Boolean) -> JsonElement = { JsonPrimitive(it) }
        return Profile(
            channels, topics,
            Prefs(
                priority = mergeRegs(pa.priority, pb.priority) { JsonPrimitive(it.wire) },
                groups = mergeRegs(pa.groups, pb.groups) { ProfileJson.group(it) },
                discovery = if (pa.discovery != null && pb.discovery != null) {
                    if (regWins(pa.discovery, pb.discovery) { JsonPrimitive(it) }) pa.discovery else pb.discovery
                } else pa.discovery ?: pb.discovery,
                follow = mergeRegs(pa.follow, pb.follow, bool),
                block = mergeRegs(pa.block, pb.block, bool),
                hiddenVideos = mergeRegs(pa.hiddenVideos, pb.hiddenVideos, bool),
                hiddenChannels = mergeRegs(pa.hiddenChannels, pb.hiddenChannels, bool),
            ),
            epoch,
            maxOf(a.seeded, b.seeded),
        )
    }

    /** Forgets what was learned (counters and topics), keeps the explicit prefs, and starts a new epoch. */
    fun resetLearning(p: Profile, now: Long): Profile =
        p.copy(channels = emptyMap(), topics = emptyMap(), epoch = maxOf(now, p.epoch + 1))

    // ---- serializer ----

    /** Keep the best channels and topics. */
    fun trim(p: Profile, now: Long, maxChannels: Int = FeedConstants.MAX_CHANNELS, maxTopics: Int = FeedConstants.MAX_TOPICS): Profile {
        var channels = p.channels
        if (channels.size > maxChannels) {
            class Rank(val id: String, val raw: Double, val act: Double)
            val ranked = channels.keys.map { id ->
                val v = channelView(p, id, now)
                Rank(id, affinityRaw(v), v.imp + v.clk)
            }.sortedWith { x, y ->
                val d1 = y.raw - x.raw
                val d2 = y.act - x.act
                when {
                    d1 != 0.0 -> if (d1 < 0) -1 else 1
                    d2 != 0.0 -> if (d2 < 0) -1 else 1
                    else -> x.id.compareTo(y.id)
                }
            }
            val keep = ranked.take(maxChannels).map { it.id }.toSet()
            channels = channels.filterKeys { it in keep }
        }
        var topics = p.topics
        if (topics.size > maxTopics) {
            val w = topicWeights(p, now)
            val ranked = topics.keys.sortedWith { x, y ->
                val d = (w[y] ?: 0.0) - (w[x] ?: 0.0)
                if (d != 0.0) (if (d < 0) -1 else 1) else x.compareTo(y)
            }
            val keep = ranked.take(maxTopics).toSet()
            topics = topics.filterKeys { it in keep }
        }
        return p.copy(channels = channels, topics = topics)
    }

    /** Trim, then shrink by 10 % steps until the canonical JSON fits the budget. */
    fun serialize(p: Profile, now: Long, maxBytes: Int = FeedConstants.MAX_PROFILE_BYTES): String {
        var channels = FeedConstants.MAX_CHANNELS
        var topics = FeedConstants.MAX_TOPICS
        while (true) {
            val text = CanonicalJson.write(ProfileJson.profile(trim(p, now, channels, topics)))
            if (text.length <= maxBytes || (channels == 0 && topics == 0)) return text
            channels = floor(channels * 0.9).toInt()
            topics = floor(topics * 0.9).toInt()
        }
    }

    fun parse(text: String): Profile = runCatching { ProfileJson.parseProfile(kotlinx.serialization.json.Json.parseToJsonElement(text)) }.getOrDefault(Profile.EMPTY)

    /** Like [parse], but null when [text] is not a profile of this version (a damaged copy), instead of an empty profile. */
    fun parseStrict(text: String): Profile? = runCatching {
        val root = kotlinx.serialization.json.Json.parseToJsonElement(text)
        if (((root as? JsonObject)?.get("v") as? JsonPrimitive)?.longOrNull != 1L) null else ProfileJson.parseProfile(root)
    }.getOrNull()

    fun splitChunks(text: String, size: Int = FeedConstants.KEYVALUE_CHUNK): List<String> = text.chunked(size)
    fun joinChunks(chunks: List<String>): String = chunks.joinToString("")
}

enum class PhraseKind { Follow, Block }
enum class HiddenKind { Videos, Channels }

/** Conversions between the profile and its JSON tree, the shape the TypeScript engine stores. */
object ProfileJson {
    private fun num(d: Double): JsonElement = JsonPrimitive(d)
    private fun num(l: Long): JsonElement = JsonPrimitive(l)

    fun entry(e: ChannelEntry): JsonElement =
        JsonArray(listOf(num(e.n), num(e.c), num(e.l), num(e.lastWatchedDay), num(e.updatedAtMin), num(e.impressions), num(e.clicks)))

    fun topic(e: TopicEntry): JsonElement =
        if (e.videos == null) JsonArray(listOf(num(e.weight), num(e.updatedAtMin)))
        else JsonArray(listOf(num(e.weight), num(e.updatedAtMin), num(e.videos)) + e.channelHashes.map { num(it) })

    fun group(g: Group?): JsonElement =
        if (g == null) JsonNull else JsonObject(mapOf("name" to JsonPrimitive(g.name), "channelIds" to JsonArray(g.channelIds.map { JsonPrimitive(it) })))

    private fun <T> regs(m: Map<String, Reg<T>>, v: (T) -> JsonElement): JsonElement =
        JsonObject(m.mapValues { (_, r) -> JsonArray(listOf(v(r.value), num(r.at))) })

    fun profile(p: Profile): JsonElement = JsonObject(
        (if (p.epoch > 0) mapOf("epoch" to JsonPrimitive(p.epoch)) else emptyMap()) +
            (if (p.seeded > 0) mapOf("seeded" to JsonPrimitive(p.seeded)) else emptyMap()) + mapOf(
            "v" to JsonPrimitive(1),
            "channels" to JsonObject(p.channels.mapValues { (_, devs) -> JsonObject(devs.mapValues { entry(it.value) }) }),
            "topics" to JsonObject(p.topics.mapValues { (_, devs) -> JsonObject(devs.mapValues { topic(it.value) }) }),
            "prefs" to JsonObject(
                mapOf(
                    "priority" to regs(p.prefs.priority) { JsonPrimitive(it.wire) },
                    "groups" to regs(p.prefs.groups) { group(it) },
                    "discovery" to (p.prefs.discovery?.let { JsonArray(listOf(JsonPrimitive(it.value), num(it.at))) } ?: JsonNull),
                    "follow" to regs(p.prefs.follow) { JsonPrimitive(it) },
                    "block" to regs(p.prefs.block) { JsonPrimitive(it) },
                    "hiddenVideos" to regs(p.prefs.hiddenVideos) { JsonPrimitive(it) },
                    "hiddenChannels" to regs(p.prefs.hiddenChannels) { JsonPrimitive(it) },
                ),
            ),
        ),
    )

    private fun JsonElement.d(): Double = (this as JsonPrimitive).doubleOrNull ?: 0.0
    private fun JsonElement.l(): Long = (this as JsonPrimitive).let { it.longOrNull ?: it.doubleOrNull?.toLong() ?: 0L }
    private fun JsonElement.obj(): JsonObject = this as? JsonObject ?: JsonObject(emptyMap())
    private fun JsonElement?.arr(): JsonArray? = this as? JsonArray

    private fun <T> readRegs(el: JsonElement?, v: (JsonElement) -> T?): Map<String, Reg<T>> {
        val out = LinkedHashMap<String, Reg<T>>()
        for ((k, r) in el?.obj().orEmpty()) {
            val a = r.arr() ?: continue
            if (a.size < 2) continue
            val value = v(a[0]) ?: continue
            out[k] = Reg(value, a[1].l())
        }
        return out
    }

    private fun readGroup(el: JsonElement): Group? {
        val o = el as? JsonObject ?: return null
        val name = (o["name"] as? JsonPrimitive)?.content ?: return null
        return Group(name, o["channelIds"].arr().orEmpty().mapNotNull { (it as? JsonPrimitive)?.content })
    }

    private fun JsonElement.finite(): Double? = (this as? JsonPrimitive)?.takeIf { !it.isString }?.doubleOrNull?.takeIf { it.isFinite() }
    private fun isCounter(e: JsonElement) = e.finite()?.let { it >= 0 && it == floor(it) } == true

    /** A channel entry as this engine writes it; a damaged copy may hold numbers glued from two entries. */
    private fun isChannelEntry(a: JsonArray) = a.size == 7 && a.take(3).all { e -> e.finite()?.let { it >= 0 } == true } && a.drop(3).all(::isCounter)
    private fun isTopicEntry(a: JsonArray) = a.size >= 2 && a[0].finite() != null && a.drop(1).all(::isCounter)

    /** Lenient reader: anything that is not a version 1 profile reads as empty. */
    fun parseProfile(root: JsonElement): Profile {
        val o = root as? JsonObject ?: return Profile.EMPTY
        if ((o["v"] as? JsonPrimitive)?.longOrNull != 1L) return Profile.EMPTY
        val channels = LinkedHashMap<String, Map<String, ChannelEntry>>()
        for ((id, devs) in o["channels"]?.obj().orEmpty()) {
            val m = LinkedHashMap<String, ChannelEntry>()
            for ((dev, e) in devs.obj()) {
                val a = e.arr() ?: continue
                if (!isChannelEntry(a)) continue
                m[dev] = ChannelEntry(a[0].d(), a[1].d(), a[2].d(), a[3].l(), a[4].l(), a[5].l(), a[6].l())
            }
            if (m.isNotEmpty()) channels[id] = m
        }
        val topics = LinkedHashMap<String, Map<String, TopicEntry>>()
        for ((t, devs) in o["topics"]?.obj().orEmpty()) {
            val m = LinkedHashMap<String, TopicEntry>()
            for ((dev, e) in devs.obj()) {
                val a = e.arr() ?: continue
                if (!isTopicEntry(a)) continue
                m[dev] = if (a.size < 3) TopicEntry(a[0].d(), a[1].l())
                else TopicEntry(a[0].d(), a[1].l(), a[2].l(), a.drop(3).map { it.l() })
            }
            if (m.isNotEmpty()) topics[t] = m
        }
        val pr = o["prefs"]?.obj() ?: JsonObject(emptyMap())
        val bool: (JsonElement) -> Boolean? = { (it as? JsonPrimitive)?.booleanOrNull }
        val disc = pr["discovery"].arr()?.takeIf { it.size >= 2 }?.let { Reg(it[0].l().toInt().coerceIn(0, 100), it[1].l()) }
        return Profile(
            channels, topics,
            Prefs(
                priority = readRegs(pr["priority"]) { (it as? JsonPrimitive)?.content?.let(Priority::of) },
                groups = readGroupRegs(pr["groups"]),
                discovery = disc,
                follow = readRegs(pr["follow"], bool),
                block = readRegs(pr["block"], bool),
                hiddenVideos = readRegs(pr["hiddenVideos"], bool),
                hiddenChannels = readRegs(pr["hiddenChannels"], bool),
            ),
            (o["epoch"] as? JsonPrimitive)?.let { it.longOrNull ?: it.doubleOrNull?.toLong() }?.takeIf { it > 0 } ?: 0L,
            (o["seeded"] as? JsonPrimitive)?.let { it.longOrNull ?: it.doubleOrNull?.toLong() }?.takeIf { it > 0 } ?: 0L,
        )
    }

    private fun readGroupRegs(el: JsonElement?): Map<String, Reg<Group?>> {
        val out = LinkedHashMap<String, Reg<Group?>>()
        for ((k, r) in el?.obj().orEmpty()) {
            val a = r.arr() ?: continue
            if (a.size < 2) continue
            out[k] = Reg(readGroup(a[0]), a[1].l())
        }
        return out
    }
}

/** JSON with keys sorted by UTF-16 code unit, no whitespace, every char above U+007F as `\uXXXX`. */
object CanonicalJson {
    fun write(el: JsonElement): String = StringBuilder().also { write(el, it) }.toString()

    private fun write(el: JsonElement, sb: StringBuilder) {
        when (el) {
            is JsonNull -> sb.append("null")
            is JsonPrimitive -> when {
                el.isString -> str(el.content, sb)
                el.content == "true" || el.content == "false" -> sb.append(el.content)
                else -> sb.append(number(el.content.toDouble()))
            }
            is JsonArray -> {
                sb.append('[')
                el.forEachIndexed { i, e -> if (i > 0) sb.append(','); write(e, sb) }
                sb.append(']')
            }
            is JsonObject -> {
                sb.append('{')
                el.keys.sorted().forEachIndexed { i, k ->
                    if (i > 0) sb.append(',')
                    str(k, sb)
                    sb.append(':')
                    write(el.getValue(k), sb)
                }
                sb.append('}')
            }
        }
    }

    /** A number the way `JSON.stringify` prints it: whole values without a fraction. */
    fun number(d: Double): String {
        if (d == Math.rint(d) && Math.abs(d) < 1e15) return d.toLong().toString()
        val s = d.toString()
        return if (s.contains('E')) java.math.BigDecimal(s).toPlainString() else s
    }

    private fun str(s: String, sb: StringBuilder) {
        sb.append('"')
        for (ch in s) {
            when {
                ch == '"' -> sb.append("\\\"")
                ch == '\\' -> sb.append("\\\\")
                ch == '\b' -> sb.append("\\b")
                ch == '\u000C' -> sb.append("\\f")
                ch == '\n' -> sb.append("\\n")
                ch == '\r' -> sb.append("\\r")
                ch == '\t' -> sb.append("\\t")
                ch.code < 0x20 || ch.code >= 0x80 -> sb.append("\\u").append(ch.code.toString(16).padStart(4, '0'))
                else -> sb.append(ch)
            }
        }
        sb.append('"')
    }
}
