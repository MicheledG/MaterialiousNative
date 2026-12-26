package it.micheledg.materialious.app.ui

import it.micheledg.materialious.data.ChannelSort
import it.micheledg.materialious.data.ChannelTab
import it.micheledg.materialious.data.DataServices
import it.micheledg.materialious.data.PlaylistRepository
import it.micheledg.materialious.data.PlaylistVideo
import it.micheledg.materialious.data.PlaylistWalk
import it.micheledg.materialious.player.PlayerQueue
import it.micheledg.materialious.player.QueueEntry
import it.micheledg.materialious.player.QueueRepeat
import kotlin.random.Random

/** The playlist the open video was started from: the videos after it play on, and the ones before it are one step back. */
data class PlayQueue(
    val playlistId: String,
    val shuffle: Boolean = false,
    val repeat: QueueRepeat = QueueRepeat.Off,
    /** The order the videos play in while [shuffle] is on (video ids, the one playing first); null is the playlist's order. */
    val order: List<String>? = null,
    /** The video of the list played last, kept while one that is not in it (queued by hand) plays. */
    val at: String? = null,
) {
    /** Shuffle flipped: on makes a new order that starts with [current], off goes back to the playlist's order. */
    fun toggleShuffle(videos: List<String>, current: String, random: Random = Random): PlayQueue =
        if (shuffle) copy(shuffle = false, order = null) else copy(shuffle = true, order = shuffledOrder(videos, at?.takeIf { current !in videos } ?: current, random))

    fun cycleRepeat(): PlayQueue = copy(repeat = repeat.cycled())
}

/** [videos] without repeats in a random order, [current] first so nothing before it is shuffled in front of the one on screen. */
fun shuffledOrder(videos: List<String>, current: String, random: Random = Random): List<String> {
    val rest = videos.distinct().filter { it != current }.shuffled(random)
    return if (current in videos) listOf(current) + rest else rest
}

/** A playlist read for playing: its title and videos in order. */
data class QueueData(val title: String, val videos: List<PlaylistVideo>)

/** Longest queue read, in pages. */
const val QUEUE_PAGES = 5

/** Reads the playlist page by page. Null when the first page cannot be read. */
suspend fun loadQueue(repo: PlaylistRepository, playlistId: String): QueueData? {
    val walk = PlaylistWalk(repo, playlistId)
    val first = attempt { walk.read(1) } ?: return null
    val all = first.details.videos.toMutableList()
    var next = first.next
    repeat(QUEUE_PAGES - 1) {
        val page = next ?: return@repeat
        val step = attempt { walk.read(page) }
        all += step?.details?.videos.orEmpty()
        next = step?.next
    }
    return QueueData(first.details.title, all)
}

private suspend fun <T> attempt(read: suspend () -> T): T? = try {
    read()
} catch (e: kotlin.coroutines.cancellation.CancellationException) {
    throw e
} catch (e: Exception) {
    null
}

/** Where [videoId] stands in [queue], or -1. */
fun QueueData.indexOf(videoId: String): Int = videos.indexOfFirst { it.videoId == videoId }

/**
 * The videos in the order they play: the shuffled order of [play] when there is one, the playlist's order otherwise. A video
 * the playlist holds twice plays once: the place in the queue is a video id, and the second copy would lead back to the first.
 */
fun QueueData.sequence(play: PlayQueue?): List<PlaylistVideo> {
    val order = play?.takeIf { it.shuffle }?.order ?: return videos.distinctBy { it.videoId }
    val byId = videos.associateBy { it.videoId }
    val ordered = order.mapNotNull { byId[it] }
    // A video the order does not know (the list was read again, longer) plays after the rest.
    return ordered + videos.filter { it.videoId !in order }.distinctBy { it.videoId }
}

/**
 * The video that plays after [videoId]: the next of the sequence, the first again when the queue repeats, null at the end.
 * A video that is not in the list is followed by what comes after the one the list was left at.
 */
fun QueueData.next(videoId: String, play: PlayQueue?): PlaylistVideo? {
    val seq = sequence(play)
    var at = seq.indexOfFirst { it.videoId == videoId }
    if (at < 0) at = seq.indexOfFirst { it.videoId == play?.at }
    if (at < 0) return null
    return seq.getOrNull(at + 1) ?: if (play?.repeat == QueueRepeat.All && seq.size > 1) seq.first() else null
}

/**
 * The video before [videoId] in the sequence, the last one when the queue repeats, null at the start. Before a video
 * that is not in the list comes the one the list was left at.
 */
