package it.micheledg.materialious.ui

import androidx.compose.runtime.staticCompositionLocalOf

/** Whether the app's own theme is dark, set by the theme; null outside it. */
val LocalDarkTheme = staticCompositionLocalOf<Boolean?> { null }

/** True inside what another screen lies over (a PIN prompt, Add profile): composed, but not drawn. */
val LocalCovered = androidx.compose.runtime.compositionLocalOf { false }
