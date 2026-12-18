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

data class TakeoutInput(
    /** JSON or HTML text of the watch history (told apart by the first character). */
    val watchHistory: String? = null,
    /** JSON or HTML text of the search history. */
    val searchHistory: String? = null,
    val subscriptions: String? = null,
    val liked: String? = null,
)

data class TakeoutParsed(
    val watch: List<HistoryEntry>,
    val searches: List<SearchEntry>,
    val subscriptions: List<SubscriptionEntry>,
    val liked: List<LikedEntry>,
    val skipped: Map<SkipReason, Int>,
)

data class TakeoutStats(val historyEntries: Int, val channels: Int, val subscriptions: Int, val liked: Int, val searches: Int = 0)

data class TakeoutSeed(
    /** Profile holding only the `tk` device entries. */
    val profile: Profile,
    val subscribedChannelIds: List<String>,
    val likedVideoIds: List<String>,
    val stats: TakeoutStats,
    val skipped: Map<SkipReason, Int> = emptyMap(),
)

enum class TakeoutKind { WatchHistory, Subscriptions, Liked, History, Csv }

object Takeout {
    private val CHANNEL_ID = Regex("^UC[\\w-]{22}$")
    private val VIDEO_ID = Regex("^[\\w-]{11}$")
    private val VIDEO_URL_V = Regex("[?&]v=([\\w-]{11})(?:[&#]|\\z)")
    private val VIDEO_URL_SHORT = Regex("youtu\\.be/([\\w-]{11})(?:[?&#]|\\z)")
    private val CHANNEL_URL = Regex("/channel/(UC[\\w-]{22})")
    private val ISO_DATE = Regex("^\\d{4}-\\d{2}-\\d{2}")
    private val HTTP = Regex("^https?://")

    /** Weight of one search query next to a watch (completion 0.7). */
    const val SEARCH_WEIGHT = 0.3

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

    // ---- history, JSON and HTML ----

    private fun str(o: JsonObject, key: String): String? = (o[key] as? JsonPrimitive)?.takeIf { it.isString }?.content

    private fun decodeQuery(url: String): String? {
        val m = Regex("[?&]search_query=([^&#]*)").find(url) ?: return null
        return runCatching { java.net.URLDecoder.decode(m.groupValues[1].replace("+", " "), "UTF-8").trim() }.getOrNull()
    }

    /**
     * Entries of the JSON history files. Skips ads (any non-empty `details`), YouTube Music, removed videos, Shorts,
     * posts and anything that is not a watch URL; search entries come back as searches.
     */
    fun parseHistoryJson(text: String): HistoryParse {
        val data = runCatching { Json.parseToJsonElement(if (text.isNotEmpty() && text[0] == '\uFEFF') text.substring(1) else text) }.getOrNull() as? JsonArray
            ?: return HistoryParse.EMPTY
        val watch = ArrayList<HistoryEntry>()
        val searches = ArrayList<SearchEntry>()
        val skipped = LinkedHashMap<SkipReason, Int>()
        fun skip(r: SkipReason) { skipped[r] = (skipped[r] ?: 0) + 1 }
        for (el in data) {
            val e = el as? JsonObject ?: continue
            if (str(e, "header") == "YouTube Music") { skip(SkipReason.Music); continue }
            if ((e["details"] as? JsonArray)?.isNotEmpty() == true) { skip(SkipReason.Ad); continue }
            val url = str(e, "titleUrl") ?: ""
            val at = str(e, "time")?.let(::parseTime)
            val query = decodeQuery(url)
            if (query != null) {
                if (query != "" && at != null) searches.add(SearchEntry(query, at)) else skip(SkipReason.Invalid)
                continue
            }
            if ("/shorts/" in url) { skip(SkipReason.Shorts); continue }
            if ("/post/" in url) { skip(SkipReason.Post); continue }
            val videoId = videoIdOfUrl(url)
            val sub = (e["subtitles"] as? JsonArray)?.firstOrNull() as? JsonObject
            val channelId = sub?.let { str(it, "url") }?.let(::channelIdOfUrl)
            if (videoId == null || at == null) { skip(SkipReason.Other); continue }
            val title = HtmlHistory.stripVerb(str(e, "title") ?: "")
            if (channelId == null || title == "" || title == url || HTTP.containsMatchIn(title)) { skip(SkipReason.Removed); continue }
            watch.add(HistoryEntry(videoId, title, channelId, sub?.let { str(it, "name") } ?: "", at))
        }
        return HistoryParse(stripCommonVerb(watch), searches, skipped)
    }

