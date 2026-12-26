package it.micheledg.materialious.data

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** What differs per profile and is read from its synced settings. */
data class DataSettings(
    /** The account has an Invidious link: its subscriptions and personal playlists live there. */
    val invidiousLinked: Boolean = false,
    val hideShorts: Boolean = false,
    /** The `watchHistoryEnabled` setting; the web default is on. */
    val watchHistoryEnabled: Boolean = true,
)

/**
 * Subscriptions the way the web client chooses them: the Invidious link when the account has one
 * (the feed reads the same list), else the Materialious account's own encrypted list.
 */
class SubscriptionRepository(
    private val invidious: InvidiousApi,
    private val account: AccountApi?,
    private val settings: DataSettings,
    private val _changes: MutableStateFlow<Int> = MutableStateFlow(0),
) {
    private val useInvidious get() = settings.invidiousLinked

    /** Counts the channels followed and left from this app: what is made from the list is read again when it moves. */
    val changes: StateFlow<Int> = _changes

    /** False when nothing can store a subscription (no link, no account). */
    val available: Boolean get() = useInvidious || account != null

    /** The list as last read, with the changes made here since; null before the first read. */
    @Volatile var known: List<Subscription>? = null
        private set

    /** The channels this profile follows, by name. */
    suspend fun list(): List<Subscription> {
        val at = _changes.value
        val read = when {
            useInvidious -> invidious.subscriptions()
            account != null -> account.subscriptions()
            else -> emptyList()
        }.sortedBy { it.author.lowercase() }
        // One read across a change is older than what is known.
        if (_changes.value == at) known = read
        return read
    }

    /** What is [known] stands in for a server that does not answer; throws when that is nothing: a failure is not "not subscribed". */
    suspend fun isSubscribed(channelId: String): Boolean = try {
        when {
            useInvidious -> invidious.subscriptions().any { it.authorId == channelId }
            account != null -> account.isSubscribed(channelId)
            else -> false
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        known?.any { it.authorId == channelId } ?: throw e
    }

    suspend fun subscribe(channelId: String, channelName: String) {
        when {
            useInvidious -> invidious.subscribe(channelId)
            account != null -> account.subscribe(channelId, channelName)
            else -> error("No place to keep subscriptions")
        }
        known = known?.let { l -> if (l.any { it.authorId == channelId }) l else (l + Subscription(channelName, channelId)).sortedBy { it.author.lowercase() } }
        _changes.update { it + 1 }
    }

    suspend fun unsubscribe(channelId: String) {
        when {
            useInvidious -> invidious.unsubscribe(channelId)
            account != null -> account.unsubscribe(channelId)
            else -> error("No place to keep subscriptions")
        }
        known = known?.filterNot { it.authorId == channelId }
        _changes.update { it + 1 }
    }
}

/**
 * The playlist that stands for "Watch later". There is no such list on the servers, so it is an ordinary private playlist
 * with this exact title, made the first time something is saved to it; screens show it under the translated name.
 */
const val WATCH_LATER_TITLE = "Watch later"

/**
 * The playlist that stands for the Likes. Neither server has a like, so it is an ordinary private playlist with this
 * exact title, made on the first Like; screens show it under the translated name.
 */
const val LIKED_TITLE = "Liked videos"

/** A playlist row for the library and the "add to playlist" sheet. */
data class PlaylistSummary(val playlistId: String, val title: String, val videoCount: Int, val thumbnail: String, val backend: Boolean) {
    val isWatchLater: Boolean get() = title == WATCH_LATER_TITLE
    val isLiked: Boolean get() = title == LIKED_TITLE
}

/** What a quick save to Watch later did. */
enum class WatchLaterSave { Added, AlreadyThere }

/** Where a new playlist is created. */
enum class PlaylistProvider { Invidious, Materialious }

private const val MAX_PLAYLIST_PAGES = 200

/**
 * Personal playlists from both places the web client reads: the Materialious account (private, encrypted) and
 * the linked Invidious account. Either may be missing.
 */
class PlaylistRepository(
    private val invidious: InvidiousApi,
    private val account: AccountApi?,
    private val settings: DataSettings,
    private val instance: String,
    private val _changes: MutableStateFlow<Int> = MutableStateFlow(0),
) {
    val providers: List<PlaylistProvider> = buildList {
        if (account != null) add(PlaylistProvider.Materialious)
        if (settings.invidiousLinked) add(PlaylistProvider.Invidious)
    }

    private val lock = Mutex()
    /** Held by a Like and a save to Watch later from the look at the list to the change made from it, so two quick taps do not cross. */
    private val changing = Mutex()
    private var cache: List<PlaylistDetails>? = null
    /** Why the last read is missing one of the two places; null when it had both. */
    private var missing: Throwable? = null

    /** The count of [changes] the [cache] was read at: one that has moved since makes it old, whoever made the change. */
    private var cacheAt = 0

    /** Counts every change to the playlists (create, rename, delete, add, remove), so an open list knows to read again. */
    val changes: StateFlow<Int> = _changes

    /** Forget what was read; the next call asks again. */
    suspend fun invalidate() {
        lock.withLock { cache = null }
        _changes.update { it + 1 }
    }

    suspend fun all(force: Boolean = false): List<PlaylistDetails> = lock.withLock {
        val at = _changes.value
        if (!force && cacheAt == at) cache?.let { return it }
        val (read, failed) = fetch()
        missing = failed
        // Half of the playlists is not kept: the next call asks again.
        cache = read.takeIf { failed == null }
        cacheAt = at
        read
    }

    /**
     * Reads again what another device may have changed, and only then counts it in [changes]: a read that fails, in full
     * or by half, leaves what was read before. The lists stay readable meanwhile.
     */
    suspend fun refresh() {
        val at = _changes.value
        val (read, failed) = fetch()
        if (failed != null) return
        lock.withLock {
            // A change made meanwhile has already told everybody, and is newer than this read.
            if (_changes.compareAndSet(at, at + 1)) {
                cache = read
                cacheAt = at + 1
                missing = null
            }
        }
    }

    /** Both places, and why one of them is missing from the answer. */
    private suspend fun fetch(): Pair<List<PlaylistDetails>, Throwable?> {
        var failed: Throwable? = null
        val read = coroutineScope {
            val mine = account?.let { async { runCatching { it.playlists() } } }
            val theirs = if (settings.invidiousLinked) async { runCatching { invidious.personalPlaylists() } } else null
            val results = listOfNotNull(mine?.await(), theirs?.await())
            // Both sources failing is an error; one failing shows the other, like the web client.
            if (results.isNotEmpty() && results.all { it.isFailure }) throw results.first().exceptionOrNull()!!
            failed = results.firstNotNullOfOrNull { it.exceptionOrNull() }
            results.flatMap { it.getOrDefault(emptyList()) }.map { d -> async { whole(d) } }.awaitAll()
        }
        return read to failed
    }

    /** Before a list that was not found counts as not there: it may be in the place that did not answer. */
    private suspend fun failWhenHalfRead() { lock.withLock { missing }?.let { throw it } }

    /**
     * An Invidious list answers with its first 100 videos. Liked videos and Watch later are read to the end, so a video
     * liked long ago still shows as liked and can be taken back; other lists page as they are opened.
     */
    private suspend fun whole(list: PlaylistDetails): PlaylistDetails {
        if (list.isBackend || (list.title != LIKED_TITLE && list.title != WATCH_LATER_TITLE) || list.videoCount <= list.videos.size) return list
        val videos = list.videos.toMutableList()
        val seen = videos.mapTo(HashSet()) { it.indexId.ifEmpty { it.videoId } }
        var page = 2
        while (videos.size < list.videoCount && page <= MAX_PLAYLIST_PAGES) {
            val more = runCatching { invidious.playlist(list.playlistId, page).videos }.getOrNull() ?: break
            val fresh = more.filter { seen.add(it.indexId.ifEmpty { it.videoId }) }
            if (fresh.isEmpty()) break
            videos += fresh
            page++
        }
        return list.copy(videos = videos)
    }

    /** Watch later first when there is one, then the rest in the order the servers gave. */
    suspend fun summaries(force: Boolean = false): List<PlaylistSummary> = all(force).map {
        PlaylistSummary(it.playlistId, it.title, if (it.videoCount > 0) it.videoCount else it.videos.size, Thumbs.absolute(it.playlistThumbnail, instance), it.isBackend)
    }.sortedWith(compareByDescending<PlaylistSummary> { it.isWatchLater }.thenByDescending { it.isLiked })

    /**
     * The id of Watch later, made first when it does not exist; null when the profile has nowhere to keep playlists.
     * Only to open the list, [fresh] false takes the id already read.
     */
    suspend fun watchLaterId(fresh: Boolean = true): String? {
        if (!fresh) all().firstOrNull { it.title == WATCH_LATER_TITLE }?.let { return it.playlistId }
        // Read anew before a change: another device may have made or deleted the list, or changed what is in it.
        all(force = true).firstOrNull { it.title == WATCH_LATER_TITLE }?.let { return it.playlistId }
        failWhenHalfRead()
        val provider = providers.firstOrNull() ?: return null
        return create(WATCH_LATER_TITLE, provider)
    }

    /** The id of the Liked videos list, made first when it does not exist; null when the profile has nowhere to keep playlists. */
    suspend fun likedId(create: Boolean = true, fresh: Boolean = true): String? {
        if (!fresh) all().firstOrNull { it.title == LIKED_TITLE }?.let { return it.playlistId }
        all(force = true).firstOrNull { it.title == LIKED_TITLE }?.let { return it.playlistId }
        if (!create) return null
        failWhenHalfRead()
        val provider = providers.firstOrNull() ?: return null
        return create(LIKED_TITLE, provider)
    }

    /** The videos of the Liked videos list, all of them, empty when there is none. Throws when the list may be in the place that did not answer. */
    suspend fun likedIds(): Set<String> {
        val list = all().firstOrNull { it.title == LIKED_TITLE }
        if (list == null) failWhenHalfRead()
        return list?.videos?.mapTo(HashSet()) { it.videoId }.orEmpty()
    }

    /** Likes [video] (adds it to the list) or takes the Like back (removes it); false when the profile has nowhere to keep it. */
    suspend fun setLiked(video: VideoRef, liked: Boolean): Boolean = changing.withLock {
        if (liked) {
            val id = likedId() ?: return@withLock false
            val list = all().firstOrNull { it.playlistId == id }
            if (list == null || entriesOf(list, video.videoId).isEmpty()) add(id, video)
        } else {
            val list = all(force = true).firstOrNull { it.title == LIKED_TITLE }
            if (list == null) {
                failWhenHalfRead()
                return@withLock true
            }
            entriesOf(list, video.videoId).forEach { remove(list.playlistId, it.indexId) }
        }
        true
    }

    /**
     * Puts [video] into Watch later without a question, making the list on the first use. Null when the profile has nowhere to
     * keep playlists; [WatchLaterSave.AlreadyThere] leaves a video that is in the list alone.
     */
    suspend fun saveToWatchLater(video: VideoRef): WatchLaterSave? = changing.withLock {
        val id = watchLaterId() ?: return@withLock null
        val list = all().firstOrNull { it.playlistId == id }
        if (list != null && entriesOf(list, video.videoId).isNotEmpty()) return@withLock WatchLaterSave.AlreadyThere
        add(id, video)
        WatchLaterSave.Added
    }

    suspend fun create(title: String, provider: PlaylistProvider, privacy: PlaylistPrivacy = PlaylistPrivacy.Private): String {
        val id = when (provider) {
            PlaylistProvider.Materialious -> (account ?: error("No Materialious account")).createPlaylist(title)
            PlaylistProvider.Invidious -> invidious.createPlaylist(title, privacy)
        }
        invalidate()
        return id
    }

    /** Only Invidious playlists can be renamed; the account's backend has no such route. */
    suspend fun rename(playlistId: String, title: String, description: String? = null) {
        require(!playlistId.startsWith(BACKEND_PLAYLIST_PREFIX)) { "Materialious playlists cannot be renamed" }
        invidious.renamePlaylist(playlistId, title, description = description)
        invalidate()
    }

    suspend fun delete(playlistId: String) {
        if (playlistId.startsWith(BACKEND_PLAYLIST_PREFIX)) (account ?: error("No Materialious account")).deletePlaylist(playlistId)
        else invidious.deletePlaylist(playlistId)
        invalidate()
    }

    suspend fun add(playlistId: String, video: VideoRef) {
        if (playlistId.startsWith(BACKEND_PLAYLIST_PREFIX)) (account ?: error("No Materialious account")).addToPlaylist(playlistId, video)
        else invidious.addToPlaylist(playlistId, video.videoId)
        invalidate()
    }

    suspend fun remove(playlistId: String, indexId: String) {
        if (playlistId.startsWith(BACKEND_PLAYLIST_PREFIX)) (account ?: error("No Materialious account")).removeFromPlaylist(playlistId, indexId)
        else invidious.removeFromPlaylist(playlistId, indexId)
        invalidate()
    }

    /**
     * The playlist page, either kind, as its server cuts it: 100 videos of a personal list, up to 200 that overlap the page
     * before for a YouTube one. [PlaylistWalk] reads a list without the repeats.
     */
    suspend fun page(playlistId: String, page: Int): PlaylistDetails =
        if (playlistId.startsWith(BACKEND_PLAYLIST_PREFIX)) (account ?: error("No Materialious account")).playlist(playlistId, page)
        else invidious.playlist(playlistId, page)

    /**
     * The entries of [videoId] in a playlist, for the add or remove choice. Invidious embeds only the first
     * 100 videos of a personal playlist, so a longer one is not searched past that here.
     */
    suspend fun entriesOf(playlist: PlaylistDetails, videoId: String): List<PlaylistVideo> = playlist.videos.filter { it.videoId == videoId }
}

/**
 * Reads a playlist from the beginning. Invidious answers a page of a YouTube playlist with up to 200 videos and the pages
 * overlap (page 2 starts at the 51st), so only the entries not given yet are given, and a page's size says nothing of the end.
 */
class PlaylistWalk(private val repo: PlaylistRepository, private val playlistId: String) {
    private val seen = HashSet<String>()

    /** The new entries of a page, and the page to read after it; null at the end. */
    data class Step(val details: PlaylistDetails, val next: Int?)

    /** Reads [page]; the first one starts the walk anew. */
    suspend fun read(page: Int): Step {
        val details = repo.page(playlistId, page)
        if (page == 1) seen.clear()
        val fresh = details.videos.filter { seen.add(it.indexId.ifEmpty { "${it.index}:${it.videoId}" }) }
        val done = fresh.isEmpty() || details.videoCount > 0 && seen.size >= details.videoCount
        // A page starts at or before its hundred: the ones already read whole are passed over.
        val next = if (done) null else maxOf(page + 1, (details.videos.maxOf { it.index } + 1) / PAGE + 1)
        return Step(details.copy(videos = fresh), next)
    }

    private companion object { const val PAGE = 100 }
}

/** The watch history of the Materialious account (encrypted on the backend). Empty and inert without an account. */
class HistoryRepository(
    private val account: AccountApi?,
    private val settings: DataSettings,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    val available: Boolean get() = account != null && settings.watchHistoryEnabled

    /** One page of the backend's list, newest first. The backend counts from 0; [recent] is for callers that want the newest. */
    suspend fun page(page: Int): List<HistoryEntry> = if (available) account!!.history(page) else emptyList()

    /** The newest [pages] pages in one list. Only the first page failing is an error; an empty page is the end. */
    suspend fun recent(pages: Int = 1): List<HistoryEntry> = read(pages).also { latest = it }

    /** What [recent] last answered, without the videos removed since; null before the first answer. */
    @Volatile
    var latest: List<HistoryEntry>? = null
        private set

    private suspend fun read(pages: Int): List<HistoryEntry> {
        val all = page(0).toMutableList()
        for (n in 1 until pages) {
            if (all.isEmpty()) break
            val next = try { page(n) } catch (e: kotlin.coroutines.cancellation.CancellationException) { throw e } catch (e: Exception) { break }
            if (next.isEmpty()) break
            all += next
        }
        return all
    }
    suspend fun of(videoIds: List<String>): List<HistoryEntry> = if (available) account!!.historyOf(videoIds) else emptyList()
    suspend fun delete(videoId: String) { account?.deleteHistoryItem(videoId); latest = latest?.filter { it.videoId != videoId }; onProgress?.invoke(videoId, 0, 0) }
    suspend fun clear() { account?.clearHistory(); latest = null; onCleared?.invoke() }

    /** Told after each recorded progress (id, seconds watched, length), so the bars on cards follow without a look-up. */
    var onProgress: ((String, Int, Int) -> Unit)? = null
    var onCleared: (() -> Unit)? = null

    /** Adds [video] to the history when it is new; a known video keeps its progress. */
    suspend fun recordOpened(video: VideoRef, at: Long = clock()) {
        if (!available) return
        if (account!!.historyOf(listOf(video.videoId)).none { it.videoId == video.videoId }) account.saveHistory(video, 0, at)
    }

    /**
     * Records progress for [video] as reached [at]: saved when new, else its progress and time updated. False, with nothing
     * written, when the row is newer (another device watched since) or an old retry finds no row for a video that had
     * one ([existed]: it was deleted).
     */
    suspend fun record(
        video: VideoRef, progressSeconds: Int, at: Long = clock(), existed: Boolean = true, unlessNewerThan: Long = at,
    ): Boolean {
        if (!available) return false
        val row = account!!.historyOf(listOf(video.videoId)).firstOrNull { it.videoId == video.videoId }
        if (row == null) {
            if (existed && clock() - at > RETRY_MS) return false
            account.saveHistory(video, progressSeconds, at)
        } else {
            if (row.watched > minOf(at, unlessNewerThan)) return false
            account.updateProgress(video.videoId, progressSeconds, at)
        }
        onProgress?.invoke(video.videoId, progressSeconds, video.lengthSeconds)
        return true
    }

    private companion object { const val RETRY_MS = 60_000L }
}

/** The change counts of a profile, given to each of its [DataServices] in turn: a page made with the ones before hears of a change too. */
class DataChanges {
    internal val subscriptions = MutableStateFlow(0)
    internal val playlists = MutableStateFlow(0)
}

/**
 * Everything the browsing features of one profile read and write. The app builds one per profile scope and
 * hands it to the feature screens; a profile switch builds another.
 */
class DataServices(
    val invidious: InvidiousApi,
    val account: AccountApi?,
    val settings: DataSettings,
    /** The Invidious origin, for relative thumbnail addresses. */
    val instance: String,
    /** The searches kept on this device; null hides the list of earlier searches. */
    val searchHistory: SearchHistoryStore? = null,
    /** The Videos tab of the channels opened last; null keeps none. */
    val channelSnapshots: ChannelSnapshotStore? = null,
    /** What YouTube itself suggests next to a video: Invidious often answers a video with no suggestions at all. */
    private val youtubeRelated: (suspend (videoId: String) -> List<VideoItem>)? = null,
    changes: DataChanges = DataChanges(),
) {
    @Volatile private var lastRelated: Pair<String, List<VideoItem>>? = null

    /** The suggestions of a video [details] came without: the page, the end screen and autoplay ask for the same list. Empty on a failure. */
    suspend fun relatedTo(details: VideoDetails): List<VideoItem> {
        if (details.recommendedVideos.isNotEmpty()) return details.recommendedVideos
        lastRelated?.let { (id, list) -> if (id == details.videoId) return list }
        val found = try {
            youtubeRelated?.invoke(details.videoId).orEmpty()
        } catch (e: kotlin.coroutines.cancellation.CancellationException) {
            throw e
        } catch (e: Exception) {
            emptyList()
        }
        if (found.isNotEmpty()) lastRelated = details.videoId to found
        return found
    }

    val subscriptions = SubscriptionRepository(invidious, account, settings, changes.subscriptions)
    val playlists = PlaylistRepository(invidious, account, settings, instance, changes.playlists)
    val history = HistoryRepository(account, settings)

    /** The watched fraction of any video, for the bars on cards. */
    val watchProgress = WatchProgress(history, kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.IO)).also { w ->
        history.onProgress = w::record
        history.onCleared = w::reset
    }
}
