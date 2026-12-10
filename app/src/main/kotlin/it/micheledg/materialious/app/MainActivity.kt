package it.micheledg.materialious.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalContext
import it.micheledg.materialious.BuildConfig

class MainActivity : ComponentActivity() {
    private val model: MainViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (BuildConfig.DEBUG && savedInstanceState == null) applyDebugExtras()
        setContent {
            val context = LocalContext.current
            val dark = isSystemInDarkTheme()
            MaterialTheme(
                colorScheme = if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context),
                // MotionScheme.expressive() is internal in the Material 3 1.4.0 the BOM resolves; it
                // returns with 1.5 (needs compileSdk 37 and AGP 9.1), as in SingleMall.
            ) {
                val state by model.state.collectAsState()
                MainScreen(state, model)
            }
        }
    }

    /**
     * Debug builds only: `adb shell am start -e backend_url … -e session_token …` starts with a session
     * (the 1 GiB sign-in is measured on its own), `-e video_id …` loads a video at once.
     */
    private fun applyDebugExtras() {
        val url = intent.getStringExtra("backend_url")
        val token = intent.getStringExtra("session_token")
        if (url != null && token != null) model.adoptToken(url, token)
        else {
            url?.let(model::setBackendUrl)
            intent.getStringExtra("username")?.let(model::setUsername)
        }
        intent.getStringExtra("video_id")?.let {
            model.setVideoId(it)
            if (token != null) model.play()
        }
    }
}
