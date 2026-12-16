package it.micheledg.materialious.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File

/** A channel's header and the first page of its uploads, as last seen. */
class ChannelSnapshot(val details: ChannelDetails, val videos: List<VideoItem>, val savedAt: Long)

/** Where a channel's Videos tab is kept between visits, so a channel opened once still opens with no network. */
interface ChannelSnapshotStore {
    suspend fun read(channelId: String): ChannelSnapshot?
    suspend fun save(channelId: String, details: ChannelDetails, videos: List<VideoItem>)
}

@Serializable
private data class SnapshotRow(val id: String, val savedAt: Long, val details: ChannelDetails, val videos: List<VideoItem>)

@Serializable
private data class SnapshotFile(val version: Int = 1, val rows: List<SnapshotRow> = emptyList())

/**
 * The snapshots of one profile in one small file, the twenty channels opened last and at most sixty videos each: the same
 * limits as the web's `channelSnapshot`. An empty list never replaces a saved one; an unreadable file is no snapshot.
 */
class FileChannelSnapshots(
    private val file: File,
    private val clock: () -> Long = System::currentTimeMillis,
    private val json: Json = Json { ignoreUnknownKeys = true },
) : ChannelSnapshotStore {
    private val lock = Any()

    override suspend fun read(channelId: String): ChannelSnapshot? = withContext(Dispatchers.IO) {
        synchronized(lock) { load().rows.firstOrNull { it.id == channelId } }
            ?.takeIf { it.videos.isNotEmpty() }
            ?.let { ChannelSnapshot(it.details, it.videos, it.savedAt) }
    }

    override suspend fun save(channelId: String, details: ChannelDetails, videos: List<VideoItem>) {
        if (videos.isEmpty()) return
        withContext(Dispatchers.IO) {
            synchronized(lock) {
                runCatching {
                    val row = SnapshotRow(channelId, clock(), details, videos.take(KEEP))
                    val rows = (listOf(row) + load().rows.filter { it.id != channelId }).take(CHANNELS)
                    file.parentFile?.mkdirs()
                    val tmp = File(file.parentFile, file.name + ".tmp")
                    tmp.writeText(json.encodeToString(SnapshotFile.serializer(), SnapshotFile(rows = rows)))
                    if (!tmp.renameTo(file)) { file.delete(); tmp.renameTo(file) }
                }
            }
        }
    }

    private fun load(): SnapshotFile =
        runCatching { json.decodeFromString(SnapshotFile.serializer(), file.readText()) }.getOrNull()?.takeIf { it.version == 1 } ?: SnapshotFile()

    companion object {
        const val KEEP = 60
        const val CHANNELS = 20
    }
}
