package it.micheledg.materialious.app

import it.micheledg.materialious.app.data.AppContainer
import it.micheledg.materialious.app.profiles.PinResult
import it.micheledg.materialious.network.QrLink
import it.micheledg.materialious.network.ReceivedLink

/**
 * The server the app's manifest claims `/link` addresses of (`yt.miro.micheledg.it`). A device with no account yet takes a
 * code of this server; the manifest, not this constant, is what makes the system open the app for it.
 */
const val DEFAULT_SERVER = "https://yt.miro.micheledg.it"

/** Which full-screen step the app is on. */
sealed interface Screen {
    data object Picker : Screen
    data class Pin(val profileId: String) : Screen
    data class Add(val first: Boolean) : Screen
    data object Main : Screen
}

/**
 * The launch rules and the switching rules, free of any UI: no profile asks for one, one opens
 * (behind its PIN when it has one), several ask which; a switch never asks for credentials.
 */
class AppController(private val container: AppContainer, private val onRemoved: (String) -> Unit = {}) {
    private val registry = container.registry
    private val _screen = kotlinx.coroutines.flow.MutableStateFlow(initial())
    val screen: kotlinx.coroutines.flow.StateFlow<Screen> = _screen

    /** True while the PIN or Add screen was opened from a running session: it lies over it, and cancelling returns to it. */
    var covering = false
        private set

    /** An address opened from outside the app; it waits here until a profile is open to show it. */
    private val _link = kotlinx.coroutines.flow.MutableStateFlow<it.micheledg.materialious.app.link.YouTubeLink?>(null)
    val link: kotlinx.coroutines.flow.StateFlow<it.micheledg.materialious.app.link.YouTubeLink?> = _link

    /**
     * A `/link` address a camera or a browser handed to the app (a QR code of a Quick Connect or phone-link code). It waits here
     * until the screen that can act on it is up: the signed-in app asks to confirm, the sign-in screen joins a signed-in
     * device's code. Only a link of a server this device has an account on, or the default one, gets this far.
     */
    private val _qrLink = kotlinx.coroutines.flow.MutableStateFlow<ReceivedLink?>(null)
    val qrLink: kotlinx.coroutines.flow.StateFlow<ReceivedLink?> = _qrLink

    fun openQrLink(address: String?) {
        val link = address?.let { QrLink.receive(it, acceptedOrigins()) } ?: return
        _qrLink.value = link
    }

    fun qrLinkHandled() { _qrLink.value = null }

    /** The servers a scanned address may name: the accounts on this device, and the owner's own server. */
    fun acceptedOrigins(): List<String> = registry.profiles.map { it.serverUrl } + DEFAULT_SERVER

    fun openLink(link: it.micheledg.materialious.app.link.YouTubeLink?) { _link.value = link }
    /** [shown] is let go of; a link that came meanwhile stays. */
    fun linkShown(shown: it.micheledg.materialious.app.link.YouTubeLink) { _link.compareAndSet(shown, null) }

    private fun initial(): Screen {
        val profiles = registry.profiles
        return when {
            profiles.isEmpty() -> Screen.Add(first = true)
            profiles.size == 1 -> open(profiles.single().id)
            else -> Screen.Picker
        }
    }

    private fun open(id: String): Screen {
        val profile = registry.profile(id) ?: return Screen.Picker
        if (profile.hasPin) return Screen.Pin(id)
        return if (container.activate(id) != null) Screen.Main else Screen.Picker
    }

    /** A profile chosen from the picker or the avatar menu. */
    fun choose(id: String) {
        if (container.scope.value?.profile?.id == id && _screen.value == Screen.Main) return
        covering = _screen.value == Screen.Main
        _screen.value = open(id)
    }

    /** Back or Cancel on the PIN prompt: to the session it covers, else to the profile picker. */
    fun cancelPin() {
        if (covering) cancel() else picker()
    }

    fun submitPin(id: String, pin: String): PinResult {
        val result = registry.checkPin(id, pin)
        if (result == PinResult.Ok) _screen.value = if (container.activate(id) != null) Screen.Main else Screen.Picker
        return result
    }

    fun startAdd() {
        covering = _screen.value == Screen.Main || (covering && _screen.value !is Screen.Picker)
        _screen.value = Screen.Add(first = registry.profiles.isEmpty())
    }

    /** Leaves a step without choosing: back to the profile in use, else to the picker. */
    fun cancel() {
        _screen.value = when {
            container.scope.value != null -> Screen.Main
            registry.profiles.isEmpty() -> Screen.Add(first = true)
            else -> Screen.Picker
        }
    }

    fun added(id: String) {
        _screen.value = if (container.activate(id) != null) Screen.Main else Screen.Picker
    }

    fun picker() {
        covering = false
        _screen.value = if (registry.profiles.isEmpty()) Screen.Add(first = true) else Screen.Picker
    }

    /** Signs the profile out of this device: the server session, then everything stored for it. */
    fun remove(id: String) {
        val scope = container.scope.value?.takeIf { it.profile.id == id }
        if (scope != null) {
            // Closing saves where the video was left, which needs the session: it ends after that.
            container.deactivate()
            scope.endSession()
        }
        registry.remove(id)
        onRemoved(id)
        covering = false
        _screen.value = if (registry.profiles.isEmpty()) Screen.Add(first = true) else Screen.Picker
    }
}
