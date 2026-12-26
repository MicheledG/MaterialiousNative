package it.micheledg.materialious.app.data

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import it.micheledg.materialious.settings.CaptionSize
import it.micheledg.materialious.settings.StartTab
import it.micheledg.materialious.settings.ThemeMode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.io.File

/** What one profile keeps on this device only: nothing here is synced to the account. */
data class LocalValues(
    /** Null until the viewer picks one; the account's `darkMode` stands in meanwhile. */
    val themeMode: ThemeMode? = null,
    val dynamicColor: Boolean = true,
    val startTab: StartTab = StartTab.Home,
    val backgroundPlay: Boolean = true,
    val pictureInPicture: Boolean = true,
    /**
     * The account's `subtitleSettings.fontSize` is chosen for a television or a computer; the same step is far too
     * large on a phone, so this device has its own.
     */
    val captionSize: CaptionSize = CaptionSize.Medium,
)

/** What the viewer chose to keep off Home: single videos, newest last, and whole channels (Subscriptions still lists them). */
data class HomeHidden(val videos: List<String> = emptyList(), val channels: Set<String> = emptySet()) {
    companion object {
        /** Older hidden videos fall away past this many; a video is hidden for good reason only while it is still around. */
        const val MAX_VIDEOS = 500
    }
}

/** A profile's device-only settings in a Preferences DataStore of its own, so a switch never mixes them. */
class LocalPrefs(private val store: DataStore<Preferences>) {
    val values: Flow<LocalValues> = store.data.map { p ->
        LocalValues(
            themeMode = p[THEME]?.let { name -> ThemeMode.entries.firstOrNull { it.name == name } },
            dynamicColor = p[DYNAMIC] ?: true,
            startTab = p[START_TAB]?.let { name -> StartTab.entries.firstOrNull { it.name == name } } ?: StartTab.Home,
            backgroundPlay = p[BACKGROUND] ?: true,
            pictureInPicture = p[PIP] ?: true,
            captionSize = p[CAPTION_SIZE]?.let { name -> CaptionSize.entries.firstOrNull { it.name == name } } ?: CaptionSize.Medium,
        )
    }

    /** The searches made on this device with this profile, newest first. */
    val searches: Flow<List<String>> = store.data.map { p -> p[SEARCHES]?.split('\n')?.filter { it.isNotBlank() }.orEmpty() }

    val searchHistory: it.micheledg.materialious.data.SearchHistoryStore = object : it.micheledg.materialious.data.SearchHistoryStore {
        override val items = searches
        override suspend fun add(query: String) = edit { list -> it.micheledg.materialious.data.SearchHistoryRules.added(list, query) }
        override suspend fun remove(query: String) = edit { list -> list.filterNot { it == query } }
        override suspend fun clear() = edit { emptyList() }
    }

    /** The videos and channels hidden from Home on this device. */
    val homeHidden: Flow<HomeHidden> = store.data.map { p ->
        HomeHidden(lines(p[HIDDEN_VIDEOS]), lines(p[HIDDEN_CHANNELS]).toSet())
    }

    suspend fun hideVideo(videoId: String) = store.edit { p ->
        p[HIDDEN_VIDEOS] = (lines(p[HIDDEN_VIDEOS]).filterNot { it == videoId } + videoId).takeLast(HomeHidden.MAX_VIDEOS).joinToString("\n")
    }

    suspend fun unhideVideo(videoId: String) = store.edit { p ->
        val next = lines(p[HIDDEN_VIDEOS]).filterNot { it == videoId }
        if (next.isEmpty()) p.remove(HIDDEN_VIDEOS) else p[HIDDEN_VIDEOS] = next.joinToString("\n")
    }

    suspend fun hideChannel(channelId: String) = store.edit { p ->
        p[HIDDEN_CHANNELS] = (lines(p[HIDDEN_CHANNELS]).filterNot { it == channelId } + channelId).joinToString("\n")
    }

    suspend fun unhideChannel(channelId: String) = store.edit { p ->
        val next = lines(p[HIDDEN_CHANNELS]).filterNot { it == channelId }
        if (next.isEmpty()) p.remove(HIDDEN_CHANNELS) else p[HIDDEN_CHANNELS] = next.joinToString("\n")
    }

    /** Empties the legacy hidden lists once the engine profile has taken them over. */
    suspend fun clearHomeHidden() = store.edit { p -> p.remove(HIDDEN_VIDEOS); p.remove(HIDDEN_CHANNELS) }

    /** The Home feed profile as the canonical JSON the engine stores (see `core/feed`); null before the first write. */
    val feedProfile: Flow<String?> = store.data.map { p -> p[FEED_PROFILE] }

    /** The hand-made queue (see [UserQueue]) as JSON; null when empty. */
    val userQueue: Flow<String?> = store.data.map { p -> p[USER_QUEUE] }

    suspend fun writeUserQueue(text: String?) { store.edit { p -> if (text == null) p.remove(USER_QUEUE) else p[USER_QUEUE] = text } }

    suspend fun writeFeedProfile(text: String) { store.edit { p -> p[FEED_PROFILE] = text } }

    /** The synced settings changed here that the account has not taken yet. */
    val unsentSettings: Flow<Set<String>> = store.data.map { p -> lines(p[UNSENT_SETTINGS]).toSet() }

    suspend fun addUnsentSettings(keys: Set<String>) = store.edit { p -> p[UNSENT_SETTINGS] = (lines(p[UNSENT_SETTINGS]).toSet() + keys).joinToString("\n") }

    suspend fun removeUnsentSetting(key: String) = store.edit { p ->
        val next = lines(p[UNSENT_SETTINGS]) - key
        if (next.isEmpty()) p.remove(UNSENT_SETTINGS) else p[UNSENT_SETTINGS] = next.joinToString("\n")
    }

