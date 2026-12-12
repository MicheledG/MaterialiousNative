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
) {
    val hasPrevious: Boolean get() = previousIndex != null
    val hasNext: Boolean get() = nextIndex != null
}
