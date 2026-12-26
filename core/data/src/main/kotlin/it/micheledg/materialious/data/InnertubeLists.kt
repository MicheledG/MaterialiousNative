package it.micheledg.materialious.data

import it.micheledg.materialious.network.Fetcher
import it.micheledg.materialious.network.youtube.Innertube
import it.micheledg.materialious.network.youtube.WebSession
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/**
 * The video lists Home is made from, asked of YouTube itself the way the TV's YouTube.js does it: the related list of a
 * watched video (`/next`), the search for a phrase, a channel's Videos and Shorts tabs (`/browse`). Invidious answers
 * the same questions from its own scraper and, on this server, often with nothing; the TV never asks it. A call that
 * fails throws; the caller decides what an empty list means.
 */
class InnertubeLists(
    fetcher: Fetcher,
    private val clock: () -> Long = System::currentTimeMillis,
    private val innertube: Innertube = Innertube(fetcher),
    private val seen: (List<VideoItem>) -> Unit = {},
) {
    private var session: WebSession? = null
    private var sessionAt = 0L

    @Synchronized
    private fun session(): WebSession {
        val known = session
        if (known != null && clock() - sessionAt < SESSION_MS) return known
        return OriginalTitles.ask(innertube.createSession()).also { session = it; sessionAt = clock() }
    }

    private fun call(endpoint: String, vararg fields: Pair<String, String>): JsonObject =
        OriginalTitles.inEnglish(innertube.call(session(), endpoint, fields.associate { it.first to JsonPrimitive(it.second) }))

    /** The videos YouTube suggests next to [videoId]. */
    fun related(videoId: String): List<VideoItem> = InnertubeParse.related(call("next", "videoId" to videoId)).also(seen)

    /** The videos the search finds for [query]. */
    fun search(query: String): List<VideoItem> = InnertubeParse.search(call("search", "query" to query, "params" to VIDEOS_ONLY)).also(seen)

    /** The latest uploads of a channel. */
    fun channelVideos(channelId: String): List<VideoItem> =
        InnertubeParse.channel(call("browse", "browseId" to channelId, "params" to VIDEOS_TAB), channelId, short = false).also(seen)

    /** The latest Shorts of a channel. */
    fun channelShorts(channelId: String): List<VideoItem> =
        InnertubeParse.channel(call("browse", "browseId" to channelId, "params" to SHORTS_TAB), channelId, short = true).also(seen)

    /** Names of the channels whose Shorts were listed: a later page does not repeat its channel's name. */
    private val names = java.util.concurrent.ConcurrentHashMap<String, String>()

    /**
     * A page of a channel's Shorts tab: the first one in [sort] order without [token], the one [token] names with it. The
     * tab offers no other order when it is a single short page, which is then put in order here.
     */
    fun channelShorts(channelId: String, sort: ChannelSort, token: String?): Paged<VideoItem> {
        fun page(answer: JsonObject) = InnertubeParse.shortsPage(answer, channelId, names[channelId].orEmpty())
        if (token != null) return page(call("browse", "continuation" to token)).also { seen(it.items) }
        val tab = call("browse", "browseId" to channelId, "params" to SHORTS_TAB)
        InnertubeParse.channelName(tab)?.let { names[channelId] = it }
        val order = if (sort == ChannelSort.Newest) null else InnertubeParse.sortToken(tab, sort)
        val first = if (order != null) page(call("browse", "continuation" to order)) else page(tab).let {
            when {
                it.next != null || sort == ChannelSort.Newest -> it
                sort == ChannelSort.Popular -> it.copy(items = it.items.sortedByDescending { v -> v.viewCount ?: 0 })
                else -> it.copy(items = it.items.reversed())
            }
        }
        return first.also { seen(it.items) }
    }

    private companion object {
        const val SESSION_MS = 30 * 60 * 1000L
        /** The search filter "Videos"; the Videos and Shorts tabs of a channel page. */
        const val VIDEOS_ONLY = "EgIQAQ=="
        const val VIDEOS_TAB = "EgZ2aWRlb3PyBgQKAjoA"
        const val SHORTS_TAB = "EgZzaG9ydHPyBgUKA5oBAA=="
    }
}

/** Reads the lists out of YouTube's answers: the new lockup cards and the older video renderers both. */
object InnertubeParse {
    private fun JsonElement?.obj() = this as? JsonObject
    private fun JsonElement?.arr() = this as? JsonArray
    private fun JsonElement?.text() = (this as? JsonPrimitive)?.takeIf { it !is JsonNull }?.contentOrNull

