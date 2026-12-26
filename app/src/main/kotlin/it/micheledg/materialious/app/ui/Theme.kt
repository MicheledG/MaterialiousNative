package it.micheledg.materialious.app.ui

import android.app.UiModeManager
import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import it.micheledg.materialious.settings.ThemeMode
import it.micheledg.materialious.ui.LocalDarkTheme
import kotlinx.coroutines.delay

/**
 * Stock Material 3 with dynamic colour. [dark] null follows the system; the synced `darkMode`
 * setting passes a value. Material 3 Expressive's motion scheme is internal in the Material 3 the
 * BOM resolves (1.4.0), so the stock theme is used until the 1.5 line is adopted.
 */
@Composable
fun MaterialiousTheme(dark: Boolean? = null, dynamic: Boolean = true, content: @Composable () -> Unit) {
    val isDark = dark ?: isSystemInDarkTheme()
    val scheme = if (dynamic && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        val context = LocalContext.current
        if (isDark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
    } else if (isDark) darkColorScheme() else lightColorScheme()
    SystemBarIcons(isDark)
    CompositionLocalProvider(LocalDarkTheme provides isDark) { MaterialTheme(colorScheme = scheme, content = content) }
}

/** The clock and the system's icons follow the app's theme, which can differ from the phone's. */
@Composable
private fun SystemBarIcons(dark: Boolean) {
    val view = LocalView.current
    val window = androidx.activity.compose.LocalActivity.current?.window ?: return
    // The activity goes back to the phone's theme at every configuration change: asked again after each.
    DisposableEffect(window, view, dark, androidx.compose.ui.platform.LocalConfiguration.current) {
        WindowCompat.getInsetsController(window, view).apply { isAppearanceLightStatusBars = !dark; isAppearanceLightNavigationBars = !dark }
        onDispose {}
    }
}

/**
 * The system draws the starting window before the app runs, in the phone's theme unless it was told the app's own. It
 * remembers the answer, so it is told only once the stored choice has been read, not the default shown until then.
 */
@Composable
fun StartingWindowTheme(mode: ThemeMode) {
    val context = LocalContext.current
    LaunchedEffect(mode) {
        delay(1_000)
        context.getSystemService(UiModeManager::class.java)?.setApplicationNightMode(
            when (mode) { ThemeMode.System -> UiModeManager.MODE_NIGHT_AUTO; ThemeMode.Light -> UiModeManager.MODE_NIGHT_NO; ThemeMode.Dark -> UiModeManager.MODE_NIGHT_YES },
        )
    }
}
