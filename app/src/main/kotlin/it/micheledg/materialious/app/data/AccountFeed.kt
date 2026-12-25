package it.micheledg.materialious.app.data

import it.micheledg.materialious.data.Subscription
import it.micheledg.materialious.data.VideoItem
import it.micheledg.materialious.feed.Age
import it.micheledg.materialious.network.FeedVideo
import it.micheledg.materialious.network.Thumbnail
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.io.IOException

/** What a channel's RSS says of one upload: the exact time, which the channel page lacks, and which ones are Shorts. */
data class RssEntry(val videoId: String, val title: String, val published: Long, val views: Long?, val short: Boolean)

/** Reads `https://www.youtube.com/feeds/videos.xml?channel_id=…`. An entry without an id or a date is skipped. */
object ChannelRss {
    fun url(channelId: String) = "https://www.youtube.com/feeds/videos.xml?channel_id=$channelId"

    private val ENTRY = Regex("<entry>(.*?)</entry>", RegexOption.DOT_MATCHES_ALL)
    private val ID = Regex("<yt:videoId>([\\w-]+)</yt:videoId>")
    private val TITLE = Regex("<title>(.*?)</title>", RegexOption.DOT_MATCHES_ALL)
    private val PUBLISHED = Regex("<published>([^<]+)</published>")
    private val VIEWS = Regex("<media:statistics[^>]*\\bviews=\"(\\d+)\"")
    private val ENTITY = Regex("&(amp|lt|gt|quot|apos|#\\d+|#x[0-9a-fA-F]+);")

    fun parse(xml: String): List<RssEntry> = ENTRY.findAll(xml).mapNotNull { m ->
        val e = m.groupValues[1]
        val id = ID.find(e)?.groupValues?.get(1) ?: return@mapNotNull null
        val at = PUBLISHED.find(e)?.groupValues?.get(1)?.let { runCatching { java.time.OffsetDateTime.parse(it).toEpochSecond() }.getOrNull() } ?: return@mapNotNull null
        RssEntry(id, unescape(TITLE.find(e)?.groupValues?.get(1).orEmpty()), at, VIEWS.find(e)?.groupValues?.get(1)?.toLongOrNull(), "/shorts/$id" in e)
    }.toList()

    private fun unescape(text: String) = ENTITY.replace(text) { m ->
        when (val name = m.groupValues[1]) {
            "amp" -> "&"
            "lt" -> "<"
            "gt" -> ">"
            "quot" -> "\""
            "apos" -> "'"
            else -> {
                val code = if (name.startsWith("#x")) name.drop(2).toIntOrNull(16) else name.drop(1).toIntOrNull()
                code?.takeIf(Character::isValidCodePoint)?.let { String(Character.toChars(it)) } ?: m.value
            }
        }
    }
}

/**
 * The subscriptions feed of an account with no Invidious link: the latest uploads of the channels the Materialious account follows,
 * newest first. Each channel is read from its own page (titles, lengths, live) and its RSS (exact times, Shorts), a few at a time,
 * and kept in [file] so that an opening of the app asks only for the channels not read lately. A channel that fails keeps what it had.
 */
