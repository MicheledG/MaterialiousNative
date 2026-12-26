package it.micheledg.materialious.app.link

import java.net.URI
import java.net.URLDecoder

/** Where a YouTube address leads inside the app. */
sealed interface YouTubeLink {
    /** A video; [startSeconds] comes from `t` or `start`, [playlistId] from `list`; [short] is a `/shorts/` address. */
    data class Video(val id: String, val startSeconds: Int = 0, val playlistId: String? = null, val short: Boolean = false) : YouTubeLink
    data class Playlist(val id: String) : YouTubeLink

    /** A search results page (`/results?search_query=`) or a hashtag page, which is the search for `#tag`. */
    data class Search(val query: String) : YouTubeLink
    data class Channel(val id: String) : YouTubeLink

    /** A channel named by `@handle`, `c/name` or `user/name`: the id has to be looked up first. */
    data class ChannelPath(val path: String) : YouTubeLink

    companion object {
        private val hosts = setOf(
            "youtube.com", "www.youtube.com", "m.youtube.com", "music.youtube.com",
            "youtu.be", "youtube-nocookie.com", "www.youtube-nocookie.com",
        )
        private val videoId = Regex("^[A-Za-z0-9_-]{11}$")
        private val listId = Regex("^[A-Za-z0-9_-]{2,}$")
        private val channelId = Regex("^UC[A-Za-z0-9_-]{22}$")
        private val url = Regex("""https?://[^\s<>"']+""", RegexOption.IGNORE_CASE)
        private val clock = Regex("""^(?:(\d+)h)?(?:(\d+)m)?(?:(\d+)s?)?$""", RegexOption.IGNORE_CASE)

        /** The first YouTube address found in shared text, or `null`. */
        fun fromText(text: String?): YouTubeLink? =
            text?.let { url.findAll(it).firstNotNullOfOrNull { m -> parse(m.value.trimEnd('.', ',', ')', ';')) } }

        fun parse(address: String): YouTubeLink? {
            val uri = runCatching { URI(address.trim()) }.getOrNull() ?: return null
            if (uri.scheme?.lowercase() !in setOf("http", "https")) return null
            val host = uri.host?.lowercase() ?: return null
            if (host !in hosts) return null
            val query = query(uri.rawQuery)
            val segments = uri.rawPath.orEmpty().split('/').filter { it.isNotEmpty() }.map(::decode)
            val list = query["list"]?.takeIf { listId.matches(it) }
            val start = seconds(query["t"] ?: query["start"])

            fun video(id: String?) = id?.takeIf { videoId.matches(it) }?.let { Video(it, start, list) }

            if (host == "youtu.be") return video(segments.firstOrNull())
            val first = segments.firstOrNull() ?: return null
            val second = segments.getOrNull(1)
            return when {
                first == "watch" -> video(query["v"]) ?: list?.let(::Playlist)
                first in setOf("shorts", "live", "embed", "v") && second == "videoseries" -> list?.let(::Playlist)
                first == "shorts" -> video(second)?.copy(short = true)
                first in setOf("live", "embed", "v") -> video(second)
                first == "playlist" -> list?.let(::Playlist)
                first == "results" -> (query["search_query"] ?: query["q"])?.trim()?.takeIf { it.isNotEmpty() }?.let(::Search)
                first == "hashtag" -> second?.takeIf { it.isNotBlank() }?.let { Search("#$it") }
                first.startsWith("@") && first.length > 1 -> ChannelPath(first)
                first == "channel" -> second?.takeIf { channelId.matches(it) }?.let(::Channel)
                first == "c" || first == "user" -> second?.let { ChannelPath("$first/$it") }
                else -> null
            }
        }

        /** `42`, `42s`, `1m30s`, `1h2m3s`; anything else is 0. */
        fun seconds(value: String?): Int {
            val m = value?.let { clock.matchEntire(it.trim()) } ?: return 0
            if (m.groupValues.drop(1).all { it.isEmpty() }) return 0
            val (h, min, s) = m.destructured
            val total = (h.toLongOrNull() ?: 0) * 3600 + (min.toLongOrNull() ?: 0) * 60 + (s.toLongOrNull() ?: 0)
            return total.coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
        }

        private fun query(raw: String?): Map<String, String> = raw.orEmpty().split('&').filter { it.isNotEmpty() }
            .associate { it.substringBefore('=').let(::decode) to it.substringAfter('=', "").let(::decode) }

        private fun decode(s: String) = runCatching { URLDecoder.decode(s, "UTF-8") }.getOrDefault(s)
    }
}
