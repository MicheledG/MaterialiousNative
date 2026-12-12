package it.micheledg.materialious.player

/** One video of the queue the player is walking through. */
data class QueueEntry(val videoId: String, val title: String, val author: String)

/**
 * The playlist being played: [entries] in order, [index] the one on screen. [onSelect] opens another by its position.
 * Previous and next are the neighbours of [index]; there is no wrap-around.
 */
class PlayerQueue(
    val title: String,
    val entries: List<QueueEntry>,
    val index: Int,
    val onSelect: (Int) -> Unit,
) {
    val hasPrevious: Boolean get() = index > 0
    val hasNext: Boolean get() = index in -1 until entries.size - 1 && entries.isNotEmpty()
}
