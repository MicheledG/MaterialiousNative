package it.micheledg.materialious.ui

import androidx.compose.runtime.staticCompositionLocalOf

/** Whether the app's own theme is dark, set by the theme; null outside it. */
val LocalDarkTheme = staticCompositionLocalOf<Boolean?> { null }
