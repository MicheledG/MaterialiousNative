package it.micheledg.materialious.feed

import it.micheledg.materialious.feed.FeedConstants.DAY_MS
import it.micheledg.materialious.feed.FeedConstants.MINUTE_MS
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.io.InputStream
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.util.zip.ZipInputStream
import kotlin.math.max

data class HistoryEntry(val videoId: String, val title: String, val channelId: String, val channelName: String, val at: Long)
data class SubscriptionEntry(val channelId: String, val title: String)
data class LikedEntry(val videoId: String, val at: Long?)

data class TakeoutInput(val watchHistory: String? = null, val subscriptions: String? = null, val liked: String? = null)

data class TakeoutStats(val historyEntries: Int, val channels: Int, val subscriptions: Int, val liked: Int)

data class TakeoutSeed(
    /** Profile holding only the `tk` device entries. */
    val profile: Profile,
    val subscribedChannelIds: List<String>,
    val likedVideoIds: List<String>,
    val stats: TakeoutStats,
)

enum class TakeoutKind { WatchHistory, Subscriptions, Liked }

object Takeout {
    private val CHANNEL_ID = Regex("^UC[\\w-]{22}$")
    private val VIDEO_ID = Regex("^[\\w-]{11}$")
    private val VIDEO_URL_V = Regex("[?&]v=([\\w-]{11})(?:[&#]|\\z)")
    private val VIDEO_URL_SHORT = Regex("youtu\\.be/([\\w-]{11})(?:[?&#]|\\z)")
    private val CHANNEL_URL = Regex("/channel/(UC[\\w-]{22})")
    private val ISO_DATE = Regex("^\\d{4}-\\d{2}-\\d{2}")
    private val HTTP = Regex("^https?://")

    // ---- CSV ----

    /** RFC 4180 reader: quotes, escaped quotes, CRLF/LF, BOM. Empty lines are skipped. */
    fun parseCsv(text: String): List<List<String>> {
        val src = if (text.isNotEmpty() && text[0] == '﻿') text.substring(1) else text
        val rows = ArrayList<List<String>>()
        var row = ArrayList<String>()
        val cell = StringBuilder()
        var quoted = false
        var any = false
        fun endRow() {
            row.add(cell.toString())
            if (any || row.size > 1 || row[0] != "") rows.add(row)
            row = ArrayList()
            cell.setLength(0)
            any = false
        }
        var i = 0
        while (i < src.length) {
            val ch = src[i]
            if (quoted) {
                if (ch == '"') {
                    if (i + 1 < src.length && src[i + 1] == '"') { cell.append('"'); i++ } else quoted = false
                } else cell.append(ch)
                i++
                continue
            }
            when (ch) {
                '"' -> { quoted = true; any = true }
                ',' -> { row.add(cell.toString()); cell.setLength(0); any = true }
                '\r' -> { if (i + 1 < src.length && src[i + 1] == '\n') i++; endRow() }
                '\n' -> endRow()
                else -> cell.append(ch)
            }
            i++
        }
        if (cell.isNotEmpty() || row.isNotEmpty()) endRow()
        return rows
    }

    private fun videoIdOfUrl(url: String): String? =
        (VIDEO_URL_V.find(url) ?: VIDEO_URL_SHORT.find(url))?.groupValues?.get(1)

    private fun channelIdOfUrl(url: String): String? = CHANNEL_URL.find(url)?.groupValues?.get(1)

