package it.micheledg.materialious.app

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.activity.ComponentActivity
import androidx.activity.addCallback
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import it.micheledg.materialious.BuildConfig
import it.micheledg.materialious.app.link.YouTubeLink
import androidx.lifecycle.lifecycleScope
import it.micheledg.materialious.app.ui.AppRoot
import it.micheledg.materialious.player.Phase
import it.micheledg.materialious.player.PlaybackController
import it.micheledg.materialious.player.ui.TopResumedNotifier
import it.micheledg.materialious.app.ui.UpdatePrompt
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity(), TopResumedNotifier {
    private val topResumedLost = java.util.concurrent.CopyOnWriteArrayList<Runnable>()

    override fun addOnTopResumedLostListener(listener: Runnable) { topResumedLost.add(listener) }
    override fun removeOnTopResumedLostListener(listener: Runnable) { topResumedLost.remove(listener) }

    override var enterPip: (() -> Boolean)? = null

    @Volatile private var ownLaunch: Long? = null
    override fun lastOwnLaunchUptime(): Long? = ownLaunch
    private fun markOwnLaunch() { ownLaunch = android.os.SystemClock.uptimeMillis() }

    // Anything this app puts on top of itself (share sheet, browser, account chooser, permission prompt) is not the viewer leaving.
    override fun startActivityForResult(intent: Intent, requestCode: Int, options: Bundle?) {
        markOwnLaunch()
        super.startActivityForResult(intent, requestCode, options)
    }

    override fun startIntentSenderForResult(
        intent: android.content.IntentSender, requestCode: Int, fillInIntent: Intent?, flagsMask: Int, flagsValues: Int,
        extraFlags: Int, options: Bundle?,
    ) {
        markOwnLaunch()
        super.startIntentSenderForResult(intent, requestCode, fillInIntent, flagsMask, flagsValues, extraFlags, options)
    }

    override fun onTopResumedActivityChanged(isTopResumedActivity: Boolean) {
        super.onTopResumedActivityChanged(isTopResumedActivity)
        if (!isTopResumedActivity && !insidePause()) topResumedLost.forEach(Runnable::run)
    }

    /**
     * A link or a notification tapped while this activity is in front reaches it between a pause and a resume of its own, and
     * the pause reports the top as lost although nobody leaves. A viewer who leaves loses the top first, in a call of its own,
     * and is paused after. Only the caller tells the two apart; under an unknown one the video keeps its window.
     */
    private fun insidePause(): Boolean =
        Thread.currentThread().stackTrace.any { it.className == "android.app.ActivityThread" && it.methodName == "performPauseActivity" }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        leaveOnBack()
        enableEdgeToEdge()
        if (BuildConfig.PROBES && intent.getBooleanExtra("argon_probe", false)) ArgonProbe.start()
        val app = application as MaterialiousApplication
        if (BuildConfig.DEBUG) debugProfile(app, intent)
        // Reopened from the recent apps, the task still carries the link it was first opened with.
        val reopened = intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0
        if (savedInstanceState == null && !reopened) openLinks(app, intent)
        // The notification permission is asked when the first video starts playing, not at launch.
        lifecycleScope.launch {
            PlaybackController.get(this@MainActivity).state.first { it.phase == Phase.READY }
            askForNotifications()
        }
        // Debug and probe builds carry a placeholder version, so they would always see an update.
        if (!BuildConfig.PROBES) lifecycleScope.launch { app.updates.checkIfDue() }
        setContent {
            AppRoot(app.container, app.controller, overlay = { UpdatePrompt(app.updates) })
        }
    }

    /**
     * Back with nothing left to go back to leaves the app as Home does: a playing video goes to its window, any other stays
     * in the bar. By default a task opened by a link would be finished, and the video with it. The window is asked for
     * first, as a task already on its way to the back is refused it. Registered first, it comes after every other handler.
     */
    private fun leaveOnBack() {
        onBackPressedDispatcher.addCallback(this) { if (enterPip?.invoke() != true) moveTaskToBack(true) }
    }

    /**
     * Debug builds only: a device test signs in without typing a password (the login derives its key with
     * a 1 GiB Argon2id), by handing over a session the test already holds.
     */
    private fun debugProfile(app: MaterialiousApplication, intent: Intent) {
        val url = intent.getStringExtra("debug_profile_url") ?: return
        val token = intent.getStringExtra("debug_profile_token") ?: return
        val key = intent.getStringExtra("debug_profile_key") ?: return
        val registry = app.container.registry
        // The test's own profile is made again each time: its session belongs to the server of this run.
        registry.profiles.filter { it.label == "device-test" }.forEach { registry.remove(it.id) }
        val profile = registry.add(url, "device-test", it.micheledg.materialious.app.profiles.Credentials(token, key), label = "device-test")
        registry.setActive(profile.id)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        openLinks(application as MaterialiousApplication, intent)
    }

    private fun openLinks(app: MaterialiousApplication, intent: Intent) {
        app.controller.openLink(linkOf(intent))
        if (intent.action == Intent.ACTION_VIEW) app.controller.openQrLink(intent.dataString)
    }

    /** A YouTube address from a link tap or from another app's share sheet. */
    private fun linkOf(intent: Intent): YouTubeLink? = when (intent.action) {
        Intent.ACTION_VIEW -> intent.dataString?.let(YouTubeLink::parse)
        Intent.ACTION_SEND -> YouTubeLink.fromText(intent.getStringExtra(Intent.EXTRA_TEXT))
        else -> null
    }

    private val notificationPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) {}

    /** Android 13 and later: once, for the playback notification. Playback works without it. */
    private fun askForNotifications() {
        if (Build.VERSION.SDK_INT < 33) return
        val prefs = getSharedPreferences("shell", MODE_PRIVATE)
        if (prefs.getBoolean("notificationsAsked", false)) return
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) return
        prefs.edit().putBoolean("notificationsAsked", true).apply()
        markOwnLaunch()
        notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
    }
}
