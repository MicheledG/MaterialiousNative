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
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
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
        _ready.value = true
        _epoch.update { it + 1 }
        syncNow()
        scope.launch {
            while (true) {
                delay(syncEveryMs)
                syncNow()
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
    }

    /** Writes the device copy at once, for when the app is about to go. */
    suspend fun flush() {
        saveJob?.cancel()
        saveNow()
    }

    /** Merges the account's copy into this one and writes the result back; a failure keeps the local profile. */
    suspend fun syncNow() {
        val s = sync ?: return
        lock.withLock {
            val now = clock()
            // A failed read is not "nothing stored": pushing then would overwrite the account's copy with this one alone.
            val read = runCatching { s.pull() }
            if (read.isFailure) return
            val remote = read.getOrNull()
            val before = _profile.value
            val merged = if (remote == null) before else Profiles.merge(before, remote)
            // Edits made while the account was being read stay: merge again with what is current.
            _profile.update { Profiles.merge(it, merged) }
            if (remote != null && _profile.value != before) _epoch.update { it + 1 }
            val text = Profiles.serialize(_profile.value, now)
            prefs.writeFeedProfile(text)
            if (remote == null || dirtyForSync || Profiles.serialize(remote, now) != text) {
                if (runCatching { s.push(text) }.isSuccess) dirtyForSync = false
            }
        }
    }

    // ---- signals ----

    fun recordWatch(channelId: String, title: String, watchedSeconds: Double, durationSeconds: Double) =
        update { p, now -> Signals.recordWatch(p, device, now, WatchSignal(channelId, title, emptyList(), watchedSeconds, durationSeconds)) }

    fun recordLike(channelId: String, title: String) = update { p, now -> Signals.recordLike(p, device, now, channelId, title) }
    fun recordClick(channelId: String) { if (channelId.isNotEmpty()) update { p, now -> Signals.recordClick(p, device, now, channelId) } }
    fun recordImpression(channelId: String) { if (channelId.isNotEmpty()) update { p, now -> Signals.recordImpressions(p, device, now, listOf(channelId)) } }

    // ---- preferences ----

    fun setPriority(channelId: String, priority: Priority) { update { p, now -> Profiles.setPriority(p, channelId, priority, now) }; bump() }
    fun setDiscovery(value: Int) { update { p, now -> Profiles.setDiscovery(p, value, now) }; bump() }
    fun setTopic(kind: PhraseKind, phrase: String, on: Boolean) { update { p, now -> Profiles.setTopicPref(p, kind, phrase, on, now) }; bump() }
    fun upsertGroup(id: String, group: Group) { update { p, now -> Profiles.upsertGroup(p, id, group, now) }; bump() }
    fun deleteGroup(id: String) { update { p, now -> Profiles.deleteGroup(p, id, now) }; bump() }
    fun hideVideo(videoId: String, hidden: Boolean = true) { update { p, now -> Profiles.setHidden(p, HiddenKind.Videos, videoId, hidden, now) }; bump() }
    fun hideChannel(channelId: String, hidden: Boolean = true) { update { p, now -> Profiles.setHidden(p, HiddenKind.Channels, channelId, hidden, now) }; bump() }

    /** Settings, Content: every hidden channel is on Home again. */
    fun resetHiddenChannels() {
        update { p, now ->
            p.prefs.hiddenChannels.filterValues { it.value }.keys.fold(p) { acc, id -> Profiles.setHidden(acc, HiddenKind.Channels, id, false, now) }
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
            dirtyForSync = true
            prefs.writeFeedProfile(Profiles.serialize(_profile.value, clock()))
        }
        bump()
        syncNow()
    }

    fun deviceId(): String = device
}
