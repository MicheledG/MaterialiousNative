package it.micheledg.materialious.app

import android.content.SharedPreferences
import it.micheledg.materialious.network.update.UpdateCheck
import it.micheledg.materialious.network.update.UpdateClient
import it.micheledg.materialious.network.update.UpdateFetch
import it.micheledg.materialious.settings.UpdateStatus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withContext

/** What the update check holds for the screens. [download] is the APK address, or the release page. */
data class UpdateState(
    val status: UpdateStatus = UpdateStatus.Idle,
    val download: String = UpdateCheck.RELEASES_PAGE,
    /** A newer version found by the automatic check that the owner has not yet answered. */
    val prompt: Boolean = false,
)

/**
 * The update check: once a day when the app opens and whenever "Check for updates" is tapped. It reads the
 * project's latest GitHub release, anonymously, and offers the APK for the browser to download; nothing is
 * installed by the app and nothing runs in the background.
 */
class UpdateController(
    private val prefs: SharedPreferences,
    private val installed: String,
    private val client: UpdateClient = UpdateClient(),
    private val now: () -> Long = System::currentTimeMillis,
    private val io: kotlinx.coroutines.CoroutineDispatcher = Dispatchers.IO,
) {
    private val _state = MutableStateFlow(UpdateState())
    val state: StateFlow<UpdateState> = _state.asStateFlow()
    private val running = Mutex()

    /** The app opened: look when the last look is a day old. A version already declined is not offered again. */
    suspend fun checkIfDue() {
        val last = if (prefs.contains(LAST_CHECK)) prefs.getLong(LAST_CHECK, 0) else null
        if (UpdateCheck.isDue(now(), last)) run(automatic = true)
    }

    /** "Check for updates": always looks, and shows the answer in About. */
    suspend fun check() = run(automatic = false)

    /** "Later" on the notice: that version is not offered by the automatic check again. */
    fun decline() {
        (_state.value.status as? UpdateStatus.Available)?.let { prefs.edit().putString(DECLINED, it.version).apply() }
        _state.value = _state.value.copy(prompt = false)
    }

    private suspend fun run(automatic: Boolean) {
        if (!running.tryLock()) return
        try {
            if (!automatic) _state.value = _state.value.copy(status = UpdateStatus.Checking, prompt = false)
            val outcome = withContext(io) { client.fetch() }
            if (outcome !is UpdateFetch.Failed) prefs.edit().putLong(LAST_CHECK, now()).apply()
            _state.value = when (outcome) {
                is UpdateFetch.Found -> {
                    val latest = outcome.latest
                    if (UpdateCheck.isNewer(latest.version, installed)) {
                        val declined = prefs.getString(DECLINED, null) == latest.version
                        UpdateState(UpdateStatus.Available(latest.version, latest.notes), latest.downloadUrl, prompt = automatic && !declined)
                    } else UpdateState(UpdateStatus.UpToDate)
                }
                UpdateFetch.None -> UpdateState(UpdateStatus.UpToDate)
                // A failed or rate limited automatic check stays silent; only the button shows the failure.
                UpdateFetch.RateLimited, UpdateFetch.Failed ->
                    if (automatic) _state.value else UpdateState(UpdateStatus.Failed)
            }
        } finally {
            running.unlock()
        }
    }

    private companion object {
        const val LAST_CHECK = "last_check"
        const val DECLINED = "declined_version"
    }
}
