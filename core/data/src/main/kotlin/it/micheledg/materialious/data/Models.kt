package it.micheledg.materialious.data

import kotlinx.serialization.Serializable

@Serializable
data class Thumbnail(val quality: String? = null, val url: String = "", val width: Int = 0, val height: Int = 0)

/**
 * One video of any Invidious list: search, channel tabs, feed, related, playlist. Fields a list does
 * not carry stay at their defaults (a playlist entry has no `published`, a related video no `description`).
 */
@Serializable
data class VideoItem(
    val type: String = "video",
    val videoId: String,
    val title: String = "",
    val author: String = "",
    val authorId: String = "",
    val authorVerified: Boolean = false,
    val authorThumbnails: List<Thumbnail> = emptyList(),
    val videoThumbnails: List<Thumbnail> = emptyList(),
    val description: String = "",
    val lengthSeconds: Int = 0,
    val viewCount: Long? = null,
    val viewCountText: String = "",
    /** Epoch seconds; 0 when the list does not say. */
    val published: Long = 0,
    val publishedText: String = "",
    val liveNow: Boolean = false,
    val isUpcoming: Boolean = false,
    val premiereTimestamp: Long? = null,
) {
    /** The Shorts shelf label, for the card badge. */
    val isShort: Boolean get() = type == "shortVideo"

    /** What "Hide Shorts" removes: the shelf label, or the shared rule (`ShortRule`) by length or `#shorts` title. */
    val hiddenByHideShorts: Boolean
        get() = isShort || it.micheledg.materialious.network.ShortRule.isShort(type, title, lengthSeconds, liveNow, isUpcoming, premiereTimestamp)
}

@Serializable
data class ChannelItem(
    val authorId: String,
    val author: String = "",
    val authorVerified: Boolean = false,
    val authorThumbnails: List<Thumbnail> = emptyList(),
    val subCount: Long = 0,
    val videoCount: Long = 0,
    val channelHandle: String? = null,
    val description: String = "",
)

@Serializable
data class PlaylistItem(
    val playlistId: String,
    val title: String = "",
    val playlistThumbnail: String = "",
    val author: String = "",
    val authorId: String = "",
    val videoCount: Int = 0,
) {
    /** A playlist the Materialious account keeps (encrypted on the backend), not an Invidious one. */
    val isBackend: Boolean get() = playlistId.startsWith(BACKEND_PLAYLIST_PREFIX)
}

const val BACKEND_PLAYLIST_PREFIX = "materialious-"

/** One result of a search; hashtags and anything unreadable are dropped by the parser. */
sealed interface SearchItem {
    data class Video(val video: VideoItem) : SearchItem
    data class Channel(val channel: ChannelItem) : SearchItem
    data class Playlist(val playlist: PlaylistItem) : SearchItem
}

@Serializable
data class ChannelDetails(
    val author: String = "",
    val authorId: String,
    val authorVerified: Boolean = false,
    val authorThumbnails: List<Thumbnail> = emptyList(),
    val authorBanners: List<Thumbnail> = emptyList(),
    val subCount: Long = 0,
    val totalViews: Long = 0,
    /** Epoch seconds; 0 when unknown. */
    val joined: Long = 0,
    val description: String = "",
    val tabs: List<String> = emptyList(),
    val allowedRegions: List<String> = emptyList(),
)

/** A playlist as the playlist page shows it; [videos] is one page. */
@Serializable
data class PlaylistDetails(
    val playlistId: String,
    val title: String = "",
    val author: String = "",
    val authorId: String = "",
    val authorThumbnails: List<Thumbnail> = emptyList(),
    val playlistThumbnail: String = "",
    val description: String = "",
    val videoCount: Int = 0,
    val viewCount: Long = 0,
    val updated: Long = 0,
    val isListed: Boolean = true,
    val videos: List<PlaylistVideo> = emptyList(),
) {
    val isBackend: Boolean get() = playlistId.startsWith(BACKEND_PLAYLIST_PREFIX)
}

@Serializable
data class PlaylistVideo(
    val videoId: String,
    val title: String = "",
    val author: String = "",
    val authorId: String = "",
    val videoThumbnails: List<Thumbnail> = emptyList(),
    val lengthSeconds: Int = 0,
    val viewCount: Long? = null,
    val index: Int = 0,
    /** The id to remove this entry by; Invidious repeats a video, so the video id is not enough. */
    val indexId: String = "",
)