    /** Like JavaScript's `Date.parse` for the ISO shapes Takeout writes; null when unparsable. */
    internal fun parseTime(text: String): Long? {
        val t = text.trim()
        runCatching { return Instant.parse(t).toEpochMilli() }
        runCatching { return OffsetDateTime.parse(t).toInstant().toEpochMilli() }
        runCatching { return LocalDateTime.parse(t).toInstant(ZoneOffset.UTC).toEpochMilli() }
        runCatching { return LocalDate.parse(t).atStartOfDay().toInstant(ZoneOffset.UTC).toEpochMilli() }
        // "2026-12-01 10:20:30 UTC" and friends
        val m = Regex("^(\\d{4}-\\d{2}-\\d{2})[ T](\\d{2}:\\d{2}(?::\\d{2})?)(?:\\.\\d+)?\\s*(?:UTC|Z)?$").find(t)
        if (m != null) {
            val time = m.groupValues[2].let { if (it.length == 5) "$it:00" else it }
            runCatching { return LocalDateTime.parse("${m.groupValues[1]}T$time").toInstant(ZoneOffset.UTC).toEpochMilli() }
        }
        if (ISO_DATE.containsMatchIn(t)) runCatching { return LocalDate.parse(t.substring(0, 10)).atStartOfDay().toInstant(ZoneOffset.UTC).toEpochMilli() }
        return null
    }

    // ---- watch-history.json ----

    private val PREFIXES = listOf("watched", "hai guardato", "visto", "has visto", "vous avez regarde", "angesehen", "viewed")

    private fun stripKnownPrefix(title: String): String {
        val lower = title.lowercase(java.util.Locale.ROOT)
        for (p in PREFIXES) if (lower.startsWith("$p ")) return title.substring(p.length + 1).trim()
        return title
    }

    private fun str(o: JsonObject, key: String): String? = (o[key] as? JsonPrimitive)?.takeIf { it.isString }?.content

    /** Entries of `watch-history.json`; ads, YouTube Music, removed videos, Shorts and non watch URLs are skipped. */
    fun parseWatchHistory(text: String): List<HistoryEntry> {
        val data = runCatching { Json.parseToJsonElement(if (text.isNotEmpty() && text[0] == '﻿') text.substring(1) else text) }.getOrNull() as? JsonArray
            ?: return emptyList()
        val raw = ArrayList<HistoryEntry>()
        for (el in data) {
            val e = el as? JsonObject ?: continue
            if (str(e, "header") == "YouTube Music") continue
            val details = e["details"] as? JsonArray
            if (details != null && details.any { d -> (d as? JsonObject)?.let { str(it, "name") }?.contains("Google Ads") == true }) continue
            val url = str(e, "titleUrl") ?: ""
            if ("/shorts/" in url) continue
            val videoId = videoIdOfUrl(url)
            val sub = (e["subtitles"] as? JsonArray)?.firstOrNull() as? JsonObject
            val channelId = sub?.let { str(it, "url") }?.let(::channelIdOfUrl)
            val at = str(e, "time")?.let(::parseTime)
            if (videoId == null || channelId == null || at == null) continue
            val title = stripKnownPrefix(str(e, "title") ?: "")
            if (title == "" || title == url || HTTP.containsMatchIn(title)) continue
            raw.add(HistoryEntry(videoId, title, channelId, sub?.let { str(it, "name") } ?: "", at))
        }
        return stripCommonVerb(raw)
    }

    private fun stripCommonVerb(entries: List<HistoryEntry>): List<HistoryEntry> {
        val channels = entries.map { it.channelId }.toSet()
        if (entries.size < 5 || channels.size < 3) return entries
        val counts = HashMap<String, Pair<IntArray, HashSet<String>>>()
        for (e in entries) {
            val w = e.title.split(' ')[0].lowercase(java.util.Locale.ROOT)
            val cur = counts.getOrPut(w) { intArrayOf(0) to HashSet() }
            cur.first[0]++
            cur.second.add(e.channelId)
        }
        for (w in counts.keys.sorted()) {
            val (n, ch) = counts.getValue(w)
            if (w != "" && n[0] >= entries.size * 0.9 && ch.size >= channels.size * 0.9) {
                return entries.map { it.copy(title = it.title.substring(w.length).trim()) }.filter { it.title != "" }
            }
        }
        return entries
    }

    // ---- subscriptions.csv ----

