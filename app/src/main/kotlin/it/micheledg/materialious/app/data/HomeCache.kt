package it.micheledg.materialious.app.data

import it.micheledg.materialious.data.VideoItem
import it.micheledg.materialious.feed.HomeHistoryEntry
import it.micheledg.materialious.feed.Source
import it.micheledg.materialious.network.FeedVideo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File

/** What the last Home was built from, so the next launch shows it at once and the network only replaces it. */
class CachedHome(val feed: List<FeedVideo>, val signals: HomeSignals)

@Serializable
private data class CachedRecommendation(val item: VideoItem, val source: String, val seed: String? = null, val seedCount: Int = 1)

@Serializable
private data class CachedHistory(
    val videoId: String, val title: String, val authorId: String? = null, val lengthSeconds: Int, val progressSeconds: Double, val watchedMs: Long,
)

@Serializable
private data class CachedFile(
    val version: Int = VERSION,
    val feed: List<FeedVideo> = emptyList(),
    val recommendations: List<CachedRecommendation> = emptyList(),
    val history: List<CachedHistory> = emptyList(),
    val historyItems: Map<String, VideoItem> = emptyMap(),
    val shorts: List<VideoItem> = emptyList(),
)

private const val VERSION = 2

/**
 * The inputs of the last Home of one profile, kept in a small file beside the other per-profile files. A missing,
 * unreadable or older-format file is no cache, never an error: Home then waits for the network as it always did.
 */
class HomeCache(private val file: File, private val json: Json = Json { ignoreUnknownKeys = true }) {
    suspend fun read(): CachedHome? = withContext(Dispatchers.IO) {
        runCatching {
            val c = json.decodeFromString(CachedFile.serializer(), file.readText())
            if (c.version != VERSION || (c.feed.isEmpty() && c.recommendations.isEmpty())) return@runCatching null
            CachedHome(
                c.feed,
                HomeSignals(
                    recommendations = c.recommendations.mapNotNull { r -> runCatching { Recommendation(r.item, Source.of(r.source), r.seed, r.seedCount) }.getOrNull() },
                    history = c.history.map { HomeHistoryEntry(it.videoId, it.title, it.authorId, it.lengthSeconds, it.progressSeconds, it.watchedMs) },
                    historyItems = c.historyItems, shorts = c.shorts,
                ),
            )
        }.getOrNull()
    }

    suspend fun write(feed: List<FeedVideo>, s: HomeSignals) = withContext(Dispatchers.IO) {
        runCatching {
            val data = CachedFile(
                feed = feed.take(MAX_FEED),
                recommendations = s.recommendations.take(MAX_RECOMMENDATIONS).map { CachedRecommendation(it.item, it.source.wire, it.seedVideoId, it.seedCount) },
                history = s.history.map { CachedHistory(it.videoId, it.title, it.authorId, it.lengthSeconds, it.progressSeconds, it.watchedMs) },
                historyItems = s.historyItems, shorts = s.shorts,
            )
            file.parentFile?.mkdirs()
            val tmp = File(file.parentFile, file.name + ".tmp")
            tmp.writeText(json.encodeToString(CachedFile.serializer(), data))
            if (!tmp.renameTo(file)) { file.delete(); tmp.renameTo(file) }
        }
        Unit
    }

    fun delete() { runCatching { file.delete() } }

    private companion object {
        const val MAX_FEED = 60
        const val MAX_RECOMMENDATIONS = 120
    }
}
