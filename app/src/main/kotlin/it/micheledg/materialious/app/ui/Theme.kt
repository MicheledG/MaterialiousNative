package it.micheledg.materialious.app.ui

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext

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
    MaterialTheme(colorScheme = scheme, content = content)
}