class AccountFeed(
    private val subscriptions: suspend () -> List<Subscription>,
    private val videos: (channelId: String) -> List<VideoItem>,
    private val rss: (channelId: String) -> String,
    private val file: File? = null,
    private val now: () -> Long = System::currentTimeMillis,
) : FeedSource {
    @Serializable
    private data class Channel(val at: Long, val videos: List<FeedVideo>)

    private val json = Json { ignoreUnknownKeys = true }
    private var channels: Map<String, Channel>? = null
    private var merged: List<FeedVideo> = emptyList()

    /** Pages count from 1; the first reads the channels again, the others go on through the same list. */
    @Synchronized
    override fun page(number: Int): List<FeedVideo> {
        if (number <= 1 || channels == null) refresh()
        return merged.drop((number - 1).coerceAtLeast(0) * FEED_PAGE_SIZE).take(FEED_PAGE_SIZE)
    }

    private fun refresh() {
        val known = channels ?: read()
        val followed = runBlocking { subscriptions() }.map { it.authorId }.distinct()
        val stale = followed.filter { id -> known[id]?.let { now() - it.at > FRESH_MS } ?: true }
        val failures = java.util.concurrent.ConcurrentLinkedQueue<Exception>()
        val fetched = runBlocking {
            val turns = Semaphore(AT_ONCE)
            coroutineScope {
                stale.map { id ->
                    async(Dispatchers.IO) {
                        turns.withPermit {
                            try {
                                id to Channel(now(), fetch(id))
                            } catch (e: CancellationException) {
                                throw e
                            } catch (e: Exception) {
                                failures += e
                                null
                            }
                        }
                    }
                }.awaitAll().filterNotNull().toMap()
            }
        }
        val next = followed.mapNotNull { id -> (fetched[id] ?: known[id])?.let { id to it } }.toMap()
        // Nothing to show and nothing answered: the screen says why, instead of "nothing new".
        if (next.isEmpty()) failures.peek()?.let { throw it }
        channels = next
        merged = next.values.flatMap { it.videos }.distinctBy { it.videoId }.sortedByDescending { it.published }
        if (fetched.isNotEmpty() || next.size != known.size) write(next)
    }

    private suspend fun fetch(channelId: String): List<FeedVideo> = coroutineScope {
        val dates = async { runCatching { ChannelRss.parse(runInterruptible { rss(channelId) }) }.getOrDefault(emptyList()) }
        val page = runInterruptible { videos(channelId) }
        val entries = dates.await().associateBy { it.videoId }
        val author = page.firstOrNull()?.author.orEmpty()
        val list = page.map { v ->
            val entry = entries[v.videoId]
            FeedVideo(
                type = v.type, videoId = v.videoId, title = v.title, author = v.author, authorId = channelId,
                authorThumbnails = v.authorThumbnails.map(::thumbnail), videoThumbnails = v.videoThumbnails.map(::thumbnail),
                lengthSeconds = v.lengthSeconds, viewCount = v.viewCount ?: entry?.views,
                published = entry?.published ?: ((now() - (Age.ofText(v.publishedText) ?: 0L)) / 1000),
                publishedText = v.publishedText, liveNow = v.liveNow, isUpcoming = v.isUpcoming, premiereTimestamp = v.premiereTimestamp,
            )
        }
        val listed = list.mapTo(HashSet()) { it.videoId }
        list + entries.values.filter { it.short && it.videoId !in listed }.map { e ->
            FeedVideo(
                type = "shortVideo", videoId = e.videoId, title = e.title, author = author, authorId = channelId,
                videoThumbnails = listOf(Thumbnail("high", "/vi/${e.videoId}/hqdefault.jpg", 480, 360), Thumbnail("medium", "/vi/${e.videoId}/mqdefault.jpg", 320, 180)),
                viewCount = e.views, published = e.published, publishedText = "",
            )
        }
    }

    private fun thumbnail(t: it.micheledg.materialious.data.Thumbnail) = Thumbnail(t.quality, t.url, t.width, t.height)

    private fun read(): Map<String, Channel> =
        runCatching { json.decodeFromString<Map<String, Channel>>(file!!.readText()) }.getOrDefault(emptyMap())

    private fun write(channels: Map<String, Channel>) {
        val target = file ?: return
        try {
            val part = File(target.path + ".part")
            part.writeText(json.encodeToString(channels))
            if (!part.renameTo(target)) part.delete()
        } catch (_: IOException) {
            // The next opening reads the channels again.
        }
    }

    companion object {
        const val FRESH_MS = 10 * 60 * 1000L
        const val AT_ONCE = 6
    }
}
