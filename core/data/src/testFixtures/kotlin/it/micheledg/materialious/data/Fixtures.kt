package it.micheledg.materialious.data

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject

/**
 * Recorded Invidious answers (2026-12-10, the household instance, trimmed to a few items) and the models
 * parsed from them, for the tests and the screenshots of every module.
 */
object Fixtures {
    val json = Json { ignoreUnknownKeys = true; coerceInputValues = true }
    private val api = HttpInvidiousApi(InvidiousConfig("https://yt.example", "https://yt.example", null))

    fun text(name: String): String =
        Fixtures::class.java.getResourceAsStream("/fixtures/$name")?.readBytes()?.toString(Charsets.UTF_8) ?: error("No fixture $name")

    fun element(name: String): JsonElement = json.parseToJsonElement(text(name))

    val searchAll: List<SearchItem> get() = api.parseSearch(element("search-all.json") as JsonArray)
    val searchVideos: List<SearchItem> get() = api.parseSearch(element("search-video.json") as JsonArray)
    val searchChannels: List<SearchItem> get() = api.parseSearch(element("search-channel.json") as JsonArray)
    val searchPlaylists: List<SearchItem> get() = api.parseSearch(element("search-playlist.json") as JsonArray)
    val suggestions: List<String> get() = (element("suggestions.json").jsonObject["suggestions"] as JsonArray).map { (it as kotlinx.serialization.json.JsonPrimitive).content }

    val channel: ChannelDetails get() = json.decodeFromJsonElement(ChannelDetails.serializer(), element("channel.json"))
    val channelVideos: List<VideoItem> get() = api.parseVideos(element("channel-videos.json").jsonObject["videos"])
    val channelShorts: List<VideoItem> get() = api.parseVideos(element("channel-shorts.json").jsonObject["videos"])
    val channelPlaylists: List<PlaylistItem> get() = (element("channel-playlists.json").jsonObject["playlists"] as JsonArray).map { json.decodeFromJsonElement(PlaylistItem.serializer(), it) }
    val playlist: PlaylistDetails get() = json.decodeFromJsonElement(PlaylistDetails.serializer(), element("playlist.json"))
    val video: VideoDetails get() = json.decodeFromJsonElement(VideoDetails.serializer(), element("video-details.json"))
    val comments: List<Comment> get() = (element("comments.json").jsonObject["comments"] as JsonArray).map { json.decodeFromJsonElement(Comment.serializer(), it) }
}

/** An [InvidiousApi] that answers from the fixtures and records what it was asked; override what a test needs. */
open class FakeInvidiousApi : InvidiousApi {
    val calls = mutableListOf<String>()
    var failWith: Exception? = null

    private fun <T> answer(call: String, value: () -> T): T {
        calls += call
        failWith?.let { throw it }
        return value()
    }

    override suspend fun search(query: String, filters: SearchFilters, page: Int) = answer("search $query $filters $page") {
        if (page > 2) emptyList() else when (filters.type) {
            SearchType.Video -> Fixtures.searchVideos
            SearchType.Channel -> Fixtures.searchChannels
            SearchType.Playlist -> Fixtures.searchPlaylists
            SearchType.All -> Fixtures.searchAll
        }
    }

    override suspend fun suggestions(query: String) = answer("suggestions $query") { Fixtures.suggestions }
    override suspend fun channel(channelId: String) = answer("channel $channelId") { Fixtures.channel }

    override suspend fun channelVideos(channelId: String, tab: ChannelTab, sort: ChannelSort, continuation: String?) =
        answer("channelVideos $channelId $tab $sort $continuation") {
            val items = if (tab == ChannelTab.Shorts) Fixtures.channelShorts else Fixtures.channelVideos
            if (tab == ChannelTab.Live) Paged(emptyList(), null) else Paged(items, if (continuation == null) "token-2" else null)
        }

    override suspend fun channelPlaylists(channelId: String, continuation: String?) =
        answer("channelPlaylists $channelId $continuation") { Paged(Fixtures.channelPlaylists, null) }

    override suspend fun video(videoId: String) = answer("video $videoId") { Fixtures.video }

    override suspend fun comments(videoId: String, sort: CommentSort, continuation: String?) = answer("comments $videoId $sort $continuation") {
        CommentsPage(9792, Fixtures.comments, if (continuation == null) "token-2" else null)
    }

    /** Pages (1-based) of a playlist by id, for a list longer than the server sends at once. */
    val playlistPages = mutableMapOf<String, List<List<PlaylistVideo>>>()
    override suspend fun playlist(playlistId: String, page: Int) = answer("playlist $playlistId $page") {
        playlistPages[playlistId]?.let { pages -> Fixtures.playlist.copy(playlistId = playlistId, videos = pages.getOrNull(page - 1).orEmpty()) } ?: Fixtures.playlist
    }