    private fun JsonObject.path(vararg keys: String): JsonElement? {
        var at: JsonElement? = this
        for (k in keys) at = (at as? JsonObject)?.get(k) ?: return null
        return at
    }

    /** `/next`: the secondary results beside the player; the lists nested elsewhere in the answer are not suggestions. */
    fun related(answer: JsonObject): List<VideoItem> {
        val results = answer.path("contents", "twoColumnWatchNextResults", "secondaryResults", "secondaryResults", "results")
        return videos(results ?: answer, null, null)
    }

    /** `/search` with the Videos filter. */
    fun search(answer: JsonObject): List<VideoItem> =
        videos(answer.path("contents", "twoColumnSearchResultsRenderer", "primaryContents") ?: answer, null, null)

    /** `/browse` of a channel tab; the channel's own name and id fill what the cards do not carry. */
    fun channel(answer: JsonObject, channelId: String, short: Boolean): List<VideoItem> {
        val name = answer.path("metadata", "channelMetadataRenderer", "title").text() ?: ""
        val list = videos(answer.path("contents") ?: answer, channelId to name, if (short) "shortVideo" else null)
        return list.map { it.copy(authorId = it.authorId.ifEmpty { channelId }, author = it.author.ifEmpty { name }) }
    }

    fun channelName(answer: JsonObject): String? = answer.path("metadata", "channelMetadataRenderer", "title").text()?.ifEmpty { null }

    private fun shortsGrid(answer: JsonObject): JsonObject? =
        answer.path("contents", "twoColumnBrowseResultsRenderer", "tabs").arr().orEmpty()
            .firstNotNullOfOrNull { it.obj()?.path("tabRenderer", "content", "richGridRenderer").obj() }

    /** What asks for a channel's Shorts in [sort] order: the chips over the grid, always newest, popular, oldest. */
    fun sortToken(answer: JsonObject, sort: ChannelSort): String? {
        val chips = shortsGrid(answer)?.path("header", "chipBarViewModel", "chips").arr() ?: return null
        val at = when (sort) { ChannelSort.Newest -> 0; ChannelSort.Popular -> 1; ChannelSort.Oldest -> 2 }
        return chips.getOrNull(at).obj()?.path("chipViewModel", "tapCommand", "innertubeCommand", "continuationCommand", "token").text()
    }

    /**
     * A page of a channel's Shorts, from the tab itself or from the answer to a continuation, and what asks for the next one:
     * the token at the end of the grid, not those of the panels elsewhere in the answer.
     */
    fun shortsPage(answer: JsonObject, channelId: String, name: String): Paged<VideoItem> {
        val cards = shortsGrid(answer)?.get("contents").arr()
            ?: JsonArray((answer["onResponseReceivedActions"] ?: answer["onResponseReceivedCommands"]).arr().orEmpty().flatMap { a ->
                (a.obj()?.get("appendContinuationItemsAction") ?: a.obj()?.get("reloadContinuationItemsCommand")).obj()?.get("continuationItems").arr().orEmpty()
            })
        val next = cards.firstNotNullOfOrNull {
            it.obj()?.path("continuationItemRenderer", "continuationEndpoint", "continuationCommand", "token").text()
        }
        return Paged(videos(cards, channelId to name, "shortVideo"), next)
    }

    /** Every video card under [root], in order, repeats dropped. */
    private fun videos(root: JsonElement, channel: Pair<String, String>?, forcedType: String?): List<VideoItem> {
        val out = ArrayList<VideoItem>()
        val seen = HashSet<String>()
        fun add(item: VideoItem?) {
            if (item != null && item.videoId.isNotEmpty() && seen.add(item.videoId)) out += if (forcedType != null) item.copy(type = forcedType) else item
        }
        fun walk(e: JsonElement) {
            when (e) {
                is JsonArray -> e.forEach(::walk)
                is JsonObject -> {
                    val lockup = e["lockupViewModel"].obj()
                    val renderer = (e["videoRenderer"] ?: e["compactVideoRenderer"]).obj()
                    val short = e["shortsLockupViewModel"].obj()
                    when {
                        lockup != null -> add(lockupVideo(lockup))
                        renderer != null -> add(rendererVideo(renderer))
                        short != null -> add(shortVideo(short, channel))
                        else -> e.values.forEach(::walk)
                    }
                }
                else -> Unit
            }
        }
        walk(root)
        return out
    }

