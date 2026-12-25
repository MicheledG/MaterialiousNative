package it.micheledg.materialious.app.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.layout
import it.micheledg.materialious.ui.LocalCovered

/**
 * [content] stays composed while [covered] but is not placed: nothing of it is drawn, touched or read aloud, and it keeps
 * its place for when the screen lying over it goes.
 */
@Composable
fun Covered(covered: Boolean, content: @Composable () -> Unit) {
    Box(
        Modifier.layout { measurable, constraints ->
            val placeable = measurable.measure(constraints)
            layout(placeable.width, placeable.height) { if (!covered) placeable.place(0, 0) }
        },
    ) { CompositionLocalProvider(LocalCovered provides covered) { content() } }
}