    var personal: List<PlaylistDetails> = emptyList()
    override suspend fun personalPlaylists() = answer("personalPlaylists") { personal }
    override suspend fun createPlaylist(title: String, privacy: PlaylistPrivacy) = answer("createPlaylist $title $privacy") { "PLnew" }
    override suspend fun renamePlaylist(playlistId: String, title: String, privacy: PlaylistPrivacy?, description: String?) = answer("renamePlaylist $playlistId $title") { Unit }
    override suspend fun deletePlaylist(playlistId: String) = answer("deletePlaylist $playlistId") { Unit }
    override suspend fun addToPlaylist(playlistId: String, videoId: String) = answer("addToPlaylist $playlistId $videoId") { Unit }
    override suspend fun removeFromPlaylist(playlistId: String, indexId: String) = answer("removeFromPlaylist $playlistId $indexId") { Unit }

    var subscribed = mutableSetOf<String>()
    override suspend fun subscriptions() = answer("subscriptions") { subscribed.map { Subscription("", it) } }
    override suspend fun subscribe(channelId: String) = answer("subscribe $channelId") { subscribed += channelId; Unit }
    override suspend fun unsubscribe(channelId: String) = answer("unsubscribe $channelId") { subscribed -= channelId; Unit }
}

/** An in-memory [AccountApi]. */
open class FakeAccountApi : AccountApi {
    val calls = mutableListOf<String>()
    val entries = mutableListOf<HistoryEntry>()
    val lists = mutableListOf<PlaylistDetails>()
    val subs = mutableMapOf<String, String>()
    var failWith: Exception? = null

    private fun check(call: String) { calls += call; failWith?.let { throw it } }

    override suspend fun history(page: Int): List<HistoryEntry> { check("history $page"); return entries.sortedByDescending { it.watched }.drop(page * 100).take(100) }
    override suspend fun historyOf(videoIds: List<String>): List<HistoryEntry> { check("historyOf $videoIds"); return entries.filter { it.videoId in videoIds } }
    override suspend fun saveHistory(video: VideoRef, progressSeconds: Int, watched: Long) {
        check("saveHistory ${video.videoId} $progressSeconds")
        entries += HistoryEntry(video.videoId, video.title, video.author, video.authorId, video.thumbnail, video.lengthSeconds, progressSeconds, watched)
    }
    override suspend fun updateProgress(videoId: String, progressSeconds: Int, watched: Long) {
        check("updateProgress $videoId $progressSeconds")
        val i = entries.indexOfFirst { it.videoId == videoId }
        if (i >= 0) entries[i] = entries[i].copy(progress = progressSeconds, watched = watched)
    }
    override suspend fun deleteHistoryItem(videoId: String) { check("deleteHistoryItem $videoId"); entries.removeAll { it.videoId == videoId } }
    override suspend fun clearHistory() { check("clearHistory"); entries.clear() }

    override suspend fun playlists(): List<PlaylistDetails> { check("playlists"); return lists.toList() }
    override suspend fun playlist(playlistId: String, page: Int): PlaylistDetails { check("playlist $playlistId $page"); return lists.first { it.playlistId == playlistId } }
    override suspend fun createPlaylist(title: String): String {
        check("createPlaylist $title")
        val id = BACKEND_PLAYLIST_PREFIX + "id${lists.size + 1}"
        lists += PlaylistDetails(id, title, isListed = false)
        return id
    }
    override suspend fun deletePlaylist(playlistId: String) { check("deletePlaylist $playlistId"); lists.removeAll { it.playlistId == playlistId } }
    override suspend fun addToPlaylist(playlistId: String, video: VideoRef) {
        check("addToPlaylist $playlistId ${video.videoId}")
        val i = lists.indexOfFirst { it.playlistId == playlistId }
        val v = PlaylistVideo(video.videoId, video.title, video.author, video.authorId, indexId = "idx${lists[i].videos.size}", index = lists[i].videos.size)
        lists[i] = lists[i].copy(videos = lists[i].videos + v, videoCount = lists[i].videoCount + 1)
    }
    override suspend fun removeFromPlaylist(playlistId: String, indexId: String) {
        check("removeFromPlaylist $playlistId $indexId")
        val i = lists.indexOfFirst { it.playlistId == playlistId }
        lists[i] = lists[i].copy(videos = lists[i].videos.filter { it.indexId != indexId }, videoCount = lists[i].videoCount - 1)
    }

    override suspend fun subscriptions(): List<Subscription> { check("subscriptions"); return subs.map { Subscription(it.value, it.key) } }
    override suspend fun isSubscribed(channelId: String): Boolean { check("isSubscribed $channelId"); return channelId in subs }
    override suspend fun subscribe(channelId: String, channelName: String) { check("subscribe $channelId"); subs[channelId] = channelName }
    override suspend fun unsubscribe(channelId: String) { check("unsubscribe $channelId"); subs.remove(channelId) }
}