    /** How often each Home card was shown (see [SeenCards]); null when none was. */
    val feedSeen: Flow<String?> = store.data.map { p -> p[FEED_SEEN] }

    suspend fun writeFeedSeen(text: String) { store.edit { p -> if (text.isEmpty()) p.remove(FEED_SEEN) else p[FEED_SEEN] = text } }

    /** This install's id in the feed profile, made once: a device writes only its own counters. */
    suspend fun feedDeviceId(): String {
        store.data.first()[FEED_DEVICE]?.let { return it }
        val fresh = java.util.UUID.randomUUID().toString().replace("-", "").take(8)
        var chosen = fresh
        store.edit { p -> chosen = p[FEED_DEVICE] ?: fresh.also { p[FEED_DEVICE] = it } }
        return chosen
    }

    /** What the viewer has seen of each channel's uploads, for the dot on the Subscriptions strip. */
    val seenUploads: Flow<SeenUploads> = store.data.map { p ->
        SeenUploads(
            baseline = p[SEEN_BASELINE] ?: Long.MAX_VALUE,
            seen = lines(p[SEEN_UPLOADS]).mapNotNull { l -> l.split('\t').takeIf { it.size == 2 }?.let { it[0] to (it[1].toLongOrNull() ?: return@mapNotNull null) } }.toMap(),
        )
    }

    /** Fixes the time before which nothing counts as new, once: a first install must not light every channel. */
    suspend fun ensureSeenBaseline(nowSeconds: Long) = store.edit { p -> if (p[SEEN_BASELINE] == null) p[SEEN_BASELINE] = nowSeconds }

    /** The viewer opened [channelId]: its uploads up to [atSeconds] are seen. */
    suspend fun markUploadsSeen(channelId: String, atSeconds: Long) = store.edit { p ->
        val kept = lines(p[SEEN_UPLOADS]).filterNot { it.substringBefore('\t') == channelId }
        p[SEEN_UPLOADS] = (kept + "$channelId\t$atSeconds").takeLast(SeenUploads.MAX).joinToString("\n")
    }

    /** Settings, Content: every channel is on Home again. */
    suspend fun resetHiddenChannels() = store.edit { p -> p.remove(HIDDEN_CHANNELS) }

    private fun lines(raw: String?): List<String> = raw?.split('\n')?.filter { it.isNotBlank() }.orEmpty()

    private suspend fun edit(change: (List<String>) -> List<String>) {
        store.edit { p ->
            val next = change(p[SEARCHES]?.split('\n')?.filter { it.isNotBlank() }.orEmpty())
            if (next.isEmpty()) p.remove(SEARCHES) else p[SEARCHES] = next.joinToString("\n")
        }
    }

    suspend fun write(v: LocalValues) {
        store.edit { p ->
            v.themeMode?.let { p[THEME] = it.name } ?: p.remove(THEME)
            p[DYNAMIC] = v.dynamicColor
            p[START_TAB] = v.startTab.name
            p[BACKGROUND] = v.backgroundPlay
            p[PIP] = v.pictureInPicture
            p[CAPTION_SIZE] = v.captionSize.name
        }
    }

    companion object {
        private val THEME = stringPreferencesKey("themeMode")
        private val DYNAMIC = booleanPreferencesKey("dynamicColor")
        private val START_TAB = stringPreferencesKey("startTab")
        private val BACKGROUND = booleanPreferencesKey("backgroundPlay")
        private val PIP = booleanPreferencesKey("pictureInPicture")
        private val CAPTION_SIZE = stringPreferencesKey("captionSize")
        private val SEARCHES = stringPreferencesKey("searchHistory")
        private val HIDDEN_VIDEOS = stringPreferencesKey("homeHiddenVideos")
        private val HIDDEN_CHANNELS = stringPreferencesKey("homeHiddenChannels")
        private val FEED_PROFILE = stringPreferencesKey("feedProfile")
        private val UNSENT_SETTINGS = stringPreferencesKey("unsentSettings")
        private val FEED_SEEN = stringPreferencesKey("feedSeen")
        private val USER_QUEUE = stringPreferencesKey("userQueue")
        private val FEED_DEVICE = stringPreferencesKey("feedDevice")
        private val SEEN_BASELINE = androidx.datastore.preferences.core.longPreferencesKey("seenUploadsBaseline")
        private val SEEN_UPLOADS = stringPreferencesKey("seenUploads")

        fun of(file: File, scope: CoroutineScope) = LocalPrefs(PreferenceDataStoreFactory.create(scope = scope) { file })

        /** For tests and previews: a store in a throwaway directory. */
        fun temporary(scope: CoroutineScope): LocalPrefs =
            of(File(java.nio.file.Files.createTempDirectory("local-prefs").toFile(), "prefs.preferences_pb"), scope)
    }
}

/**
 * The DataStores in use, one file per profile under [dir]. A DataStore may exist only once per file in a process,
 * so each is kept here for the process' life; removing a profile closes and deletes its file.
 */
class LocalPrefsRegistry(private val dir: File, private val scope: CoroutineScope) {
    private val open = HashMap<String, Pair<LocalPrefs, kotlinx.coroutines.Job>>()

    @Synchronized
    fun get(profileId: String): LocalPrefs = open.getOrPut(profileId) {
        val job = kotlinx.coroutines.SupervisorJob(scope.coroutineContext[kotlinx.coroutines.Job])
        dir.mkdirs()
        LocalPrefs.of(File(dir, "$profileId.preferences_pb"), CoroutineScope(scope.coroutineContext + job)) to job
    }.first

    @Synchronized
    fun delete(profileId: String) {
        open.remove(profileId)?.second?.cancel()
        File(dir, "$profileId.preferences_pb").delete()
    }
}
