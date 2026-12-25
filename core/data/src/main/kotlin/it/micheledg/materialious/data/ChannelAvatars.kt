package it.micheledg.materialious.data

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import kotlin.math.abs

@Serializable
private data class AvatarRow(val id: String, val url: String, val at: Long)

@Serializable
private data class AvatarFile(val version: Int = 1, val rows: List<AvatarRow> = emptyList(), val day: Long = 0, val fetched: Int = 0)

/**
 * The channel pictures one profile has come across, since the feed and the subscription list carry none. Addresses are
 * kept as received, to be resolved against the instance in use when shown. An unreadable file is an empty one; a null
 * [file] keeps nothing on disk. [scope] loads the file and writes it, a while after a change so that many make one write.
 */
class ChannelAvatars(
    private val file: File?,
    scope: CoroutineScope,
    private val clock: () -> Long = System::currentTimeMillis,
    private val json: Json = Json { ignoreUnknownKeys = true },
) {
    private val lock = Any()
    private val disk = Any()

    /** Oldest first. */
    private var rows = LinkedHashMap<String, AvatarRow>()
    private var day = 0L
    private var fetched = 0
    private var dirty = false
    private var loaded = false
    private val asked = HashSet<String>()
    private val changed = Channel<Unit>(Channel.CONFLATED)

    private val _urls = MutableStateFlow<Map<String, String>>(emptyMap())
    val urls: StateFlow<Map<String, String>> = _urls.asStateFlow()

    init {
        scope.launch {
            load()
            for (change in changed) {
                delay(WRITE_AFTER_MS)
                flush()
            }
        }
    }

    fun learn(pictures: List<Pair<String, List<Thumbnail>>>) {
        val found = pictures.mapNotNull { (id, thumbnails) ->
            val url = thumbnails.filter { it.url.isNotBlank() }.minByOrNull { abs(it.width - 88) }?.url
            if (id.isBlank() || url == null) null else id to url
        }
        if (found.isEmpty()) return
        synchronized(lock) {
            val now = clock()
            var differs = false
            found.forEach { (id, url) ->
                if (rows.remove(id)?.url != url) differs = true
                rows[id] = AvatarRow(id, url, now)
            }
            trim()
            if (differs) publish()
            dirty = true
        }
        changed.trySend(Unit)
    }

    fun learnVideos(videos: List<VideoItem>) = learn(videos.map { it.authorId to it.authorThumbnails })

    /** No picture, or one old enough to ask again, and not asked for by [takeFetch] yet. */
    fun wants(channelId: String): Boolean = synchronized(lock) {
        channelId.isNotBlank() && channelId !in asked && rows[channelId].let { it == null || clock() - it.at > STALE_MS }
    }

    /** Counts one request for [channelId] against the day's allowance; false when it is used up. */
    fun takeFetch(channelId: String): Boolean {
        load()
        synchronized(lock) {
            val today = clock() / DAY_MS
            if (day != today) { day = today; fetched = 0 }
            if (fetched >= PER_DAY) return false
            fetched++
            asked += channelId
            dirty = true
        }
        changed.trySend(Unit)
        return true
    }

    /** Reads the file, once. */
    fun load() {
        synchronized(disk) {
            if (loaded) return
            val saved = file?.let { f -> runCatching { json.decodeFromString(AvatarFile.serializer(), f.readText()) }.getOrNull() }?.takeIf { it.version == 1 }
            synchronized(lock) {
                if (saved != null) {
                    // What was learned before the file was read is newer than what it holds.
                    val merged = LinkedHashMap<String, AvatarRow>()
                    saved.rows.forEach { if (it.url.isNotBlank() && it.id !in rows) merged[it.id] = it }
                    merged.putAll(rows)
                    rows = merged
                    day = saved.day
                    fetched = saved.fetched
                    trim()
                    publish()
                }
                loaded = true
            }
        }
    }

    /** Writes what is not yet on disk. */
    fun flush() {
        val target = file ?: return
        load()
        synchronized(disk) {
            val data = synchronized(lock) {
                if (!dirty) return
                dirty = false
                AvatarFile(rows = rows.values.toList(), day = day, fetched = fetched)
            }
            runCatching {
                target.parentFile?.mkdirs()
                val tmp = File(target.parentFile, target.name + ".tmp")
                tmp.writeText(json.encodeToString(AvatarFile.serializer(), data))
                if (!tmp.renameTo(target)) { target.delete(); tmp.renameTo(target) }
            }
        }
    }

    private fun trim() {
        while (rows.size > KEEP) rows.remove(rows.keys.first())
    }

    private fun publish() {
        _urls.value = rows.mapValues { it.value.url }
    }

    companion object {
        const val KEEP = 500
        const val PER_DAY = 40
        const val DAY_MS = 24 * 60 * 60 * 1000L
        const val STALE_MS = 30 * DAY_MS
        const val WRITE_AFTER_MS = 2_000L
    }
}

/**
 * Asks, slowly, for the pictures [ChannelAvatars] lacks: one channel at a time, a few per process, and nothing more
 * after the first failure. One instance lasts as long as the process.
 */
class ChannelAvatarFill {
    private val turn = Mutex()
    private var count = 0
    private var stopped = false

    /** [ids] is read again before each request, so the order on screen is the one followed. */
    suspend fun run(avatars: ChannelAvatars, ids: () -> List<String>, fetch: suspend (channelId: String) -> Unit) = turn.withLock {
        avatars.load()
        while (!stopped && count < PER_PROCESS && ids().any(avatars::wants)) {
            delay(APART_MS)
            val id = ids().firstOrNull(avatars::wants) ?: break
            if (!avatars.takeFetch(id)) break
            count++
            try {
                fetch(id)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // A call given up may also end as a failed one.
                currentCoroutineContext().ensureActive()
                stopped = true
            }
        }
    }

    companion object {
        const val PER_PROCESS = 12
        const val APART_MS = 3_000L
    }
}

/** [inner], remembering every channel picture its answers carry. */
class AvatarLearningApi(private val inner: InvidiousApi, private val avatars: ChannelAvatars) : InvidiousApi by inner {
    override suspend fun search(query: String, filters: SearchFilters, page: Int): List<SearchItem> =
        inner.search(query, filters, page).also { items ->
            avatars.learn(items.mapNotNull {
                when (it) {
                    is SearchItem.Video -> it.video.authorId to it.video.authorThumbnails
                    is SearchItem.Channel -> it.channel.authorId to it.channel.authorThumbnails
                    is SearchItem.Playlist -> null
                }
            })
        }

    override suspend fun channel(channelId: String): ChannelDetails =
        inner.channel(channelId).also { avatars.learn(listOf(channelId to it.authorThumbnails)) }

    override suspend fun channelVideos(channelId: String, tab: ChannelTab, sort: ChannelSort, continuation: String?): Paged<VideoItem> =
        inner.channelVideos(channelId, tab, sort, continuation).also { avatars.learnVideos(it.items) }

    override suspend fun video(videoId: String): VideoDetails = inner.video(videoId).also { d ->
        avatars.learn(listOf(d.authorId to d.authorThumbnails))
        avatars.learnVideos(d.recommendedVideos)
    }

    override suspend fun popular(): List<VideoItem> = inner.popular().also(avatars::learnVideos)

    override suspend fun trending(): List<VideoItem> = inner.trending().also(avatars::learnVideos)
}
