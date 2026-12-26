package it.micheledg.materialious.app.ui

import it.micheledg.materialious.data.VideoRef

/**
 * The Shorts watched, for the history. A Short starts over at its end, so what is written is how far it got and not where
 * the last round was left. The one swiped away reports once more after the next is in view: the last few are kept.
 */
class ShortsWatch(private val newRecorder: () -> WatchRecorder) {
    private class Watched(val recorder: WatchRecorder, var furthestMs: Long = 0)

    private val recent = LinkedHashMap<String, Watched>()

    private var inView: String? = null

    /** A Short seen again later is a new viewing: it goes back to the top of the history and starts counting anew. */
    fun shown(ref: VideoRef) {
        if (ref.videoId == inView) return
        inView = ref.videoId
        recent.remove(ref.videoId)
        recent[ref.videoId] = Watched(newRecorder().also { it.known(ref) })
        if (recent.size > KEPT) recent.remove(recent.keys.first())
    }

    /** Shorts was opened or left: the one in view then, opened again, is a new viewing. Its last report still counts. */
    fun newSession() { inView = null }

    fun onProgress(videoId: String, positionMs: Long, durationMs: Long) {
        val w = recent[videoId] ?: return
        if (positionMs <= w.furthestMs) return
        w.furthestMs = positionMs
        w.recorder.onProgress(videoId, positionMs, durationMs)
    }

    private companion object { const val KEPT = 3 }
}
