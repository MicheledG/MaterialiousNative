package it.micheledg.materialious.app.data

import it.micheledg.materialious.app.profiles.Credentials
import it.micheledg.materialious.data.DataServices
import it.micheledg.materialious.data.DataSettings
import it.micheledg.materialious.data.HttpAccountApi
import it.micheledg.materialious.data.HttpInvidiousApi
import it.micheledg.materialious.data.InvidiousAuth
import it.micheledg.materialious.data.InvidiousConfig
import it.micheledg.materialious.data.MasterKeyCipher
import it.micheledg.materialious.app.profiles.Profile
import it.micheledg.materialious.network.AccountClient
import it.micheledg.materialious.network.BackendClient
import it.micheledg.materialious.network.EncryptedValue
import it.micheledg.materialious.network.FeedVideo
import it.micheledg.materialious.network.InvidiousClient
import it.micheledg.materialious.network.SodiumBase64
import it.micheledg.materialious.network.SyncedSettings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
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
    private val invidious: (SyncedSettings) -> FeedSource? = { s -> invidiousFor(profile, credentials, http, s) },
    val account: AccountClient = AccountClient(profile.serverUrl, credentials.token, http),
    val backend: BackendClient = BackendClient(profile.serverUrl, credentials.token, http),
) {
    val coroutines = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val masterKey: ByteArray = SodiumBase64.decode(credentials.masterKey)
    private val httpClient = http

    /**
     * What the browsing screens (search, channel, playlists, history, watch details) read and write for this
     * profile, built from its synced settings; the same instance and Invidious link as the feed.
     */
    fun dataServices(s: SyncedSettings): DataServices {
        val instance = s.feedInstance ?: profile.serverUrl
        val link = s.invidiousLink
        val invidious = HttpInvidiousApi(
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
        val account = HttpAccountApi(profile.serverUrl, credentials.token, MasterKeyCipher(masterKey), httpClient)
        return DataServices(invidious, account, DataSettings(invidiousLinked = link != null, hideShorts = s.hideShorts, watchHistoryEnabled = s.watchHistoryEnabled), instance)
    }

    val settings: Flow<SyncedSettings> = db.settings().all().map { rows ->
        SyncedSettings.fromRaw(rows.associate { it.key to it.value })
    }

    private val _refreshing = MutableStateFlow(false)
    val settingsRefreshing: StateFlow<Boolean> = _refreshing.asStateFlow()

    val feed = FeedController(coroutines, ::currentSettings, invidious)

    private suspend fun currentSettings(): SyncedSettings {
        // The first launch has no rows yet: read the account before the first feed request.
        if (db.settings().oldestFetch() == null) refreshSettings()
        return settings.first()
    }

    /**
     * Reads every setting the app uses from the account, one key at a time (there is no batched
     * route on the server); a 404 is a key never set. A key that fails keeps its cached value.
     */
    suspend fun refreshSettings() = withContext(Dispatchers.IO) {
        _refreshing.value = true
        try {
            val now = clock()
            val rows = SyncedSettings.KEYS.mapNotNull { key ->
                runCatching {
                    val enc: EncryptedValue? = account.keyValue(key)
                    SettingEntity(key, enc?.let { SyncedSettings.decrypt(it, masterKey) }, now)
                }.getOrNull()
            }
            if (rows.isNotEmpty()) db.settings().upsert(rows)
        } finally {
            _refreshing.value = false
        }
    }

    fun close() {
        coroutines.cancel()
        db.close()
    }

    companion object {
        fun invidiousFor(profile: Profile, credentials: Credentials, http: OkHttpClient, s: SyncedSettings): FeedSource? {
            val instance = s.feedInstance ?: profile.serverUrl
            val client = InvidiousClient(instance, profile.serverUrl, credentials.token, s.invidiousLink, http)
            return if (s.invidiousLink == null) null else FeedSource { page -> client.feed(page) }
        }
    }
}

/** One page of the subscriptions feed; throws on a failure. */
fun interface FeedSource {
    fun page(number: Int): List<FeedVideo>
}