    fun parseSubscriptions(text: String): List<SubscriptionEntry> {
        val out = ArrayList<SubscriptionEntry>()
        val seen = HashSet<String>()
        for (row in parseCsv(text)) {
            var channelId: String? = null
            for (cell in row) {
                val c = cell.trim()
                if (CHANNEL_ID.matches(c)) { channelId = c; break }
                val fromUrl = channelIdOfUrl(c)
                if (fromUrl != null) { channelId = fromUrl; break }
            }
            if (channelId == null || !seen.add(channelId)) continue
            val title = row.asReversed().firstOrNull { val t = it.trim(); t != "" && !CHANNEL_ID.matches(t) && !HTTP.containsMatchIn(t) } ?: ""
            out.add(SubscriptionEntry(channelId, title.trim()))
        }
        return out
    }

    // ---- liked videos ----

    fun parseLikedVideos(text: String): List<LikedEntry> {
        val out = ArrayList<LikedEntry>()
        val seen = HashSet<String>()
        for (row in parseCsv(text)) {
            val cells = row.map { it.trim() }
            var videoId: String? = null
            for (c in cells) {
                val fromUrl = videoIdOfUrl(c)
                if (fromUrl != null) { videoId = fromUrl; break }
            }
            if (videoId == null) videoId = cells.firstOrNull { VIDEO_ID.matches(it) && !ISO_DATE.containsMatchIn(it) }
            if (videoId == null || !seen.add(videoId)) continue
            val date = cells.firstOrNull { ISO_DATE.containsMatchIn(it) }
            out.add(LikedEntry(videoId, date?.let(::parseTime)))
        }
        return out
    }

    // ---- seed ----

    private class Acc(var n: Double = 0.0, var c: Double = 0.0, var l: Double = 0.0, var lw: Long = 0)

    fun buildSeed(input: TakeoutInput, now: Long): TakeoutSeed {
        val history = parseWatchHistory(input.watchHistory ?: "").sortedWith { a, b -> if (a.at != b.at) a.at.compareTo(b.at) else a.videoId.compareTo(b.videoId) }
        val subs = parseSubscriptions(input.subscriptions ?: "")
        val liked = parseLikedVideos(input.liked ?: "")
        val bigrams = Topics.frequentBigrams(history.map { it.title })
        val dev = FeedConstants.TAKEOUT_DEVICE
        val u = Math.floorDiv(now, MINUTE_MS)

        val ch = LinkedHashMap<String, Acc>()
        val topics = LinkedHashMap<String, Double>()
        fun addTopics(title: String, w: Double) {
            for (t in Topics.tokenize(title, bigrams)) topics[t] = (topics[t] ?: 0.0) + w
        }
        val byVideo = HashMap<String, HistoryEntry>()
        for (h in history) {
            val f = Maths.decay(now - h.at)
            val s = ch.getOrPut(h.channelId) { Acc() }
            s.n += f
            s.c += f * FeedConstants.TAKEOUT_COMPLETION
            s.lw = max(s.lw, Math.floorDiv(h.at, DAY_MS))
            addTopics(h.title, f * FeedConstants.TAKEOUT_COMPLETION)
            byVideo[h.videoId] = h
        }
        val likedIds = ArrayList<String>()
        for (l in liked) {
            likedIds.add(l.videoId)
            val h = byVideo[l.videoId] ?: continue
            val f = Maths.decay(now - (l.at ?: h.at))
            ch.getOrPut(h.channelId) { Acc() }.l += f
            addTopics(h.title, f)
        }
        val channels = LinkedHashMap<String, Map<String, ChannelEntry>>()
        for (id in ch.keys.sorted()) {
            val s = ch.getValue(id)
            channels[id] = mapOf(dev to ChannelEntry(Maths.r3(s.n), Maths.r3(s.c), Maths.r3(s.l), s.lw, u, 0, 0))
        }
        val topicMap = LinkedHashMap<String, Map<String, TopicEntry>>()
        for (t in topics.keys.sorted()) {
            val w = Maths.r3(topics.getValue(t))
            if (w > 0) topicMap[t] = mapOf(dev to TopicEntry(w, u))
        }
        return TakeoutSeed(
            Profile(channels, topicMap), subs.map { it.channelId }, likedIds,
            TakeoutStats(history.size, ch.size, subs.size, liked.size),
        )
    }