    /** Invidious-style stills, which the app loads through the instance and always has: the widest first. */
    private fun stills(videoId: String) = listOf(
        Thumbnail("maxres", "/vi/$videoId/maxres.jpg", 1280, 720),
        Thumbnail("sddefault", "/vi/$videoId/sddefault.jpg", 640, 480),
        Thumbnail("high", "/vi/$videoId/hqdefault.jpg", 480, 360),
        Thumbnail("medium", "/vi/$videoId/mqdefault.jpg", 320, 180),
    )

    private fun sources(e: JsonElement?): List<Thumbnail> =
        e.arr().orEmpty().mapNotNull { s ->
            val o = s.obj() ?: return@mapNotNull null
            val url = o["url"].text() ?: return@mapNotNull null
            Thumbnail(null, url, (o["width"] as? JsonPrimitive)?.contentOrNull?.toIntOrNull() ?: 0, (o["height"] as? JsonPrimitive)?.contentOrNull?.toIntOrNull() ?: 0)
        }

    private fun lockupVideo(l: JsonObject): VideoItem? {
        if (l["contentType"].text() != "LOCKUP_CONTENT_TYPE_VIDEO") return null
        val id = l["contentId"].text() ?: return null
        val meta = l.path("metadata", "lockupMetadataViewModel").obj() ?: return null
        val title = meta.path("title", "content").text().orEmpty()
        val avatar = meta.path("image", "decoratedAvatarViewModel").obj()
        val authorId = avatar?.path("rendererContext", "commandContext", "onTap", "innertubeCommand", "browseEndpoint", "browseId").text().orEmpty()
        val rows = meta.path("metadata", "contentMetadataViewModel", "metadataRows").arr().orEmpty()
        fun part(row: Int, index: Int) = rows.getOrNull(row).obj()?.get("metadataParts").arr()?.getOrNull(index).obj()?.path("text", "content").text()
        // A channel page's cards carry no author row: views and age are the first row there.
        val byline = rows.getOrNull(0).obj()?.get("metadataParts").arr()?.size ?: 0
        val hasAuthorRow = authorId.isNotEmpty() || byline == 1 && rows.size > 1
        val names = if (hasAuthorRow) part(0, 0).orEmpty() else ""
        val author = if (meta.path("image", "avatarStackViewModel") != null) OriginalTitles.jointByline(names) else names
        val statsRow = if (hasAuthorRow) 1 else 0
        // A LIVE badge may sit in any overlay of the thumbnail, so every badge under it is read.
        val badges = badgesUnder(l.path("contentImage", "thumbnailViewModel", "overlays"))
        val statsText = part(statsRow, 0).orEmpty()
        val age = part(statsRow, 1).orEmpty()
        val live = badges.any { b -> LIVE_BADGE.containsMatchIn(b["text"].text()?.trim().orEmpty()) || b["badgeStyle"].text()?.contains("LIVE") == true } || VIEWERS.containsMatchIn(statsText)
        val length = badges.firstNotNullOfOrNull { b -> seconds(b["text"].text()) } ?: 0
        val upcoming = !live && UPCOMING.containsMatchIn(age.trim())
        return VideoItem(
            videoId = id, title = title, author = author, authorId = authorId,
            authorThumbnails = sources(avatar?.path("avatar", "avatarViewModel", "image", "sources")),
            videoThumbnails = stills(id), lengthSeconds = if (live) 0 else length,
            // A live's text keeps its word ("57 watching"): the viewers are not views.
            viewCount = countOf(statsText), viewCountText = if (live) statsText else statsText.substringBefore(' '), publishedText = age,
            liveNow = live, isUpcoming = upcoming,
        )
    }

    private val LIVE_BADGE = Regex("^(live|in diretta|en directo|en direct|im livestream)\\b", RegexOption.IGNORE_CASE)
    private val VIEWERS = Regex("\\b(watching|viewers|spettatori|in visione|espectadores|spectateurs|zuschauer)\\b", RegexOption.IGNORE_CASE)
    private val UPCOMING = Regex("^(scheduled|premieres|upcoming|programmato|in programma|in anteprima|programado|prévu)", RegexOption.IGNORE_CASE)
    private val SUFFIXES = mapOf("k" to 1e3, "mil" to 1e3, "mila" to 1e3, "m" to 1e6, "mln" to 1e6, "mio" to 1e6, "b" to 1e9, "bn" to 1e9, "mrd" to 1e9)

    /** Every `thumbnailBadgeViewModel` under [root], whichever overlay carries it. */
    private fun badgesUnder(root: JsonElement?): List<JsonObject> {
        val out = ArrayList<JsonObject>()
        fun walk(e: JsonElement?) {
            when (e) {
                is JsonArray -> e.forEach(::walk)
                is JsonObject -> e.forEach { (k, v) -> if (k == "thumbnailBadgeViewModel" && v is JsonObject) out += v else walk(v) }
                else -> Unit
            }
        }
        walk(root)
        return out
    }

