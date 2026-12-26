package it.micheledg.materialious.ui

import android.text.format.DateUtils
import it.micheledg.materialious.data.HistoryEntry
import it.micheledg.materialious.data.PlaylistItem
import it.micheledg.materialious.data.PlaylistVideo
import it.micheledg.materialious.data.Thumbs
import it.micheledg.materialious.data.VideoItem
import it.micheledg.materialious.data.VideoRef
import it.micheledg.materialious.network.BackendException
import java.io.IOException
import java.util.Locale

/** What a video card shows, already resolved: addresses absolute, the length and the date formatted. */
data class VideoCardModel(
    val videoId: String,
    val title: String,
    val channel: String,
    val channelId: String,
    val thumbnailUrl: String?,
    val avatarUrl: String?,
    /** `1:05` or `1:02:03`; null for a live stream or an upcoming premiere. */
    val duration: String?,
    val views: Long?,
    /** Invidious's own text (`4.1M views`) when the count is missing. */
    val viewsText: String,
    /** "3 days ago" in the language Invidious was asked for; empty only when the list carries no date at all. */
    val published: String,
    val live: Boolean,
    val upcoming: Boolean,
    val short: Boolean,
    val ref: VideoRef,
    /** 0..1 of the video already watched; 0 outside the history. */
    val progress: Float = 0f,
    /** True when [published] is the time it was watched, not the publish date. */
    val watched: Boolean = false,
) {
    companion object {
        fun from(video: VideoItem, instance: String, now: Long = System.currentTimeMillis()): VideoCardModel {
            val live = video.liveNow
            val upcoming = video.isUpcoming && !live
            return VideoCardModel(
                videoId = video.videoId,
                title = video.title,
                channel = video.author,
                channelId = video.authorId,
                thumbnailUrl = Thumbs.best(video.videoThumbnails, instance),
                avatarUrl = Thumbs.avatar(video.authorThumbnails, instance),
                duration = if (live || upcoming || video.lengthSeconds <= 0) null else clock(video.lengthSeconds),
                // A live's count is its viewers: its own text ("57 watching") says so, "57 views" would not.
                views = video.viewCount?.takeIf { !upcoming && !live && it > 0 },
                viewsText = if (live || video.viewCount == null || video.viewCount == 0L) video.viewCountText else "",
                published = if (live) "" else publishedLabel(video.publishedText, video.published, now),
                live = live,
                upcoming = upcoming,
                short = video.isShort,
                ref = VideoRef.of(video, instance),
            )
        }

        /** A history row: the length, how far it was watched, and when, in place of a publish date. */
        fun from(entry: HistoryEntry, now: Long = System.currentTimeMillis()): VideoCardModel = VideoCardModel(
            videoId = entry.videoId, title = entry.title, channel = entry.author, channelId = entry.authorId.orEmpty(),
            thumbnailUrl = entry.thumbnail.takeIf { it.isNotBlank() }, avatarUrl = null,
            duration = entry.lengthSeconds.takeIf { it > 0 }?.let(::clock), views = null, viewsText = "",
            published = if (entry.watched > 0) DateUtils.getRelativeTimeSpanString(entry.watched, now, DateUtils.MINUTE_IN_MILLIS, DateUtils.FORMAT_ABBREV_RELATIVE).toString() else "",
            live = false, upcoming = false, short = false,
            watched = true,
            progress = if (entry.lengthSeconds > 0) (entry.progress.toFloat() / entry.lengthSeconds).coerceIn(0f, 1f) else 0f,
            ref = VideoRef(entry.videoId, entry.title, entry.author, entry.authorId.orEmpty(), entry.thumbnail, entry.lengthSeconds),
        )

        fun from(video: PlaylistVideo, instance: String): VideoCardModel = VideoCardModel(
            videoId = video.videoId, title = video.title, channel = video.author, channelId = video.authorId,
            thumbnailUrl = Thumbs.best(video.videoThumbnails, instance), avatarUrl = null,
            duration = video.lengthSeconds.takeIf { it > 0 }?.let(::clock), views = video.viewCount?.takeIf { it > 0 }, viewsText = "",
            published = "", live = false, upcoming = false, short = false,
            ref = VideoRef(video.videoId, video.title, video.author, video.authorId, Thumbs.best(video.videoThumbnails, instance).orEmpty(), video.lengthSeconds, video.viewCount),
        )

        /** Invidious's text when it has one (it follows the `hl` the app asked for), else computed from the epoch. */
        fun publishedLabel(text: String, epochSeconds: Long, now: Long): String = when {
            text.isNotBlank() -> text
            epochSeconds > 0 -> DateUtils.getRelativeTimeSpanString(epochSeconds * 1000, now, DateUtils.MINUTE_IN_MILLIS, DateUtils.FORMAT_ABBREV_RELATIVE).toString()
            else -> ""
        }

        fun clock(seconds: Int): String {
            val h = seconds / 3600
            val m = seconds % 3600 / 60
            val s = seconds % 60
            return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
        }
    }
}

/** 999, 1.2K, 12K, 3.4M: one decimal below 10 of a unit, none above. */
fun compactCount(n: Long, locale: Locale = Locale.getDefault()): String {
    val (unit, suffix) = when {
        n >= 1_000_000_000 -> 1_000_000_000L to "B"
        n >= 1_000_000 -> 1_000_000L to "M"
        n >= 1_000 -> 1_000L to "K"
        else -> return n.toString()
    }
    // Cut, not rounded, and with no zero after the point: 3K, 3.9K, 12K.
    val tenths = n * 10 / unit
    return if (tenths < 100 && tenths % 10 != 0L) String.format(locale, "%.1f%s", tenths / 10.0, suffix) else String.format(locale, "%d%s", tenths / 10, suffix)
}

/** What a playlist row shows. */
data class PlaylistRowModel(val playlistId: String, val title: String, val author: String, val videoCount: Int, val thumbnailUrl: String?) {
    companion object {
        fun from(p: PlaylistItem, instance: String) = PlaylistRowModel(
            p.playlistId, p.title, p.author, p.videoCount, p.playlistThumbnail.takeIf { it.isNotBlank() }?.let { Thumbs.absolute(it, instance) },
        )
    }
}

enum class ProblemKind { Unauthorized, Network, Server, Generic }

/** The kind of failure a list shows: a refused session, a network problem, or anything else. */
fun problemOf(error: Throwable): ProblemKind = when {
    error is BackendException && (error.code == 401 || error.code == 403) -> ProblemKind.Unauthorized
    error is BackendException && error.code >= 500 -> ProblemKind.Server
    error is BackendException -> ProblemKind.Generic
    error is IOException -> ProblemKind.Network
    else -> ProblemKind.Generic
}
