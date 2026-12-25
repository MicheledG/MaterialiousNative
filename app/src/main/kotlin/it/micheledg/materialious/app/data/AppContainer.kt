package it.micheledg.materialious.app.data

import it.micheledg.materialious.app.profiles.ProfileRegistry
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import okhttp3.OkHttpClient

/**
 * What lives as long as the process: the registry and the scope of the profile in use. A switch
 * replaces the scope here, in place, with no restart and no sign-in.
 */
class AppContainer(
    val registry: ProfileRegistry,
    val http: OkHttpClient,
    /** A profile's device-only settings; tests leave it out and get a throwaway store. */
    private val openPrefs: ((profileId: String) -> LocalPrefs)? = null,
    /** Where a profile keeps the last Home; null (tests) keeps none. */
    private val homeCacheFile: ((profileId: String) -> java.io.File)? = null,
    /** Where a profile keeps the channels it opened last; null (tests) keeps none. */
    private val channelSnapshotFile: ((profileId: String) -> java.io.File)? = null,
    /** Where a profile keeps the channel pictures; null (tests) keeps none. */
    private val channelAvatarsFile: ((profileId: String) -> java.io.File)? = null,
    private val accountFeedFile: ((profileId: String) -> java.io.File)? = null,
    private val openDatabase: (profileId: String) -> ProfileDatabase,
) {
    /** Its limits are per process, whoever is using it. */
    val avatarFill = it.micheledg.materialious.data.ChannelAvatarFill()

    private val _scope = MutableStateFlow<ProfileScope?>(null)
    val scope: StateFlow<ProfileScope?> = _scope.asStateFlow()

    /** Makes [id] the profile in use; null when it has no credentials. */
    fun activate(id: String): ProfileScope? {
        val profile = registry.profile(id) ?: return null
        val credentials = registry.credentials(id) ?: return null
        _scope.value?.takeIf { it.profile.id == id }?.let { return it }
        _scope.value?.close()
        val scope = ProfileScope(profile, credentials, openDatabase(id), http, localPrefs = openPrefs?.invoke(id), homeCache = homeCacheFile?.invoke(id)?.let(::HomeCache), channelSnapshots = channelSnapshotFile?.invoke(id)?.let { f -> it.micheledg.materialious.data.FileChannelSnapshots(f) }, avatarsFile = channelAvatarsFile?.invoke(id), accountFeedFile = accountFeedFile?.invoke(id))
        _scope.value = scope
        registry.setActive(id)
        return scope
    }

    fun deactivate() {
        _scope.value?.close()
        _scope.value = null
    }
}
