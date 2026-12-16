package it.micheledg.materialious.player.playback

/**
 * The saved watch position of a video that started without waiting for it. When the position lands
 * before the player is given its source it becomes the start position of the load itself (the first
 * segment fetched is the right one); when it lands after, it is a seek, but only while the viewer
 * has played under [MAX_PLAYED_MS] and has not sought: a viewer who is already watching, or who
 * jumped, is not pulled back.
 */
class LateResume {
    private var hintVideo: String? = null
    private var hintMs = 0L

    /** The position for [videoId] arrived before its source was attached. */
    @Synchronized fun hint(videoId: String, positionMs: Long) { hintVideo = videoId; hintMs = positionMs }

    /** The position to start [videoId] at, once; null when none arrived. */
    @Synchronized fun take(videoId: String): Long? =
        if (hintVideo == videoId && hintMs > 0) hintMs.also { hintVideo = null } else null

    /** A start of another video than the hint's drops the hint. */
    @Synchronized fun keepOnlyFor(videoId: String) { if (hintVideo != videoId) hintVideo = null }

    companion object {
        const val MAX_PLAYED_MS = 4_000L

        /** Whether a position that arrived late may still move the playhead. */
        fun accepts(playedMs: Long, viewerSeeked: Boolean) = !viewerSeeked && playedMs < MAX_PLAYED_MS
    }
}

/**
 * Holds the history's progress writes until the saved position is known, so a 0 from a video that
 * has only just started never replaces the stored progress. It opens when [settle] is called, or
 * [capMs] after it was made, whichever is first.
 */
class SaveGate(private val clock: () -> Long = System::currentTimeMillis, private val capMs: Long = 15_000) {
    private val created = clock()
    @Volatile private var settled = false

    fun settle() { settled = true }

    val isOpen: Boolean get() = settled || clock() - created >= capMs
}
