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
import kotlinx.coroutines.flow.map
import java.io.File

/** What one profile keeps on this device only: nothing here is synced to the account. */
data class LocalValues(
    /** Null until the viewer picks one; the account's `darkMode` stands in meanwhile. */
    val themeMode: ThemeMode? = null,
    val dynamicColor: Boolean = true,
    val startTab: StartTab = StartTab.Subscriptions,
    val backgroundPlay: Boolean = true,
    val pictureInPicture: Boolean = true,
)

/** A profile's device-only settings in a Preferences DataStore of its own, so a switch never mixes them. */
class LocalPrefs(private val store: DataStore<Preferences>) {
    val values: Flow<LocalValues> = store.data.map { p ->
        LocalValues(
            themeMode = p[THEME]?.let { name -> ThemeMode.entries.firstOrNull { it.name == name } },
            dynamicColor = p[DYNAMIC] ?: true,
            startTab = p[START_TAB]?.let { name -> StartTab.entries.firstOrNull { it.name == name } } ?: StartTab.Subscriptions,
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
