package it.micheledg.materialious.player.ui

import androidx.compose.material3.adaptive.currentWindowAdaptiveInfo
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.window.core.layout.WindowSizeClass

/**
 * The watch page in two columns: the right pane is [side] wide. When [beside] holds (a wide window) it runs the whole
 * height and the left pane starts [videoHeight] down, below the status bar and the video. Otherwise (a tablet in portrait)
 * the video spans the width and both panes sit under it. Null in the single column of a phone.
 */
@Immutable
data class WatchPane(val side: Dp, val videoHeight: Dp, val beside: Boolean = true)

/** Read by the details drawn under (or beside) the video. */
val LocalWatchPane = compositionLocalOf<WatchPane?> { null }

/** The right pane of the watch page: the related videos, next to the video and its details. */
internal val SIDE_PANE_WIDTH: Dp = 400.dp

/** The right column under the video of a medium window (a tablet in portrait). */
internal val COLUMN_PANE_WIDTH: Dp = 360.dp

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

/**
 * A phone turned on its side: a landscape window of compact height that is not one half of a split screen. A split or
 * unfolded window wider than tall is not one. Picture in picture counts as multi-window to the system, not here.
 */
@Composable
fun rememberPhoneSideways(activity: android.app.Activity?): Boolean {
    // Also what recomposes this when the window is split or resized: the multi-window flag alone is not observed.
    val landscape = androidx.compose.ui.platform.LocalConfiguration.current.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE
    val tall = currentWindowAdaptiveInfo().windowSizeClass.isHeightAtLeastBreakpoint(WindowSizeClass.HEIGHT_DP_MEDIUM_LOWER_BOUND)
    val split = activity != null && activity.isInMultiWindowMode && !activity.isInPictureInPictureMode
    return landscape && !tall && !split
}

/**
 * A medium window (600 dp up to the expanded one) that is also at least a medium height: a tablet in portrait. The video
 * keeps the full width and the details and the related videos sit in two columns under it.
 */
@Composable
fun rememberColumnPane(): Boolean {
    val size = currentWindowAdaptiveInfo().windowSizeClass
    return !rememberSidePane() &&
        size.isWidthAtLeastBreakpoint(WindowSizeClass.WIDTH_DP_MEDIUM_LOWER_BOUND) &&
        size.isHeightAtLeastBreakpoint(WindowSizeClass.HEIGHT_DP_MEDIUM_LOWER_BOUND)
}
