package it.micheledg.materialious.app.data

import it.micheledg.materialious.app.profiles.Credentials
import it.micheledg.materialious.data.AvatarLearningApi
import it.micheledg.materialious.data.ChannelAvatars
import it.micheledg.materialious.data.InnertubeLists
import it.micheledg.materialious.network.ProxyFetcher
import it.micheledg.materialious.data.OriginalTitlesApi
import it.micheledg.materialious.data.DataChanges
import it.micheledg.materialious.data.DataServices
import it.micheledg.materialious.data.DeArrowClient
import it.micheledg.materialious.data.DataSettings
import it.micheledg.materialious.data.HttpAccountApi
import it.micheledg.materialious.data.HttpInvidiousApi
import it.micheledg.materialious.data.InvidiousAuth
import it.micheledg.materialious.data.InvidiousConfig
import it.micheledg.materialious.data.MasterKeyCipher
import it.micheledg.materialious.data.YoutubeShortsApi
import it.micheledg.materialious.app.profiles.Profile
import it.micheledg.materialious.network.AccountClient
import it.micheledg.materialious.network.BackendClient
import it.micheledg.materialious.network.BackendException
import it.micheledg.materialious.network.EncryptedValue
import it.micheledg.materialious.network.FeedVideo
import it.micheledg.materialious.network.InvidiousClient
import it.micheledg.materialious.network.RemoteClient
import it.micheledg.materialious.network.SodiumBase64
import it.micheledg.materialious.network.SyncedSettings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.job
import kotlinx.coroutines.joinAll
import it.micheledg.materialious.settings.SettingsState
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient

/**
 * Everything that belongs to the profile in use: its HTTP clients (the bearer is its own), its
 * database, its settings and its feed. A switch closes one scope and opens another in the same
 * process; nothing in here is shared between profiles.
 */