fun QueueData.previous(videoId: String, play: PlayQueue?): PlaylistVideo? {
    val seq = sequence(play)
    val at = seq.indexOfFirst { it.videoId == videoId }
    if (at < 0) return seq.firstOrNull { it.videoId == play?.at }
    return seq.getOrNull(at - 1) ?: if (play?.repeat == QueueRepeat.All && seq.size > 1) seq.last() else null
}

/**
 * What the player shows for [queue] at [videoId]; null when the video is not in it or it has nothing to walk. [play] says how the
 * neighbours are chosen (shuffle, repeat); [onShuffle] and [onRepeat] are the two buttons of the queue sheet.
 */
fun QueueData.forPlayer(
    videoId: String,
    onOpen: (String) -> Unit,
    play: PlayQueue? = null,
    onShuffle: (() -> Unit)? = null,
    onRepeat: (() -> Unit)? = null,
    titleOf: (String) -> String = { it },
): PlayerQueue? {
    val own = indexOf(videoId)
    val at = if (own >= 0) own else play?.at?.let(::indexOf) ?: -1
    if (at < 0 || videos.size < 2) return null
    return PlayerQueue(
        titleOf(title), videos.map { QueueEntry(it.videoId, it.title, it.author) }, at, { i -> videos.getOrNull(i)?.let { onOpen(it.videoId) } },
        previousIndex = previous(videoId, play)?.let { indexOf(it.videoId) }?.takeIf { it >= 0 },
        nextIndex = next(videoId, play)?.let { indexOf(it.videoId) }?.takeIf { it >= 0 },
        shuffle = play?.shuffle == true, repeat = play?.repeat ?: QueueRepeat.Off, onShuffle = onShuffle, onRepeat = onRepeat,
        current = own >= 0,
    )
}

/** Where "Play all" and "Shuffle" start: the video to open, and the queue that plays on from it. */
data class PlayAll(val first: String, val queue: PlayQueue)

/** The start of [playlistId] as [videos] list it (ids in order), in a random order when [shuffle]; null for an empty list. */
fun playAll(playlistId: String, videos: List<String>, shuffle: Boolean, random: Random = Random): PlayAll? {
    val ids = videos.distinct()
    if (ids.isEmpty()) return null
    if (!shuffle) return PlayAll(ids.first(), PlayQueue(playlistId))
    val order = shuffledOrder(ids, ids.random(random), random)
    return PlayAll(order.first(), PlayQueue(playlistId, shuffle = true, order = order))
}

/** The playlist of every upload of [channelId] (UC becomes UU), or null for an id that is not a channel's. */
fun uploadsPlaylistId(channelId: String): String? = channelId.takeIf { it.startsWith("UC") && it.length > 2 }?.let { "UU" + it.drop(2) }

private const val CHANNEL_QUEUE = "channel:"

/**
 * The queue id of a channel's uploads in [sort] order: the uploads list itself for the newest first, otherwise a
 * `channel:<sort>:<id>` key that [loadQueueOf] reads from the channel's Videos tab. Null for an id that is not a channel's.
 */
fun channelQueueId(channelId: String, sort: ChannelSort): String? =
    if (sort == ChannelSort.Newest) uploadsPlaylistId(channelId)
    else channelId.takeIf { it.startsWith("UC") && it.length > 2 }?.let { "$CHANNEL_QUEUE${sort.query}:$it" }

private fun channelQueueOf(queueId: String): Pair<ChannelSort, String>? {
    if (!queueId.startsWith(CHANNEL_QUEUE)) return null
    val (sort, id) = queueId.removePrefix(CHANNEL_QUEUE).split(':', limit = 2).takeIf { it.size == 2 } ?: return null
    return ChannelSort.entries.firstOrNull { it.query == sort }?.let { it to id }
}

/** Reads the queue [queueId] names: a playlist, or a channel's uploads in the order of a sort chip (five pages at most). */
suspend fun loadQueueOf(services: DataServices, queueId: String): QueueData? {
    val (sort, channelId) = channelQueueOf(queueId) ?: return loadQueue(services.playlists, queueId)
    val seen = HashSet<String>()
    val all = mutableListOf<PlaylistVideo>()
    var token: String? = null
    var pages = 0
    do {
        val page = attempt { services.invidious.channelVideos(channelId, ChannelTab.Videos, sort, token) } ?: break
        page.items.filter { !it.isUpcoming && seen.add(it.videoId) && !(services.settings.hideShorts && it.hiddenByHideShorts) }.mapTo(all) {
            PlaylistVideo(it.videoId, it.title, it.author, it.authorId, it.videoThumbnails, it.lengthSeconds, it.viewCount, all.size)
        }
        token = page.next
    } while (token != null && ++pages < QUEUE_PAGES)
    return if (all.isEmpty()) null else QueueData(all.first().author, all)
}
