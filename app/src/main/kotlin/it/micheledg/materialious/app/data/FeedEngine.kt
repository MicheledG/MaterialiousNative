package it.micheledg.materialious.app.data

import it.micheledg.materialious.feed.HiddenKind
import it.micheledg.materialious.feed.Group
import it.micheledg.materialious.feed.PhraseKind
import it.micheledg.materialious.feed.Priority
import it.micheledg.materialious.feed.Profile
import it.micheledg.materialious.feed.Profiles
import it.micheledg.materialious.feed.Signals
import it.micheledg.materialious.feed.Takeout
import it.micheledg.materialious.feed.TakeoutSeed
import it.micheledg.materialious.feed.WatchSignal
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** What a Takeout import found, for the result line in Settings. */
data class TakeoutSummary(val videos: Int, val channels: Int, val subscriptions: Int)

/**
 * The Home feed profile of one account on this device: held in memory, written to the device's store a moment
 * after every change, and merged with the copy in the account's keyValue rows (see [FeedProfileSync]) when the
 * app starts, goes to the background and every [syncEveryMs]. Without a sync (no account to talk to) the profile
 * stays local.
 */
class FeedEngine(
    private val scope: CoroutineScope,
    private val prefs: LocalPrefs,
    private val sync: FeedProfileSync? = null,
    private val clock: () -> Long = System::currentTimeMillis,
    private val syncEveryMs: Long = 10 * 60 * 1000L,
    private val saveDelayMs: Long = 1_500L,
) {
    private val _profile = MutableStateFlow(Profile.EMPTY)
    val profile: StateFlow<Profile> = _profile.asStateFlow()

    /** Bumps when the profile changes in a way that should re-rank Home (an import, a reset, a merge). */
    private val _epoch = MutableStateFlow(0)
    val epoch: StateFlow<Int> = _epoch.asStateFlow()

    private val _ready = MutableStateFlow(false)
    val ready: StateFlow<Boolean> = _ready.asStateFlow()

    private val _synced = MutableStateFlow(false)

    /** True once the account's copy has been read and merged at least once since the engine started. */
    val synced: StateFlow<Boolean> = _synced.asStateFlow()

    private val seen = MutableStateFlow(emptyMap<String, Shown>())
    /** Cards counted since the app started: once each, like the web. */
    private val shownNow = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()

    private val lock = Mutex()
    private var device = "local"
    private var saveJob: Job? = null
    private var dirtyForSync = false

    /** Loads the stored profile, takes over the legacy hidden lists, pulls the account's copy and starts the sync loop. */
    suspend fun start() {
        device = prefs.feedDeviceId()
        var p = prefs.feedProfile.first()?.let(Profiles::parse) ?: Profile.EMPTY
        val legacy = prefs.homeHidden.first()
        if (legacy.videos.isNotEmpty() || legacy.channels.isNotEmpty()) {
            val now = clock()
            legacy.videos.forEach { p = Profiles.setHidden(p, HiddenKind.Videos, it, true, now) }
            legacy.channels.forEach { p = Profiles.setHidden(p, HiddenKind.Channels, it, true, now) }
            prefs.writeFeedProfile(Profiles.serialize(p, now))
            prefs.clearHomeHidden()
        }
        _profile.value = p
        seen.value = SeenCards.decode(prefs.feedSeen.first())
        _epoch.update { it + 1 }
        // The account's copy is read before Home asks for candidates, but a slow network does not hold Home back.
        val first = scope.async { syncNow() }
        withTimeoutOrNull(FIRST_SYNC_WAIT_MS) { first.await() }
        _ready.value = true
        scope.launch {
            var ok = first.await()
            while (true) {
                delay(if (ok) syncEveryMs else minOf(syncEveryMs, RETRY_MS))
                ok = syncNow()
            }
        }
    }

    /** Applies [change] to the profile; the device store is written shortly after, the account on the next sync. */
    fun update(change: (Profile, Long) -> Profile) {
        val now = clock()
        _profile.update { change(it, now) }
        dirtyForSync = true
        scheduleSave()
    }

    private fun scheduleSave() {
        saveJob?.cancel()
        saveJob = scope.launch {
            delay(saveDelayMs)
            saveNow()
        }
    }

    private suspend fun saveNow() {
        val text = Profiles.serialize(_profile.value, clock())
        prefs.writeFeedProfile(text)
        prefs.writeFeedSeen(SeenCards.encode(seen.value))
    }

    /** Writes the device copy at once, for when the app is about to go. */
    suspend fun flush() {
        saveJob?.cancel()
        saveNow()
    }

    /** [flush] when a change still waits to be written. */
    suspend fun flushPending() { if (saveJob?.isActive == true) flush() }

    /**
     * Merges the account's copy into this one and writes the result back; true when the account was read.
     * A failed or unreadable read keeps the local profile and writes nothing: pushing then would put this device's
     * copy over the account's. A damaged copy (see [FeedProfileSync.settled]) is replaced by this device's own.
     */
    suspend fun syncNow(): Boolean {
        val s = sync ?: return false
        return withContext(Dispatchers.IO) {
            lock.withLock {
                val read = try {
                    s.settled()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    null
                }
                if (read == null || read is FeedProfileSync.Remote.Unreadable) return@withLock false
                // A device that has learned nothing leaves the repair to one that has. The account was read, so it may
                // still learn from its own history.
                if (read is FeedProfileSync.Remote.Damaged && _profile.value.channels.isEmpty()) {
                    _synced.value = true
                    return@withLock false
                }
                val now = clock()
                val found = read as? FeedProfileSync.Remote.Found
                val remote = found?.profile
                val before = _profile.value
                // Edits made while the account was being read stay: merge with what is current.
                if (remote != null) _profile.update { Profiles.merge(it, remote) }
                if (remote != null && _profile.value != before) _epoch.update { it + 1 }
                val text = Profiles.serialize(_profile.value, now)
                prefs.writeFeedProfile(text)
                // The size budget may trim a tenth of the channels at a time; a bigger loss without a newer reset is a bug.
                val next = Profiles.parse(text)
                val shrinks = remote != null && next.channels.size < remote.channels.size * MIN_KEPT && next.epoch <= remote.epoch
                if (!shrinks && (remote == null || dirtyForSync || Profiles.serialize(remote, now) != text)) {
                    val stored = found?.chunks ?: (read as? FeedProfileSync.Remote.Damaged)?.chunks ?: 0
                    if (runCatching { s.push(text, stored) }.isSuccess) dirtyForSync = false
                }
                _synced.value = true
                true
            }
        }
    }

    /**
     * Seeds the profile once from the app's own watch history: only when the account's copy has been merged in
     * ([synced]) and the profile still has no channels, no reset and no earlier seed. Returns whether it seeded.
     */
    suspend fun seedFromHistory(history: List<it.micheledg.materialious.feed.HistoryEntry>): Boolean {
        if (history.isEmpty() || !_synced.value) return false
        val seeded = lock.withLock {
            if (!Takeout.shouldSeedFromHistory(_profile.value)) return@withLock false
            val now = clock()
            _profile.update { Takeout.applyHistorySeed(it, Takeout.seedFromAppHistory(history, now), now) }
            _epoch.update { it + 1 }
            dirtyForSync = true
            prefs.writeFeedProfile(Profiles.serialize(_profile.value, now))
            true
        }
        if (seeded) syncNow()
        return seeded
    }

    // ---- signals ----

    fun recordWatch(channelId: String, title: String, watchedSeconds: Double, durationSeconds: Double) =
        update { p, now -> Signals.recordWatch(p, device, now, WatchSignal(channelId, title, emptyList(), watchedSeconds, durationSeconds)) }

    fun recordLike(channelId: String, title: String) = update { p, now -> Signals.recordLike(p, device, now, channelId, title) }
    fun recordClick(channelId: String) { if (channelId.isNotEmpty()) update { p, now -> Signals.recordClick(p, device, now, channelId) } }
    fun recordImpression(channelId: String, videoId: String = "") {
        if (videoId.isNotEmpty() && shownNow.add(videoId)) {
            seen.update { SeenCards.add(it, listOf(videoId), clock()) }
            scheduleSave()
        }
        if (channelId.isNotEmpty()) update { p, now -> Signals.recordImpressions(p, device, now, listOf(channelId)) }
    }

    /** videoId to times its card was shown on this device. */
    fun seenCounts(now: Long = clock()): Map<String, Int> = SeenCards.counts(seen.value, now)

    // ---- preferences ----

    fun setPriority(channelId: String, priority: Priority) { update { p, now -> Profiles.setPriority(p, channelId, priority, now) }; bump() }
    fun setDiscovery(value: Int) { update { p, now -> Profiles.setDiscovery(p, value, now) }; bump() }
    fun setTopic(kind: PhraseKind, phrase: String, on: Boolean) { update { p, now -> Profiles.setTopicPref(p, kind, phrase, on, now) }; bump() }
    fun upsertGroup(id: String, group: Group) { update { p, now -> Profiles.upsertGroup(p, id, group, now) }; bump() }
    fun deleteGroup(id: String) { update { p, now -> Profiles.deleteGroup(p, id, now) }; bump() }
    fun hideVideo(videoId: String, hidden: Boolean = true) { update { p, now -> Profiles.setHidden(p, HiddenKind.Videos, videoId, hidden, now) }; bump() }
    fun hideChannel(channelId: String, hidden: Boolean = true) { update { p, now -> Profiles.setHidden(p, HiddenKind.Channels, channelId, hidden, now) }; bump() }

    /**
     * "Not interested": the video is hidden, its channel gets a "less" push (a second one makes it Never on Home) and its
     * topics lose weight. Returns what undoes it.
     */
    fun notInterested(videoId: String, channelId: String, title: String): () -> Unit {
        val before = Profiles.priorityOf(_profile.value, channelId)
        update { p, now -> Signals.recordNotInterested(p, device, now, videoId, channelId, title) }
        bump()
        return { update { p, now -> Signals.undoNotInterested(p, device, now, videoId, channelId, title, before) }; bump() }
    }

    /** "Don't recommend channel": Never on Home at once. Returns what undoes it. */
    fun dontRecommend(channelId: String): () -> Unit {
        val before = Profiles.priorityOf(_profile.value, channelId)
        update { p, now -> Signals.recordDontRecommend(p, now, channelId) }
        bump()
        return { update { p, now -> Profiles.setPriority(Profiles.setHidden(p, HiddenKind.Channels, channelId, false, now), channelId, before, now) }; bump() }
    }

    /** Settings, Content: every hidden channel is on Home again, and no longer Never on Home. */
    fun resetHiddenChannels() {
        update { p, now ->
            p.prefs.hiddenChannels.filterValues { it.value }.keys.fold(p) { acc, id ->
                val shown = Profiles.setHidden(acc, HiddenKind.Channels, id, false, now)
                if (Profiles.priorityOf(shown, id) == Priority.Never) Profiles.setPriority(shown, id, Priority.Normal, now) else shown
            }
        }
        bump()
    }

    private fun bump() { _epoch.update { it + 1 } }

    // ---- Takeout and reset ----

    /** Folds an import into the profile; importing the same export again changes nothing. */
    fun importTakeout(seed: TakeoutSeed): TakeoutSummary {
        update { p, _ -> Takeout.applySeed(p, seed) }
        bump()
        return TakeoutSummary(seed.stats.historyEntries, seed.stats.channels, seed.stats.subscriptions)
    }

    /**
     * Forgets what was learned (counters and topics) and keeps the explicit preferences. The new reset epoch travels
     * with the profile, so every other device drops its older signals the next time it syncs.
     */
    suspend fun reset() {
        lock.withLock {
            saveJob?.cancel()
            _profile.update { Profiles.resetLearning(it, clock()) }
            seen.value = emptyMap()
            shownNow.clear()
            dirtyForSync = true
            prefs.writeFeedSeen("")
            prefs.writeFeedProfile(Profiles.serialize(_profile.value, clock()))
        }
        bump()
        syncNow()
    }

    fun deviceId(): String = device
}

/** A write that would leave less than this share of the account's channels is refused. */
private const val MIN_KEPT = 0.8

/** How long Home waits for the account's copy of the profile at start; the sync goes on in the background after that. */
private const val FIRST_SYNC_WAIT_MS = 8_000L

/** The pause before a sync is tried again after one that could not read the account. */
private const val RETRY_MS = 60_000L
