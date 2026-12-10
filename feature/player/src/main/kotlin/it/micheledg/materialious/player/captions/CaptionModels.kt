package it.micheledg.materialious.player.captions

/** One entry of `captions.playerCaptionsTracklistRenderer.captionTracks` in a player response. */
data class CaptionTrackInfo(
    val baseUrl: String,
    val languageCode: String,
    val name: String,
    /** True for speech recognition (`kind=asr`), false for captions somebody uploaded. */
    val isAuto: Boolean,
    val isTranslatable: Boolean,
    /** Set when the text is machine-translated from another track (`tlang`). */
    val translatedTo: String? = null,
) {
    /** The address of the timed text in `json3`, translated when [translatedTo] is set. */
    fun json3Url(): String {
        val base = baseUrl.replace(Regex("[?&]fmt=[^&]*"), "")
        val sep = if (base.contains('?')) "&" else "?"
        return base + sep + "fmt=json3" + (translatedTo?.let { "&tlang=$it" } ?: "")
    }
}

/** A piece of timed text: a word of automatic captions, or the whole text of a cue. */
data class CaptionSegment(val startMs: Long, val text: String)

/** One `events[]` entry of json3 or one `<p>` of srv3. */
data class CaptionEvent(val startMs: Long, val endMs: Long, val segments: List<CaptionSegment>) {
    /** Word timings exist when the segments start at different times. */
    val hasWordTimings: Boolean get() = segments.map { it.startMs }.distinct().size > 1
}
