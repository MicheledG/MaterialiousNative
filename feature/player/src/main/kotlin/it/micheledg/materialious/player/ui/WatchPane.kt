package it.micheledg.materialious.player.ui

import androidx.compose.material3.adaptive.currentWindowAdaptiveInfo
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.window.core.layout.WindowSizeClass

/**
 * The watch page when the details sit beside the video: the right pane is [side] wide and runs the whole height, and the
 * left pane starts [videoHeight] down (below the status bar and the video). Null in the single column of a phone.
 */
@Immutable
data class WatchPane(val side: Dp, val videoHeight: Dp)

/** Read by the details drawn under (or beside) the video. */
val LocalWatchPane = compositionLocalOf<WatchPane?> { null }

/** The right pane of the watch page: the related videos, next to the video and its details. */
internal val SIDE_PANE_WIDTH: Dp = 400.dp

/**
 * Wide and tall enough for list and detail side by side: an expanded window (840 dp and up) that is also at least a medium
 * height (480 dp), so a phone on its side stays full screen and a tablet in either direction shows the page.
 */
@Composable
fun rememberSidePane(): Boolean {
    val size = currentWindowAdaptiveInfo().windowSizeClass
    return size.isWidthAtLeastBreakpoint(WindowSizeClass.WIDTH_DP_EXPANDED_LOWER_BOUND) &&
        size.isHeightAtLeastBreakpoint(WindowSizeClass.HEIGHT_DP_MEDIUM_LOWER_BOUND)
}