    /**
     * The number a card's count text states: "444K views", "1.1B", "1,234 views", "1,2 Mln di visualizzazioni", "66 watching".
     * "No views" and its Italian, Spanish, French and German forms are 0. Null when the text is no count. Same rules as
     * `countOfText` in the web fork's `lockup.ts`.
     */
    fun countOf(text: String?): Long? {
        val value = text?.trim().orEmpty()
        if (value.isEmpty()) return null
        if (Regex("^(no|nessuna|ninguna|aucune|keine)\\b", RegexOption.IGNORE_CASE).containsMatchIn(value)) return 0
        val found = Regex("^(\\d[\\d.,\\s\\u00A0]*)\\s*(\\p{L}+)?").find(value) ?: return null
        val digits = found.groupValues[1].trim()
        val suffix = SUFFIXES[found.groupValues[2].lowercase()]
        if (suffix == null) return digits.replace(Regex("[.,\\s\\u00A0]"), "").toLongOrNull()
        val amount = digits.replace(',', '.').toDoubleOrNull() ?: return null
        return Math.round(amount * suffix)
    }

    private fun runs(e: JsonElement?): String =
        e.obj()?.let { o -> o["simpleText"].text() ?: o["runs"].arr()?.joinToString("") { it.obj()?.get("text").text().orEmpty() } }.orEmpty()

    private fun rendererVideo(r: JsonObject): VideoItem? {
        val id = r["videoId"].text() ?: return null
        val owner = (r["ownerText"] ?: r["longBylineText"] ?: r["shortBylineText"]).obj()
        val authorId = owner?.get("runs").arr()?.firstOrNull().obj()?.path("navigationEndpoint", "browseEndpoint", "browseId").text().orEmpty()
        val live = r["badges"].arr().orEmpty().any { it.obj()?.path("metadataBadgeRenderer", "style").text()?.contains("LIVE") == true } ||
            r["thumbnailOverlays"].arr().orEmpty().any { it.obj()?.path("thumbnailOverlayTimeStatusRenderer", "style").text() == "LIVE" }
        val upcoming = r["upcomingEventData"] != null
        val views = runs(r["shortViewCountText"]).ifEmpty { runs(r["viewCountText"]) }
        val watching = live || VIEWERS.containsMatchIn(views)
        return VideoItem(
            videoId = id, title = runs(r["title"]),
            // A video made by several channels has their names in one text and no channel of its own.
            author = runs(owner).let { if (authorId.isEmpty()) OriginalTitles.jointByline(it) else it }, authorId = authorId,
            authorThumbnails = sources(r.path("avatar", "decoratedAvatarViewModel", "avatar", "avatarViewModel", "image", "sources")),
            videoThumbnails = stills(id), lengthSeconds = if (watching) 0 else seconds(runs(r["lengthText"])) ?: 0,
            viewCount = countOf(views), viewCountText = if (watching) views else views.substringBefore(' '), publishedText = runs(r["publishedTimeText"]),
            liveNow = watching, isUpcoming = upcoming,
        )
    }

    private fun shortVideo(s: JsonObject, channel: Pair<String, String>?): VideoItem? {
        val id = s["entityId"].text()?.removePrefix("shorts-shelf-item-")?.takeIf { it.isNotEmpty() }
            ?: s.path("onTap", "innertubeCommand", "reelWatchEndpoint", "videoId").text() ?: return null
        val title = s.path("overlayMetadata", "primaryText", "content").text().orEmpty()
        val views = s.path("overlayMetadata", "secondRow").obj()?.get("metadataParts").arr()?.firstOrNull().obj()?.path("text", "content").text().orEmpty()
        return VideoItem(
            type = "shortVideo", videoId = id, title = title, author = channel?.second.orEmpty(), authorId = channel?.first.orEmpty(),
            videoThumbnails = stills(id), viewCount = countOf(views), viewCountText = views.substringBefore(' '),
        )
    }

    /** "1:02:03" or "4:39" as seconds; null for anything else ("LIVE", "SHORTS", a word). */
    internal fun seconds(text: String?): Int? {
        val parts = text?.trim()?.split(':') ?: return null
        if (parts.size !in 2..3 || parts.any { it.isEmpty() || !it.all(Char::isDigit) }) return null
        return parts.fold(0) { acc, p -> acc * 60 + p.toInt() }
    }
}
