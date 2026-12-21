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
) {
    private var session: WebSession? = null
    private var sessionAt = 0L

    @Synchronized
    private fun session(): WebSession {
        val known = session
        if (known != null && clock() - sessionAt < SESSION_MS) return known
        return innertube.createSession().also { session = it; sessionAt = clock() }
    }

    private fun call(endpoint: String, vararg fields: Pair<String, String>): JsonObject =
        innertube.call(session(), endpoint, fields.associate { it.first to JsonPrimitive(it.second) })

    /** The videos YouTube suggests next to [videoId]. */
    fun related(videoId: String): List<VideoItem> = InnertubeParse.related(call("next", "videoId" to videoId))

    /** The videos the search finds for [query]. */
    fun search(query: String): List<VideoItem> = InnertubeParse.search(call("search", "query" to query, "params" to VIDEOS_ONLY))

    /** The latest uploads of a channel. */
    fun channelVideos(channelId: String): List<VideoItem> =
        InnertubeParse.channel(call("browse", "browseId" to channelId, "params" to VIDEOS_TAB), channelId, short = false)

    /** The latest Shorts of a channel. */
    fun channelShorts(channelId: String): List<VideoItem> =
        InnertubeParse.channel(call("browse", "browseId" to channelId, "params" to SHORTS_TAB), channelId, short = true)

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
        val author = if (hasAuthorRow) part(0, 0).orEmpty() else ""
        val statsRow = if (hasAuthorRow) 1 else 0
        val badges = l.path("contentImage", "thumbnailViewModel", "overlays").arr().orEmpty().flatMap { o ->
            o.obj()?.path("thumbnailBottomOverlayViewModel", "badges").arr().orEmpty().mapNotNull { b -> b.obj()?.get("thumbnailBadgeViewModel").obj() }
        }
        val live = badges.any { b -> b["text"].text()?.equals("LIVE", true) == true || b["badgeStyle"].text()?.contains("LIVE") == true }
        val length = badges.firstNotNullOfOrNull { b -> seconds(b["text"].text()) } ?: 0
        val age = part(statsRow, 1).orEmpty()
        val upcoming = !live && (age.startsWith("Scheduled", true) || age.startsWith("Premieres", true))
        return VideoItem(
            videoId = id, title = title, author = author, authorId = authorId,
            authorThumbnails = sources(avatar?.path("avatar", "avatarViewModel", "image", "sources")),
            videoThumbnails = stills(id), lengthSeconds = if (live) 0 else length,
            viewCountText = part(statsRow, 0).orEmpty().substringBefore(' '), publishedText = age,
            liveNow = live, isUpcoming = upcoming,
        )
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
        return VideoItem(
            videoId = id, title = runs(r["title"]), author = runs(owner), authorId = authorId,
            authorThumbnails = sources(r.path("avatar", "decoratedAvatarViewModel", "avatar", "avatarViewModel", "image", "sources")),
            videoThumbnails = stills(id), lengthSeconds = if (live) 0 else seconds(runs(r["lengthText"])) ?: 0,
            viewCountText = views.substringBefore(' '), publishedText = runs(r["publishedTimeText"]),
            liveNow = live, isUpcoming = upcoming,
        )
    }

    private fun shortVideo(s: JsonObject, channel: Pair<String, String>?): VideoItem? {
        val id = s["entityId"].text()?.removePrefix("shorts-shelf-item-")?.takeIf { it.isNotEmpty() }
            ?: s.path("onTap", "innertubeCommand", "reelWatchEndpoint", "videoId").text() ?: return null
        val title = s.path("overlayMetadata", "primaryText", "content").text().orEmpty()
        return VideoItem(
            type = "shortVideo", videoId = id, title = title, author = channel?.second.orEmpty(), authorId = channel?.first.orEmpty(),
            videoThumbnails = stills(id), viewCountText = s.path("overlayMetadata", "secondRow").obj()?.get("metadataParts").arr()?.firstOrNull().obj()?.path("text", "content").text().orEmpty().substringBefore(' '),
        )
    }

    /** "1:02:03" or "4:39" as seconds; null for anything else ("LIVE", "SHORTS", a word). */
    internal fun seconds(text: String?): Int? {
        val parts = text?.trim()?.split(':') ?: return null
        if (parts.size !in 2..3 || parts.any { it.isEmpty() || !it.all(Char::isDigit) }) return null
        return parts.fold(0) { acc, p -> acc * 60 + p.toInt() }
    }
}
