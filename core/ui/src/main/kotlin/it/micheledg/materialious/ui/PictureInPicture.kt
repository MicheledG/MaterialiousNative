package it.micheledg.materialious.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.saveable.rememberSaveableStateHolder

/** Whether the app is the small picture in picture window, which shows the video and nothing over it. */
val LocalPictureInPicture = compositionLocalOf { false }

/**
 * For a sheet or a dialog, which is a window of its own and would lie over the video: [content] is not composed in picture
 * in picture, and what it saved comes back with it when the window grows again. Menus are only told to close meanwhile.
 */
@Composable
fun OutOfPictureInPicture(content: @Composable () -> Unit) {
    val saved = rememberSaveableStateHolder()
    if (!LocalPictureInPicture.current) saved.SaveableStateProvider("window", content)
}
