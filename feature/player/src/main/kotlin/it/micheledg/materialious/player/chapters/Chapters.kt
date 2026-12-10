package it.micheledg.materialious.player.chapters

data class Chapter(val startMs: Long, val title: String)

/** Chapters of one video: lookup by position and the previous/next jumps of the controls. */
class Chapters(chapters: List<Chapter>) {
    val list: List<Chapter> = chapters.sortedBy { it.startMs }
    val isEmpty: Boolean get() = list.isEmpty()

    /** Index of the chapter playing at [positionMs], or -1 before the first one. */
    fun indexAt(positionMs: Long): Int = list.indexOfLast { it.startMs <= positionMs }

    fun at(positionMs: Long): Chapter? = list.getOrNull(indexAt(positionMs))

    /** Start of the next chapter, or null in the last one. */
    fun next(positionMs: Long): Long? = list.getOrNull(indexAt(positionMs) + 1)?.startMs

    /**
     * Like a media player's previous: within [restartWithinMs] of a chapter's start it goes to the
     * chapter before, later it restarts the current one. Null when there is no chapter.
     */
    fun previous(positionMs: Long, restartWithinMs: Long = 3_000): Long? {
        val i = indexAt(positionMs)
        if (i < 0) return null
        val current = list[i]
        return if (positionMs - current.startMs > restartWithinMs || i == 0) current.startMs else list[i - 1].startMs
    }

    /** End of chapter [index], for marker drawing; the video's end for the last one. */
    fun endOf(index: Int, durationMs: Long): Long = list.getOrNull(index + 1)?.startMs ?: durationMs

    companion object {
        private val line = Regex("""^\s*[-•*]?\s*\(?((?:\d{1,2}:)?\d{1,2}:\d{2})\)?\s*[-–—:|.]*\s*(.+?)\s*$""")

        /**
         * Reads chapters the way YouTube does from a description: a list of `m:ss Title` lines that
         * starts at 0:00, has at least three entries and spaces them at least ten seconds apart.
         */
        fun fromDescription(description: String?, durationMs: Long = Long.MAX_VALUE): Chapters {
            if (description.isNullOrBlank()) return Chapters(emptyList())
            val found = description.lineSequence().mapNotNull { l ->
                val m = line.matchEntire(l) ?: return@mapNotNull null
                Chapter(parseClock(m.groupValues[1]), m.groupValues[2])
            }.toList()
            if (found.size < 3 || found.first().startMs != 0L) return Chapters(emptyList())
            for (i in 1 until found.size) if (found[i].startMs - found[i - 1].startMs < 10_000) return Chapters(emptyList())
            return Chapters(found.filter { it.startMs < durationMs })
        }

        fun parseClock(text: String): Long =
            text.split(':').map { it.toLong() }.fold(0L) { acc, part -> acc * 60 + part } * 1000
    }
}
