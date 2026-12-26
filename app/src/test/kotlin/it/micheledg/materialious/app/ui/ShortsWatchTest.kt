package it.micheledg.materialious.app.ui

import it.micheledg.materialious.data.VideoRef
import org.junit.Assert.assertEquals
import org.junit.Test

class ShortsWatchTest {
    private val log = mutableListOf<String>()

    private val watch = ShortsWatch {
        object : WatchRecorder {
            override val hasDetails = true
            override fun known(ref: VideoRef) { log += "opened ${ref.videoId}" }
            override fun onProgress(videoId: String, positionMs: Long, durationMs: Long, unlessNewerThan: Long) { log += "$videoId at $positionMs" }
            override fun finish() = Unit
        }
    }

    private fun ref(id: String) = VideoRef(id, "t", "a", "UC1", "", 0)

    @Test fun `a new round of a Short does not take back how far it got`() {
        watch.shown(ref("a"))
        watch.onProgress("a", 20_000, 25_000)
        watch.onProgress("a", 3_000, 25_000)
        watch.onProgress("a", 25_000, 25_000)
        assertEquals(listOf("opened a", "a at 20000", "a at 25000"), log)
    }

    @Test fun `the Short swiped away still reports after the next one is in view`() {
        watch.shown(ref("a"))
        watch.shown(ref("b"))
        watch.onProgress("a", 9_000, 25_000)
        assertEquals(listOf("opened a", "opened b", "a at 9000"), log)
    }

    @Test fun `a Short seen again is written again from its own start`() {
        watch.shown(ref("a"))
        watch.shown(ref("a"))
        watch.onProgress("a", 20_000, 25_000)
        watch.shown(ref("b"))
        watch.shown(ref("a"))
        watch.onProgress("a", 6_000, 25_000)
        assertEquals(listOf("opened a", "a at 20000", "opened b", "opened a", "a at 6000"), log)
    }

    @Test fun `the same Short opened from another list is written again`() {
        watch.shown(ref("a"))
        watch.newSession()
        watch.onProgress("a", 20_000, 25_000)
        watch.shown(ref("a"))
        assertEquals(listOf("opened a", "a at 20000", "opened a"), log)
    }

    @Test fun `what is not a Short in view is not written`() {
        watch.onProgress("x", 9_000, 25_000)
        assertEquals(emptyList<String>(), log)
    }
}
