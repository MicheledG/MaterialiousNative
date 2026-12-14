package it.micheledg.materialious.app.data

import it.micheledg.materialious.data.VideoItem
import it.micheledg.materialious.feed.PartialWatch
import it.micheledg.materialious.feed.RecentWatch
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
private data class CachedRecommendation(val item: VideoItem, val source: String, val seed: String? = null)

@Serializable
private data class CachedPartial(val videoId: String, val title: String, val channelId: String, val progress: Double, val at: Long)

@Serializable
private data class CachedRecent(val videoId: String, val title: String, val channelId: String, val at: Long, val completion: Double)

@Serializable
private data class CachedFile(
    val version: Int = 1,
    val feed: List<FeedVideo> = emptyList(),
    val recommendations: List<CachedRecommendation> = emptyList(),
    val watched: Set<String> = emptySet(),
    val seen: Set<String> = emptySet(),
    val progress: Map<String, Double> = emptyMap(),
    val partial: List<CachedPartial> = emptyList(),
    val recent: List<CachedRecent> = emptyList(),
    val titles: Map<String, String> = emptyMap(),
    val historyItems: Map<String, VideoItem> = emptyMap(),
)

/**
 * The inputs of the last Home of one profile, kept in a small file beside the other per-profile files. A missing,
 * unreadable or older-format file is no cache, never an error: Home then waits for the network as it always did.
 */
class HomeCache(private val file: File, private val json: Json = Json { ignoreUnknownKeys = true }) {
    suspend fun read(): CachedHome? = withContext(Dispatchers.IO) {
        runCatching {
            val c = json.decodeFromString(CachedFile.serializer(), file.readText())
            if (c.version != 1 || (c.feed.isEmpty() && c.recommendations.isEmpty())) return@runCatching null
            CachedHome(
                c.feed,
                HomeSignals(
                    recommendations = c.recommendations.mapNotNull { r -> runCatching { Recommendation(r.item, Source.of(r.source), r.seed) }.getOrNull() },
                    watched = c.watched, seen = c.seen, progress = c.progress,
                    partial = c.partial.map { PartialWatch(it.videoId, it.title, it.channelId, it.progress, it.at) },
                    recentWatches = c.recent.map { RecentWatch(it.videoId, it.title, it.channelId, it.at, it.completion) },
                    titles = c.titles, historyItems = c.historyItems,
                ),
            )
        }.getOrNull()
    }

    suspend fun write(feed: List<FeedVideo>, s: HomeSignals) = withContext(Dispatchers.IO) {
        runCatching {
            val data = CachedFile(
                feed = feed.take(MAX_FEED),
                recommendations = s.recommendations.take(MAX_RECOMMENDATIONS).map { CachedRecommendation(it.item, it.source.wire, it.seedVideoId) },
                watched = s.watched, seen = s.seen, progress = s.progress,
                partial = s.partial.map { CachedPartial(it.videoId, it.title, it.channelId, it.progress, it.at) },
                recent = s.recentWatches.map { CachedRecent(it.videoId, it.title, it.channelId, it.at, it.completion) },
                titles = s.titles, historyItems = s.historyItems,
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
