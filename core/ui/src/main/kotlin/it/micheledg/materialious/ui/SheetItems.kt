package it.micheledg.materialious.ui

import androidx.compose.material3.ListItemColors
import androidx.compose.material3.ListItemDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

/**
 * The colors of a row inside a sheet or a dialog: the container's own tone shows through, where the stock row would
 * paint the page's surface and leave the sheet in two tones.
 */
@Composable
fun sheetItemColors(): ListItemColors = ListItemDefaults.colors(containerColor = Color.Transparent)
