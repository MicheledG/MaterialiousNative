package it.micheledg.materialious.player

/** One video of the queue the player is walking through. */
data class QueueEntry(val videoId: String, val title: String, val author: String)

/** What happens at the end of the queue (and of a video): nothing, the queue starts over, or the same video plays again. */
enum class QueueRepeat {
    Off, All, One;

    /** The next step of the repeat button: off, all, one, off. */
    fun cycled(): QueueRepeat = entries[(ordinal + 1) % entries.size]
}

/**
 * The playlist being played: [entries] in the playlist's order, [index] the one on screen. [onSelect] opens another by its
 * position. Previous and next are [previousIndex] and [nextIndex], positions in [entries]: the neighbours in the list, or in
 * the shuffled order when [shuffle] is on, and the other end when [repeat] is [QueueRepeat.All]. [onShuffle] and [onRepeat]
 * flip those two; null leaves the buttons out.
 */
class PlayerQueue(
    val title: String,
    val entries: List<QueueEntry>,
    val index: Int,
    val onSelect: (Int) -> Unit,
    val previousIndex: Int? = if (index > 0) index - 1 else null,
    val nextIndex: Int? = if (index in -1 until entries.size - 1 && entries.isNotEmpty()) index + 1 else null,
    val shuffle: Boolean = false,
    val repeat: QueueRepeat = QueueRepeat.Off,
    val onShuffle: (() -> Unit)? = null,
    val onRepeat: (() -> Unit)? = null,
    /** What the viewer queued by hand ("Play next", "Add to queue"): it plays before the rest of the list and before autoplay. */
    val upNext: List<QueueEntry> = emptyList(),
    /** Plays the queued video at a position, dropping those before it. */
    val onUpNextPlay: (Int) -> Unit = {},
    val onUpNextRemove: (Int) -> Unit = {},
    /** Moves the queued video at a position one place towards the front. */
    val onUpNextMoveUp: (Int) -> Unit = {},
    val onUpNextClear: () -> Unit = {},
    /** False while a video that is not in the list plays: [index] is then the one the list was left at. */
    val current: Boolean = true,
) {
    val hasPrevious: Boolean get() = previousIndex != null
    val hasNext: Boolean get() = nextIndex != null || upNext.isNotEmpty()

    /** Opens what comes after: the first queued video, else the list's next one. */
    fun openNext() {
        if (upNext.isNotEmpty()) onUpNextPlay(0) else nextIndex?.let(onSelect)
    }

    /** The list part of the queue has more than the video on screen. */
    val hasList: Boolean get() = entries.size > 1
}

/**
 * [base] (the playlist being played, or null) with the hand-made queue in front of it. With no playlist the queue is just the
 * video on screen ([current]) and what was queued.
 */
fun PlayerQueue?.withUpNext(
    current: QueueEntry,
    upNext: List<QueueEntry>,
    onPlay: (Int) -> Unit,
    onRemove: (Int) -> Unit,
    onMoveUp: (Int) -> Unit,
    onClear: () -> Unit,
): PlayerQueue? {
    if (upNext.isEmpty()) return this
    val b = this
    return if (b == null) PlayerQueue(
        title = "", entries = listOf(current), index = 0, onSelect = {}, previousIndex = null, nextIndex = null,
        upNext = upNext, onUpNextPlay = onPlay, onUpNextRemove = onRemove, onUpNextMoveUp = onMoveUp, onUpNextClear = onClear,
    ) else PlayerQueue(
        b.title, b.entries, b.index, b.onSelect, b.previousIndex, b.nextIndex, b.shuffle, b.repeat, b.onShuffle, b.onRepeat,
        upNext, onPlay, onRemove, onMoveUp, onClear, b.current,
    )
}

/** One suggestion on the end screen; [thumbnailUrl] is whatever the host's [EndSuggestions.thumbnail] draws. */
data class EndSuggestion(val videoId: String, val title: String, val author: String, val thumbnailUrl: String?)

/**
 * What the player shows over a finished video when nothing plays on: up to four [items] in a grid and a replay button. The player
 * has no image loader, so the host brings [thumbnail] to draw a picture in the box it is given.
 */
class EndSuggestions(
    val items: List<EndSuggestion>,
    val onOpen: (videoId: String) -> Unit,
    val thumbnail: @androidx.compose.runtime.Composable (url: String?, modifier: androidx.compose.ui.Modifier) -> Unit,
)
