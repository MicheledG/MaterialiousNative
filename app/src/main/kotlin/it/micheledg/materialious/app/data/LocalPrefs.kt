package it.micheledg.materialious.app.data

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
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

    /** This install's id in the feed profile, made once: a device writes only its own counters. */
    suspend fun feedDeviceId(): String {
        store.data.first()[FEED_DEVICE]?.let { return it }
        val fresh = java.util.UUID.randomUUID().toString().replace("-", "").take(8)
        var chosen = fresh
        store.edit { p -> chosen = p[FEED_DEVICE] ?: fresh.also { p[FEED_DEVICE] = it } }
        return chosen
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
        }
    }

    companion object {
        private val THEME = stringPreferencesKey("themeMode")
        private val DYNAMIC = booleanPreferencesKey("dynamicColor")
        private val START_TAB = stringPreferencesKey("startTab")
        private val BACKGROUND = booleanPreferencesKey("backgroundPlay")
        private val PIP = booleanPreferencesKey("pictureInPicture")
        private val SEARCHES = stringPreferencesKey("searchHistory")
        private val HIDDEN_VIDEOS = stringPreferencesKey("homeHiddenVideos")
        private val HIDDEN_CHANNELS = stringPreferencesKey("homeHiddenChannels")
        private val FEED_PROFILE = stringPreferencesKey("feedProfile")
        private val USER_QUEUE = stringPreferencesKey("userQueue")
        private val FEED_DEVICE = stringPreferencesKey("feedDevice")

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