    private fun isHtml(text: CharSequence): Boolean? {
        for (i in 0 until minOf(text.length, 64)) {
            val ch = text[i]
            if (ch == ' ' || ch == '\n' || ch == '\r' || ch == '\t' || ch == '\uFEFF') continue
            return ch == '<'
        }
        return null
    }

    /** JSON or HTML, told apart by the first character. */
    fun parseHistoryText(text: String): HistoryParse = when (isHtml(text)) {
        null -> HistoryParse.EMPTY
        true -> HtmlHistory.parse(text)
        false -> parseHistoryJson(text)
    }

    /** Watch entries of a JSON or HTML history text. */
    fun parseWatchHistory(text: String): List<HistoryEntry> = parseHistoryText(text).watch

    /** JSON is read whole; HTML is parsed block by block as the characters arrive. */
    fun parseHistoryStream(stream: InputStream): HistoryParse {
        val reader = java.io.BufferedReader(java.io.InputStreamReader(stream, Charsets.UTF_8), 1 shl 16)
        reader.mark(256)
        val head = CharArray(256)
        val n = reader.read(head)
        reader.reset()
        if (n <= 0) return HistoryParse.EMPTY
        return when (isHtml(String(head, 0, n))) {
            null -> HistoryParse.EMPTY
            true -> HtmlHistory.parse(reader)
            false -> parseHistoryJson(reader.readText())
        }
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

    fun parseTexts(input: TakeoutInput): TakeoutParsed {
        val watch = ArrayList<HistoryEntry>()
        val searches = ArrayList<SearchEntry>()
        val skipped = LinkedHashMap<SkipReason, Int>()
        for (text in listOf(input.watchHistory, input.searchHistory)) {
            if (text.isNullOrEmpty()) continue
            val r = parseHistoryText(text)
            watch += r.watch; searches += r.searches
            for ((k, v) in r.skipped) skipped[k] = (skipped[k] ?: 0) + v
        }
        return TakeoutParsed(watch, searches, parseSubscriptions(input.subscriptions ?: ""), parseLikedVideos(input.liked ?: ""), skipped)
    }

    fun buildSeed(input: TakeoutInput, now: Long): TakeoutSeed = seedFromParsed(parseTexts(input), now)

    /** Seed from parsed Takeout data. Duplicate (video, time) entries count once. */
    fun seedFromParsed(parsed: TakeoutParsed, now: Long): TakeoutSeed {
        val seen = HashSet<String>()
        val history = parsed.watch.filter { seen.add("${it.videoId}@${it.at}") }
            .sortedWith { a, b -> if (a.at != b.at) a.at.compareTo(b.at) else a.videoId.compareTo(b.videoId) }
        val searches = parsed.searches.sortedWith { a, b -> if (a.at != b.at) a.at.compareTo(b.at) else a.query.compareTo(b.query) }
        val bigrams = Topics.frequentBigrams(history.map { it.title } + searches.map { it.query })
        val dev = FeedConstants.TAKEOUT_DEVICE
        val u = Math.floorDiv(now, MINUTE_MS)

        val ch = LinkedHashMap<String, Acc>()
        class TopicAcc(var w: Double = 0.0, var videos: Long = 0, val hashes: ArrayList<Long> = ArrayList())
        val topics = LinkedHashMap<String, TopicAcc>()
        /** [watchedFrom] is the channel of a history entry; likes and searches add weight only. */
        fun addTopics(title: String, w: Double, watchedFrom: String? = null) {
            for (t in Topics.tokenize(title, bigrams)) {
                val s = topics.getOrPut(t) { TopicAcc() }
                s.w += w
                if (watchedFrom != null) {
                    s.videos += 1
                    val h = Profiles.channelHash(watchedFrom)
                    if (s.hashes.size < FeedConstants.TOPIC_CHANNEL_HASHES && h !in s.hashes) s.hashes.add(h)
                }
            }
        }
        val byVideo = HashMap<String, HistoryEntry>()
        for (h in history) {
            val f = Maths.decay(now - h.at)
            val s = ch.getOrPut(h.channelId) { Acc() }
            s.n += f
            s.c += f * FeedConstants.TAKEOUT_COMPLETION
            s.lw = max(s.lw, Math.floorDiv(h.at, DAY_MS))
            // A video watched again still backs a topic once.
            addTopics(h.title, f * FeedConstants.TAKEOUT_COMPLETION, if (h.videoId in byVideo) null else h.channelId)
            byVideo[h.videoId] = h
        }
        for (q in searches) addTopics(q.query, SEARCH_WEIGHT * Maths.decay(now - q.at))
        val likedIds = ArrayList<String>()
        for (l in parsed.liked) {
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
            val s = topics.getValue(t)
            val w = Maths.r3(s.w)
            if (w > 0) topicMap[t] = mapOf(dev to TopicEntry(w, u, s.videos, s.hashes.toList()))
        }
        return TakeoutSeed(
            Profile(channels, topicMap), parsed.subscriptions.map { it.channelId }, likedIds,
            TakeoutStats(history.size, ch.size, parsed.subscriptions.size, parsed.liked.size, searches.size), parsed.skipped,
        )
    }

    /** Replace the `tk` entries of [p] with those of the seed, so a re-import is idempotent. */
    /**
     * First-run seed from the app's own watch history, for a profile with no Takeout. Same path as a Takeout:
     * entries decay by watch date, topics come from titles, device `tk`. Only the [FeedConstants.HISTORY_SEED_MAX]
     * most recent entries count (by `at` descending, then video id).
     */
    fun seedFromAppHistory(entries: List<HistoryEntry>, now: Long): TakeoutSeed {
        val recent = entries.filter { it.channelId.isNotEmpty() && it.videoId.isNotEmpty() }
            .sortedWith { a, b -> if (a.at != b.at) b.at.compareTo(a.at) else a.videoId.compareTo(b.videoId) }
            .take(FeedConstants.HISTORY_SEED_MAX)
        return seedFromParsed(TakeoutParsed(recent, emptyList(), emptyList(), emptyList(), emptyMap()), now)
    }

    /** True for a profile that never learned anything, was never reset, and was never seeded. */
    fun shouldSeedFromHistory(p: Profile): Boolean = p.seeded == 0L && p.epoch == 0L && p.channels.isEmpty()

    /** Applies the seed and marks the profile (in minutes) so the seed runs once. */
    fun applyHistorySeed(p: Profile, seed: TakeoutSeed, now: Long): Profile =
        applySeed(p, seed).copy(seeded = max(1L, Math.floorDiv(now, MINUTE_MS)))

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

    private val LIKED_NAME = Regex("(liked|piaciut|gradit|gust|aim[eé]s?|favoris|gefallen)")

    /**
     * Shape of a path inside a Takeout zip, in any locale: the folder holding everything has "youtube" in its name;
     * a CSV in a subfolder of it may be the subscriptions (decided by content: [TakeoutKind.Csv]); a JSON or HTML file
     * in a subfolder may be a history ([TakeoutKind.History]: watch and search entries are told apart by their links).
     * A CSV whose name says "liked" in a language we know is the liked list.
     */
    fun classifyPath(path: String): TakeoutKind? {
        if (path.endsWith("/")) return null
        val segs = path.lowercase(java.util.Locale.ROOT).split('/')
        val file = segs.last()
        val ext = file.substringAfterLast('.', "")
        val yt = segs.withIndex().indexOfFirst { (i, s) -> i < segs.size - 1 && "youtube" in s }
        if (yt < 0 || segs.size - 1 - yt < 1) return null
        val deep = segs.size - 1 - yt >= 2
        if (ext == "csv") {
            if (LIKED_NAME.containsMatchIn(file)) return TakeoutKind.Liked
            return if (deep) TakeoutKind.Csv else null
        }
        if ((ext == "json" || ext == "html") && deep) {
            return if (Regex("^watch-history\\.").containsMatchIn(file)) TakeoutKind.WatchHistory else TakeoutKind.History
        }
        return null
    }

    /** A file picked on its own keeps only its display name: guess by extension, name and content. */
    private fun classifyLoose(name: String): TakeoutKind? {
        val n = name.lowercase(java.util.Locale.ROOT)
        return when {
            n.endsWith(".json") || n.endsWith(".html") -> TakeoutKind.History
            n.endsWith(".csv") -> if (LIKED_NAME.containsMatchIn(n)) TakeoutKind.Liked else TakeoutKind.Csv
            else -> null
        }
    }

    private fun firstCellIsChannelId(text: String): Boolean = parseCsv(text).take(3).any { CHANNEL_ID.matches((it.firstOrNull() ?: "").trim()) }

    /** Collects what each file holds; only the files that can matter are read, one at a time, streaming. */
    class Reader {
        private val watch = ArrayList<HistoryEntry>()
        private val searches = ArrayList<SearchEntry>()
        private val subs = ArrayList<SubscriptionEntry>()
        private val liked = ArrayList<LikedEntry>()
        private val skipped = LinkedHashMap<SkipReason, Int>()
        private val seenSub = HashSet<String>()
        private val seenLiked = HashSet<String>()

        private fun add(kind: TakeoutKind, stream: InputStream) {
            if (kind == TakeoutKind.History || kind == TakeoutKind.WatchHistory) {
                val r = parseHistoryStream(stream)
                watch += r.watch; searches += r.searches
                for ((k, v) in r.skipped) skipped[k] = (skipped[k] ?: 0) + v
                return
            }
            val text = String(stream.readBytes(), Charsets.UTF_8)
            if (kind == TakeoutKind.Liked) {
                for (l in parseLikedVideos(text)) if (seenLiked.add(l.videoId)) liked += l
            } else if (firstCellIsChannelId(text)) {
                for (s in parseSubscriptions(text)) if (seenSub.add(s.channelId)) subs += s
            }
        }

        /** A file inside a Takeout archive (full path) or picked alone (display name). */
        fun addFile(path: String, open: () -> InputStream) {
            val kind = classifyPath(path) ?: classifyLoose(path.substringAfterLast('/')) ?: return
            open().use { add(kind, it) }
        }

        /** Streams the archive, reading only the files whose path says they can matter. */
        fun addZip(stream: InputStream) {
            val zip = ZipInputStream(stream)
            while (true) {
                val e = zip.nextEntry ?: break
                val kind = classifyPath(e.name) ?: continue
                add(kind, zip)
            }
        }

        fun parsed() = TakeoutParsed(watch, searches, subs, liked, skipped)
    }

    /** Streams the archive and builds the seed. */
    fun importZip(stream: InputStream, now: Long): TakeoutSeed = seedFromParsed(Reader().also { it.addZip(stream) }.parsed(), now)

    /** Several loose files (a user picks the individual exports): each is classified by its name. */
    fun importFiles(files: List<Pair<String, ByteArray>>, now: Long): TakeoutSeed {
        val r = Reader()
        for ((name, bytes) in files) r.addFile(name) { bytes.inputStream() }
        return seedFromParsed(r.parsed(), now)
    }
}