class ProfileScope(
    val profile: Profile,
    val credentials: Credentials,
    val db: ProfileDatabase,
    http: OkHttpClient,
    private val clock: () -> Long = System::currentTimeMillis,
    /** Builds the Invidious client for the current settings; replaced in tests. */
    private val invidious: (SyncedSettings) -> FeedSource = { s -> invidiousFor(profile, credentials, http, s) },
    val account: AccountClient = AccountClient(profile.serverUrl, credentials.token, http),
    val backend: BackendClient = BackendClient(profile.serverUrl, credentials.token, http),
    /** The profile's device-only settings; a throwaway store when the caller (a test) gives none. */
    localPrefs: LocalPrefs? = null,
    /** The last Home of this profile on disk; null keeps none. */
    val homeCache: HomeCache? = null,
    /** The channels opened last on disk; null keeps none. */
    val channelSnapshots: it.micheledg.materialious.data.ChannelSnapshotStore? = null,
    /** Where the channel pictures come across are kept; null keeps them in memory only. */
    avatarsFile: java.io.File? = null,
    /** Where the feed of an account without an Invidious link is kept; null keeps it in memory only. */
    accountFeedFile: java.io.File? = null,
) {
    val coroutines = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    /** For the writes to the account that must finish although the profile closes (where a video was left); never cancelled. */
    val writes = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    val localPrefs: LocalPrefs = localPrefs ?: LocalPrefs.temporary(coroutines)
    private val masterKey: ByteArray = SodiumBase64.decode(credentials.masterKey)
    private val httpClient = http
    /** The channel pictures this profile has come across. */
    val channelAvatars = ChannelAvatars(avatarsFile, CoroutineScope(coroutines.coroutineContext + Dispatchers.IO), clock)

    /** What this account's Home feed has learned on this device, kept in step with its other devices. */
    val userQueue: UserQueue by lazy { UserQueue(coroutines, this.localPrefs) }
    private val feedEngineLazy = lazy { FeedEngine(coroutines, this.localPrefs, FeedProfileSync(AccountKeyValueRows(account), masterKey)) }
    val feedEngine: FeedEngine by feedEngineLazy

    /** The phone as a remote for the TVs of this account. */
    val remote: RemoteController by lazy { RemoteController(RemoteClient(backend), coroutines, android.os.Build.MODEL) }

    /**
     * What the browsing screens (search, channel, playlists, history, watch details) read and write for this
     * profile, built from its synced settings; the same instance and Invidious link as the feed.
     */
    fun dataServices(s: SyncedSettings): DataServices {
        // The same services while what they are built from is the same: the playlist screens share one repository
        // (and its change signal) instead of each holding the copy from the moment it opened.
        val key = listOf(s.feedInstance, s.invidiousLink, s.region, s.hideShorts, s.watchHistoryEnabled)
        synchronized(servicesLock) {
            if (servicesKey == key) servicesCache?.let { return it }
            return buildServices(s).also { servicesKey = key; servicesCache = it }
        }
    }

    private val servicesLock = Any()
    private var servicesKey: List<Any?>? = null
    private var servicesCache: DataServices? = null
    private val dataChanges = DataChanges()

    private fun buildServices(s: SyncedSettings): DataServices {
        val instance = s.feedInstance ?: profile.serverUrl
        val link = s.invidiousLink
        val http = HttpInvidiousApi(
            InvidiousConfig(
                instance = instance,
                backendOrigin = profile.serverUrl,
                sessionToken = credentials.token,
                link = link?.let { InvidiousAuth(it.token, it.instance) },
                region = s.region,
                language = java.util.Locale.getDefault().language.takeIf { it.isNotBlank() },
            ),
            httpClient,
        )
        val named = OriginalTitlesApi(AvatarLearningApi(http, channelAvatars), coroutines, ask = backend::originalTitles)
        // Outside the titles: YouTube's own lists carry the original ones already.
        val invidious = YoutubeShortsApi(named) { id, sort, token -> youtube.channelShorts(id, sort, token) }
        val account = HttpAccountApi(profile.serverUrl, credentials.token, MasterKeyCipher(masterKey), httpClient)
        return DataServices(invidious, account, DataSettings(invidiousLinked = link != null, hideShorts = s.hideShorts, watchHistoryEnabled = s.watchHistoryEnabled), instance, localPrefs.searchHistory, channelSnapshots, youtubeRelated = { id -> withContext(Dispatchers.IO) { youtube.related(id) } }, changes = dataChanges)
    }

    /** DeArrow for the lists and the watch page, null when the profile has it off. It asks DeArrow directly, never with the session. */
    fun deArrow(s: SyncedSettings): DeArrowClient? =
        if (!s.deArrowEnabled) null else DeArrowClient(plainHttp, s.deArrowInstance, s.deArrowThumbnailInstance, thumbnails = !s.deArrowTitlesOnly)

    private val plainHttp by lazy { OkHttpClient() }

    val settings: Flow<SyncedSettings> = db.settings().all().map { rows ->
        SyncedSettings.fromRaw(rows.associate { it.key to it.value })
    }

    /** Synced and device-only settings together, as the settings screens show them. */
    val settingsState: Flow<SettingsState> = combine(settings, this.localPrefs.values, SettingsMapping::state)

    /**
     * Applies a change made on the settings screens: synced keys go to the cache at once and to the account in the
     * background (one that fails keeps the local value and is sent again later), device-only values to this profile's DataStore.
     */
    suspend fun saveSettings(old: SettingsState, new: SettingsState) {
        val current = settings.first()
        writeSynced(SettingsMapping.synced(old, new, current))
        val local = this.localPrefs.values.first()
        val updated = SettingsMapping.local(old, new, local)
        if (updated != local) this.localPrefs.write(updated)
    }

    /** How the followed channels are listed, changed from the channels list: the same path as any synced setting. */
    suspend fun setSubscriptionsOrder(order: String) {
        SyncedSettings.orderOf(order)?.let { writeSynced(mapOf("subscriptionsOrder" to it)) }
    }

    private suspend fun writeSynced(synced: Map<String, String>) {
        if (synced.isEmpty()) return
        val now = clock()
        settingRows.withLock {
            localPrefs.addUnsentSettings(synced.keys)
            db.settings().upsert(synced.map { (k, v) -> SettingEntity(k, v, now) })
        }
        coroutines.launch(Dispatchers.IO) { settingsExchange.withLock { sendUnsentSettings() } }
    }

    /** Held while the account's settings are read or written: a write never lands between a read and what is stored of it. */
    private val settingsExchange = Mutex()
    /** Held while a stored setting and its place among the unsent ones change together. */
    private val settingRows = Mutex()

    /** Sends the settings the account has not taken yet; one that fails waits for the next change or refresh. */
    private suspend fun sendUnsentSettings() {
        for (key in localPrefs.unsentSettings.first()) {
            val text = storedSetting(key)
            val sent = runCatching { if (text != null) account.setKeyValue(key, SyncedSettings.encrypt(text, masterKey)) }
            // Closed during the request, the database with it: the key stays for the next opening.
            currentCoroutineContext().ensureActive()
            // Changed again meanwhile: the newer value still has to go.
            if (sent.isSuccess) settingRows.withLock { if (storedSetting(key) == text) localPrefs.removeUnsentSetting(key) }
            // No connection: the others would only wait for the same.
            else if (sent.exceptionOrNull() !is BackendException) return
        }
    }

    private suspend fun storedSetting(key: String): String? = db.settings().all().first().firstOrNull { it.key == key }?.value

    private val _refreshing = MutableStateFlow(false)
    val settingsRefreshing: StateFlow<Boolean> = _refreshing.asStateFlow()

    /** What YouTube itself answers for the lists, through the backend's proxy. */
    val youtube: InnertubeLists by lazy { InnertubeLists(ProxyFetcher(backend), seen = channelAvatars::learnVideos) }

    /** The feed of the account's own subscriptions, for when no Invidious account holds them. */
    private val accountFeed by lazy {
        AccountFeed(
            subscriptions = { dataServices(settings.first()).subscriptions.list() },
            videos = { youtube.channelVideos(it) },
            rss = { id ->
                ProxyFetcher(backend).open(ChannelRss.url(id)).use { r ->
                    if (!r.isSuccessful) throw BackendException("The channel's RSS answered ${r.code}", r.code)
                    r.body.string()
                }
            },
            file = accountFeedFile, now = clock,
        )
    }

    val feed = FeedController(coroutines, ::currentSettings, { s -> if (s.invidiousLink == null) accountFeed else invidious(s) }, pagesAhead = FEED_PAGES_AHEAD)

    private suspend fun currentSettings(): SyncedSettings {
        // The first launch has no rows yet: read the account before the first feed request.
        if (db.settings().oldestFetch() == null) refreshSettings()
        return settings.first()
    }

    /** The app is back after time away: what other devices may have changed meanwhile is read again. */
    fun backFromAway() = coroutines.launch {
        val playlists = dataServices(settings.first()).playlists
        // Without an answer the lists on screen stay as they are.
        launch { runCatching { playlists.refresh() } }
        refreshSettings()
    }

    /**
     * Reads every setting the app uses from the account; a key absent from the answer was never set
     * (a 404 on the per-key route). A key that fails keeps its cached value,
     * and so does one changed here that the account has not taken yet.
     */
    suspend fun refreshSettings() = withContext(Dispatchers.IO) {
        _refreshing.value = true
        try {
            settingsExchange.withLock { readSettings() }
        } finally {
            _refreshing.value = false
        }
    }

    private suspend fun readSettings() {
        sendUnsentSettings()
        val now = clock()
        // One request for every key; an older server without the route is asked key by key.
        val all = runCatching { account.allKeyValues() }.getOrNull()
        val rows = SyncedSettings.KEYS.mapNotNull { key ->
            runCatching {
                val enc: EncryptedValue? = if (all != null) all[key] else account.keyValue(key)
                val text = enc?.let { SyncedSettings.decrypt(it, masterKey) }
                // The account holding nothing (or nothing readable) for a kept-local key is no reason to drop the local choice.
                if (key in SyncedSettings.KEEP_LOCAL && SyncedSettings.orderOf(text) == null) null else SettingEntity(key, text, now)
            }.getOrNull()
        }
        settingRows.withLock {
            val unsent = localPrefs.unsentSettings.first()
            db.settings().upsert(rows.filter { it.key !in unsent })
        }
    }

    private val _takeout = MutableStateFlow(TakeoutState())
    /** The Takeout import of this profile, kept here so that leaving the settings does not end it. */
    val takeout: StateFlow<TakeoutState> = _takeout.asStateFlow()

    /** Reads the picked [files] into the Home feed. */
    fun importTakeout(files: () -> List<PickedFile>) {
        _takeout.value = TakeoutState(importing = true)
        coroutines.launch(Dispatchers.IO) {
            val seed = runCatching { TakeoutImport.read(files(), clock()) }.getOrNull()
            _takeout.value = if (seed == null) TakeoutState(failed = true) else TakeoutState(imported = feedEngine.importTakeout(seed))
        }
    }

    /** Lets go of what the last import said; one still running goes on. */
    fun forgetTakeout() = _takeout.update { TakeoutState(importing = it.importing) }

    /** Ends this device's session on the server, once the last writes, which need it, are done. For a scope already closed. */
    fun endSession(): Job {
        val last = writes.coroutineContext.job.children.toList()
        return writes.launch { last.joinAll(); account.logout() }
    }

    private val closing = mutableListOf<() -> Unit>()

    /** Runs [end] when the scope closes, while it still works; returns what takes it back. */
    fun onClosing(end: () -> Unit): () -> Unit {
        closing += end
        return { closing -= end }
    }

    fun close() {
        closing.toList().forEach { it() }
        // What was just learned would wait for a save that the cancel below never lets run.
        if (feedEngineLazy.isInitialized()) runBlocking { runCatching { feedEngine.flushPending() } }
        coroutines.cancel()
        channelAvatars.flush()
        db.close()
    }

    companion object {
        fun invidiousFor(profile: Profile, credentials: Credentials, http: OkHttpClient, s: SyncedSettings): FeedSource {
            val instance = s.feedInstance ?: profile.serverUrl
            val client = InvidiousClient(instance, profile.serverUrl, credentials.token, s.invidiousLink, http)
            return FeedSource { page -> client.feed(page, FEED_PAGE_SIZE) }
        }
    }
}

/** What the Takeout import of a profile is doing, or found. */
data class TakeoutState(val importing: Boolean = false, val imported: TakeoutSummary? = null, val failed: Boolean = false)

/** One page of the subscriptions feed; throws on a failure. */
fun interface FeedSource {
    fun page(number: Int): List<FeedVideo>
}

