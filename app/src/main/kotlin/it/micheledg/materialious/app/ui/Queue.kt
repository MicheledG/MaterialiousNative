package it.micheledg.materialious.app.ui

import it.micheledg.materialious.data.PlaylistRepository
import it.micheledg.materialious.data.PlaylistVideo
import it.micheledg.materialious.player.PlayerQueue
import it.micheledg.materialious.player.QueueEntry

/** The playlist the open video was started from: the videos after it play on, and the ones before it are one step back. */
data class PlayQueue(val playlistId: String)

/** A playlist read for playing: its title and videos in order. */
data class QueueData(val title: String, val videos: List<PlaylistVideo>)

/** Longest queue read: five pages of a hundred. */
const val QUEUE_PAGES = 5

/** Reads the playlist page by page; a page shorter than a hundred is the last. Null when the first page cannot be read. */
suspend fun loadQueue(repo: PlaylistRepository, playlistId: String): QueueData? {
    val first = runCatching { repo.page(playlistId, 1) }.getOrNull() ?: return null
    val all = first.videos.toMutableList()
    var last = first.videos.size
    var page = 2
    while (last >= PAGE && page <= QUEUE_PAGES) {
        val next = runCatching { repo.page(playlistId, page) }.getOrNull()?.videos ?: break
        all += next
        last = next.size
        page++
    }
    return QueueData(first.title, all)
}

private const val PAGE = 100

/** Where [videoId] stands in [queue], or -1. */
fun QueueData.indexOf(videoId: String): Int = videos.indexOfFirst { it.videoId == videoId }

/** What the player shows for [queue] at [videoId]; null when the video is not in it or it has nothing to walk. */
fun QueueData.forPlayer(videoId: String, onOpen: (String) -> Unit, titleOf: (String) -> String = { it }): PlayerQueue? {
    val at = indexOf(videoId)
    if (at < 0 || videos.size < 2) return null
    return PlayerQueue(titleOf(title), videos.map { QueueEntry(it.videoId, it.title, it.author) }, at) { i -> videos.getOrNull(i)?.let { onOpen(it.videoId) } }
}

/** The video after [videoId], or null at the end. */
fun QueueData.after(videoId: String): PlaylistVideo? = videos.getOrNull(indexOf(videoId).let { if (it < 0) return null else it + 1 })
