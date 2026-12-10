package it.micheledg.materialious.app.ui

import it.micheledg.materialious.network.FeedVideo
import it.micheledg.materialious.network.Thumbnail
import java.util.Locale

/** What a feed card shows, already formatted. Built from Invidious's list item. */
data class VideoCardModel(
    val videoId: String,
    val title: String,
    val channel: String,
    val thumbnailUrl: String?,
    val avatarUrl: String?,
    /** `1:05` or `1:02:03`; null for a live stream or an upcoming premiere. */
    val duration: String?,
    val viewsCompact: String?,
    val published: String,
    val live: Boolean,
    val upcoming: Boolean,
) {
    companion object {
        fun from(video: FeedVideo, instance: String, locale: Locale = Locale.getDefault(), showAvatars: Boolean = true): VideoCardModel {
            val live = video.liveNow
            val upcoming = video.isUpcoming
            return VideoCardModel(
                videoId = video.videoId,
                title = video.title,
                channel = video.author,
                thumbnailUrl = pickThumbnail(video.videoThumbnails, instance),
                avatarUrl = if (showAvatars) pickAvatar(video.authorThumbnails, instance) else null,
                duration = if (live || upcoming || video.lengthSeconds <= 0) null else clock(video.lengthSeconds),
                viewsCompact = video.viewCount?.takeIf { !upcoming }?.let { compactCount(it, locale) },
                published = video.publishedText,
                live = live,
                upcoming = upcoming,
            )
        }

        /** The 16:9 thumbnail nearest to 480 px wide; relative addresses belong to [instance]. */
        fun pickThumbnail(thumbnails: List<Thumbnail>, instance: String): String? {
            val usable = thumbnails.filter { it.url.isNotBlank() }
            val best = usable.filter { it.width in 1..640 && it.height > 0 && Math.abs(it.width / it.height.toDouble() - 16 / 9.0) < 0.15 }
                .maxByOrNull { it.width }
                ?: usable.firstOrNull { it.quality == "medium" }
                ?: usable.firstOrNull()
            return best?.let { absolute(it.url, instance) }
        }

        fun pickAvatar(thumbnails: List<Thumbnail>, instance: String): String? =
            thumbnails.filter { it.url.isNotBlank() }.minByOrNull { Math.abs(it.width - 88) }?.let { absolute(it.url, instance) }

        private fun absolute(url: String, instance: String): String = when {
            url.startsWith("//") -> "https:$url"
            url.startsWith("/") -> instance.trimEnd('/') + url
            else -> url
        }

        fun clock(seconds: Int): String {
            val h = seconds / 3600
            val m = seconds % 3600 / 60
            val s = seconds % 60
            return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
        }

        /** 999, 1.2K, 12K, 3.4M: one decimal below 10 of a unit, none above. */
        fun compactCount(n: Long, locale: Locale = Locale.getDefault()): String {
            val (value, suffix) = when {
                n >= 1_000_000_000 -> n / 1e9 to "B"
                n >= 1_000_000 -> n / 1e6 to "M"
                n >= 1_000 -> n / 1e3 to "K"
                else -> return n.toString()
            }
            return if (value < 10) String.format(locale, "%.1f%s", value, suffix) else String.format(locale, "%d%s", value.toLong(), suffix)
        }
    }
}
