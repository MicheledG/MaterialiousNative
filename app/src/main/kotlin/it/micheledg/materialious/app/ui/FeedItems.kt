package it.micheledg.materialious.app.ui

import it.micheledg.materialious.data.Thumbnail
import it.micheledg.materialious.data.VideoItem
import it.micheledg.materialious.network.FeedVideo

/** A feed entry as the shared list item, so the feed uses the same card as search, channels and playlists. */
fun FeedVideo.toItem(showAvatars: Boolean = true): VideoItem = VideoItem(
    type = if (isShort) "shortVideo" else "video",
    videoId = videoId, title = title, author = author, authorId = authorId,
    authorThumbnails = if (showAvatars) authorThumbnails.map { Thumbnail(it.quality, it.url, it.width, it.height) } else emptyList(),
    videoThumbnails = videoThumbnails.map { Thumbnail(it.quality, it.url, it.width, it.height) },
    lengthSeconds = lengthSeconds, viewCount = viewCount, published = published, publishedText = publishedText,
    liveNow = liveNow, isUpcoming = isUpcoming, premiereTimestamp = premiereTimestamp,
)

/** A recommendation as a feed entry, for the chips' rule; it carries no date, so "Today" never takes it. */
fun VideoItem.toFeedVideo(): FeedVideo = FeedVideo(
    type = type, videoId = videoId, title = title, author = author, authorId = authorId,
    lengthSeconds = lengthSeconds, viewCount = viewCount, published = published, publishedText = publishedText,
    liveNow = liveNow, isUpcoming = isUpcoming, premiereTimestamp = premiereTimestamp,
)
