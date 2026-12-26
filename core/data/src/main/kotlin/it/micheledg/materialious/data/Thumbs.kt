package it.micheledg.materialious.data

/** Picks one address out of the thumbnail lists Invidious sends; relative addresses belong to the instance. */
object Thumbs {
    /**
     * The largest still Invidious lists for a video, the ceiling a card may ask for. The picture is
     * cropped to 16:9 where it is drawn, so the 4:3 stills (their black bars cropped away) count by
     * their width. The 168 px frames from the middle of the video and the 120 px default are no
     * candidates. [candidates] steps down from here to the size the card needs.
     */
    fun best(thumbnails: List<Thumbnail>, instance: String): String? {
        val usable = thumbnails.filter { it.url.isNotBlank() }
        val pick = usable.filter { it.quality !in FRAMES && it.width >= 320 }.maxByOrNull { it.width }
            ?: usable.firstOrNull { it.quality == "medium" }
            ?: usable.firstOrNull()
        return pick?.let { absolute(it.url, instance) }
    }

    private class Rung(val name: String, val width: Int)

    /** The stills the image host keeps for every video, widest first; the card width picks the rung. */
    private val ladder = listOf(Rung("maxresdefault", 1280), Rung("sddefault", 640), Rung("hqdefault", 480), Rung("mqdefault", 320))
    private val still = Regex("""^(.*/vi(?:_webp)?/[^/]+/)(maxres|maxresdefault|sddefault|hq720|hqdefault|mqdefault)(\.[A-Za-z0-9]+)(.*)$""")
    private val FRAMES = setOf("start", "middle", "end")

    /**
     * Addresses to try for a still drawn [widthPx] wide, best first: the smallest rung of the ladder
     * that is not blurrier than the card (a tenth of slack), then each smaller one. [url] sets the
     * ceiling. The widest rung is missing for some videos and the host answers 404; the caller moves
     * to the next address then. An address that is not one of the ladder's stills comes back alone.
     */
    fun candidates(url: String, widthPx: Int): List<String> {
        val m = still.matchEntire(url) ?: return listOf(url)
        val top = when (m.groupValues[2]) {
            "maxres", "maxresdefault" -> 0
            "sddefault" -> 1
            "hq720" -> 0
            "hqdefault" -> 2
            else -> 3
        }
        fun at(r: Rung) = m.groupValues[1] + r.name + m.groupValues[3] + m.groupValues[4]
        val wanted = ladder.withIndex().lastOrNull { (i, r) -> i >= top && r.width * 10 >= widthPx * 9 }?.index ?: top
        return ladder.drop(wanted).map(::at)
    }

    /**
     * Addresses to try for a still drawn in a box taller than wide (a Short), best first. The landscape still holds the
     * upright cover in its middle, so the height sets its size; a box wider than the 405 px that middle has at most takes the
     * cover in the video's own shape (1080 px, several times heavier) first.
     */
    fun portrait(url: String, widthPx: Int, heightPx: Int): List<String> {
        val landscape = candidates(url, heightPx * 16 / 9)
        val m = still.matchEntire(url)?.takeIf { widthPx * 9 > 405 * 10 } ?: return landscape
        return listOf(m.groupValues[1] + "oardefault" + m.groupValues[3] + m.groupValues[4]) + landscape
    }

    /** The avatar nearest to 88 px. */
    fun avatar(thumbnails: List<Thumbnail>, instance: String): String? =
        thumbnails.filter { it.url.isNotBlank() }.minByOrNull { Math.abs(it.width - 88) }?.let { absolute(it.url, instance) }

    /** The widest banner. */
    fun banner(thumbnails: List<Thumbnail>, instance: String): String? =
        thumbnails.filter { it.url.isNotBlank() }.maxByOrNull { it.width }?.let { absolute(it.url, instance) }

    fun absolute(url: String, instance: String): String = when {
        url.startsWith("//") -> "https:$url"
        url.startsWith("/") -> instance.trimEnd('/') + url
        else -> url
    }
}