@Serializable
data class VideoDetails(
    val videoId: String,
    val title: String = "",
    val description: String = "",
    val author: String = "",
    val authorId: String = "",
    val authorVerified: Boolean = false,
    val authorThumbnails: List<Thumbnail> = emptyList(),
    val subCountText: String = "",
    val lengthSeconds: Int = 0,
    val viewCount: Long = 0,
    val likeCount: Long = 0,
    val published: Long = 0,
    val publishedText: String = "",
    val liveNow: Boolean = false,
    val isUpcoming: Boolean = false,
    val premiereTimestamp: Long? = null,
    val videoThumbnails: List<Thumbnail> = emptyList(),
    val recommendedVideos: List<VideoItem> = emptyList(),
)

@Serializable
data class CommentReplies(val replyCount: Int = 0, val continuation: String = "")

@Serializable
data class CreatorHeart(val creatorThumbnail: String = "", val creatorName: String = "")

@Serializable
data class Comment(
    val commentId: String = "",
    val author: String = "",
    val authorId: String = "",
    val authorThumbnail: String = "",
    val authorIsChannelOwner: Boolean = false,
    val content: String = "",
    val likeCount: Long = 0,
    val published: Long = 0,
    val publishedText: String = "",
    val isPinned: Boolean = false,
    val isEdited: Boolean = false,
    /** Set when the video's creator hearted the comment. */
    val creatorHeart: CreatorHeart? = null,
    val replies: CommentReplies? = null,
)

data class CommentsPage(val commentCount: Long, val comments: List<Comment>, val continuation: String?)

@Serializable
data class Subscription(val author: String = "", val authorId: String)

/** One entry of the watch history; [progress] is seconds watched. */
data class HistoryEntry(
    val videoId: String,
    val title: String,
    val author: String,
    val authorId: String?,
    val thumbnail: String,
    val lengthSeconds: Int,
    val progress: Int,
    /** Epoch milliseconds. */
    val watched: Long,
)

/** One page of a list that continues by token (channel tabs, comments). */
data class Paged<T>(val items: List<T>, val next: String?)

enum class SearchType(val query: String) { All("all"), Video("video"), Channel("channel"), Playlist("playlist") }
enum class SearchDate(val query: String) { Any(""), Today("today"), Week("week"), Month("month"), Year("year") }
enum class SearchDuration(val query: String) { Any(""), Short("short"), Medium("medium"), Long("long") }
enum class SearchSort(val query: String) { Relevance("relevance"), Rating("rating"), UploadDate("upload_date"), ViewCount("view_count") }

data class SearchFilters(
    val type: SearchType = SearchType.All,
    val date: SearchDate = SearchDate.Any,
    val duration: SearchDuration = SearchDuration.Any,
    val sort: SearchSort = SearchSort.Relevance,
) {
    /** Date and duration only apply to videos; the web client sends them regardless, and so does Invidious. */
    val isDefault: Boolean get() = this == SearchFilters()
}

/** The channel tabs the native app shows, with the Invidious route each reads. */
enum class ChannelTab(val route: String?) {
    Videos("videos"), Shorts("shorts"), Live("streams"), Playlists("playlists"), About(null),
}

enum class ChannelSort(val query: String) { Newest("newest"), Popular("popular"), Oldest("oldest") }

enum class CommentSort(val query: String) { Top("top"), New("new") }

enum class PlaylistPrivacy(val query: String) { Public("public"), Unlisted("unlisted"), Private("private") }

/** What a list needs to know about a video to save it into a playlist or the history. */
data class VideoRef(
    val videoId: String,
    val title: String,
    val author: String,
    val authorId: String,
    val thumbnail: String,
    val lengthSeconds: Int,
    val viewCount: Long? = null,
) {
    companion object {
        fun of(v: VideoItem, instance: String) = VideoRef(
            v.videoId, v.title, v.author, v.authorId, Thumbs.best(v.videoThumbnails, instance).orEmpty(), v.lengthSeconds, v.viewCount,
        )
    }
}