    /** Replace the `tk` entries of [p] with those of the seed, so a re-import is idempotent. */
    fun applySeed(p: Profile, seed: TakeoutSeed): Profile {
        val dev = FeedConstants.TAKEOUT_DEVICE
        val channels = LinkedHashMap<String, Map<String, ChannelEntry>>()
        for ((id, devs) in p.channels) channels[id] = devs - dev
        for ((id, devs) in seed.profile.channels) channels[id] = channels[id].orEmpty() + (dev to devs.getValue(dev))
        val topics = LinkedHashMap<String, Map<String, TopicEntry>>()
        for ((t, devs) in p.topics) topics[t] = devs - dev
        for ((t, devs) in seed.profile.topics) topics[t] = topics[t].orEmpty() + (dev to devs.getValue(dev))
        channels.entries.removeAll { it.value.isEmpty() }
        topics.entries.removeAll { it.value.isEmpty() }
        return p.copy(channels = channels, topics = topics)
    }

    // ---- zip ----

    /** Folder and file names differ per locale, so match several. */
    fun classifyPath(path: String): TakeoutKind? {
        val p = path.lowercase(java.util.Locale.ROOT)
        if (p.endsWith("/")) return null
        if (Regex("(^|/)(playlists?|elenchi)/").containsMatchIn(p) && p.endsWith(".csv")) {
            return if (Regex("(liked|piaciut|gradit|gust|aim[eé]s?|favoris|gefallen)").containsMatchIn(p)) TakeoutKind.Liked else null
        }
        if (p.endsWith(".csv") && Regex("(^|/)(subscriptions|iscrizioni)[^/]*\\.csv$").containsMatchIn(p)) return TakeoutKind.Subscriptions
        if (p.endsWith(".json") && Regex("(^|/)(history|cronologia)/").containsMatchIn(p) && !Regex("search|ricerc").containsMatchIn(p)) return TakeoutKind.WatchHistory
        return null
    }

    /** Streams the archive, reading only the three files that matter, and builds the seed. */
    fun importZip(stream: InputStream, now: Long): TakeoutSeed {
        val found = HashMap<TakeoutKind, String>()
        ZipInputStream(stream).use { zip ->
            while (true) {
                val e = zip.nextEntry ?: break
                val kind = classifyPath(e.name)
                if (kind == null || kind in found) continue
                found[kind] = String(zip.readBytes(), Charsets.UTF_8)
            }
        }
        return buildSeed(TakeoutInput(found[TakeoutKind.WatchHistory], found[TakeoutKind.Subscriptions], found[TakeoutKind.Liked]), now)
    }

    /** Several loose files (a user picks the individual exports): each is classified by its name. */
    fun importFiles(files: List<Pair<String, ByteArray>>, now: Long): TakeoutSeed {
        val found = HashMap<TakeoutKind, String>()
        for ((name, bytes) in files) {
            val kind = classifyPath(name) ?: classifyLoose(name, bytes) ?: continue
            if (kind !in found) found[kind] = String(bytes, Charsets.UTF_8)
        }
        return buildSeed(TakeoutInput(found[TakeoutKind.WatchHistory], found[TakeoutKind.Subscriptions], found[TakeoutKind.Liked]), now)
    }

    /** A file picked outside its Takeout folder keeps only its own name: guess by name and content shape. */
    private fun classifyLoose(name: String, bytes: ByteArray): TakeoutKind? {
        val n = name.lowercase(java.util.Locale.ROOT)
        return when {
            n.endsWith(".json") && Regex("history|cronologia").containsMatchIn(n) && !Regex("search|ricerc").containsMatchIn(n) -> TakeoutKind.WatchHistory
            n.endsWith(".csv") && Regex("subscriptions|iscrizioni").containsMatchIn(n) -> TakeoutKind.Subscriptions
            n.endsWith(".csv") && Regex("liked|piaciut|gradit|gust|aim[eé]s?|favoris|gefallen").containsMatchIn(n) -> TakeoutKind.Liked
            else -> null
        }
    }
}
