package it.micheledg.materialious.app

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import it.micheledg.materialious.BuildConfig
import it.micheledg.materialious.app.link.YouTubeLink
import androidx.lifecycle.lifecycleScope
import it.micheledg.materialious.app.ui.AppRoot
import it.micheledg.materialious.app.ui.UpdatePrompt
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (BuildConfig.PROBES && intent.getBooleanExtra("argon_probe", false)) ArgonProbe.start()
        val app = application as MaterialiousApplication
        if (savedInstanceState == null) app.controller.openLink(linkOf(intent))
        askForNotifications()
        // Debug and probe builds carry a placeholder version, so they would always see an update.
        if (!BuildConfig.PROBES) lifecycleScope.launch { app.updates.checkIfDue() }
        setContent {
            AppRoot(app.container, app.controller)
            UpdatePrompt(app.updates)
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        (application as MaterialiousApplication).controller.openLink(linkOf(intent))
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
        notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
    }
}
