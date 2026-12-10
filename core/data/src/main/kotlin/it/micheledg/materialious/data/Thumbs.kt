package it.micheledg.materialious.data

/** Picks one address out of the thumbnail lists Invidious sends; relative addresses belong to the instance. */
object Thumbs {
    /** The 16:9 thumbnail nearest to 480 px wide. */
    fun best(thumbnails: List<Thumbnail>, instance: String): String? {
        val usable = thumbnails.filter { it.url.isNotBlank() }
        val pick = usable.filter { it.width in 1..640 && it.height > 0 && Math.abs(it.width / it.height.toDouble() - 16 / 9.0) < 0.15 }
            .maxByOrNull { it.width }
            ?: usable.firstOrNull { it.quality == "medium" }
            ?: usable.firstOrNull()
        return pick?.let { absolute(it.url, instance) }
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
