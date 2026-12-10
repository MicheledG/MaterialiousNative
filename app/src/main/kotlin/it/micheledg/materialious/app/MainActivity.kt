package it.micheledg.materialious.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import it.micheledg.materialious.BuildConfig
import it.micheledg.materialious.app.ui.AppRoot

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (BuildConfig.DEBUG && intent.getBooleanExtra("argon_probe", false)) ArgonProbe.start()
        val app = application as MaterialiousApplication
        setContent { AppRoot(app.container, app.controller) }
    }
}
