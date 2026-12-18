package it.micheledg.materialious.player.playback

/**
 * Times the stages between the viewer opening a video and seeing its first frame, from one clock zero
 * (`begin`). Stages: `history-ready`, `plain-answer`, `load-ready`, `player-prepare`, `first-frame`,
 * `details-ready`. Each is marked once per start; [sink] gets one line per mark (the app logs it under
 * the `Startup` tag). Pure, so the order and the numbers are unit tested.
 */
class StartupTrace(
    private val clock: () -> Long = System::currentTimeMillis,
    private val sink: (String) -> Unit = {},
) {
    private var videoId: String? = null
    private var zero = 0L
    private val seen = LinkedHashMap<String, Long>()

    /** Stage name to milliseconds since [begin], in the order they happened. */
    val marks: Map<String, Long> get() = seen

    /**
     * Starts counting for [videoId]. A second call for the same video before its first frame (the
     * screen, then the controller) keeps the clock; a new video or a reopened one resets it.
     */
    @Synchronized fun begin(videoId: String) {
        if (this.videoId == videoId && FIRST_FRAME !in seen) return
        this.videoId = videoId
        zero = clock()
        seen.clear()
    }

    @Synchronized fun mark(stage: String) {
        val id = videoId ?: return
        if (stage in seen) return
        val at = clock() - zero
        seen[stage] = at
        sink("$stage +$at ms ($id)")
    }

    /** A free-form line in the same clock, for events that are not once-per-start stages. */
    @Synchronized fun note(text: String) {
        val id = videoId ?: return
        sink("$text +${clock() - zero} ms ($id)")
    }

    companion object { const val FIRST_FRAME = "first-frame" }
}
