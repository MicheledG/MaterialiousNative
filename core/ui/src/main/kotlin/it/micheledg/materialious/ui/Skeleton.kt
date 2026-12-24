package it.micheledg.materialious.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.dp

/*
 * Placeholders shaped like the content that is on its way. Material 3 has no component for it: these are plain tonal
 * blocks, without motion. A screen reader hears "Loading" once.
 */

/** One block of a skeleton. */
@Composable
private fun Bone(modifier: Modifier, shape: Shape = MaterialTheme.shapes.small) {
    Box(modifier.clip(shape).background(MaterialTheme.colorScheme.surfaceContainerHighest))
}

@Composable
private fun SkeletonBox(modifier: Modifier, content: @Composable BoxScope.() -> Unit) {
    val says = stringResource(R.string.loading)
    Box(modifier.clipToBounds().testTag("skeleton").clearAndSetSemantics { contentDescription = says }, content = content)
}

@Composable
private fun CardBones(edgeToEdge: Boolean) {
    Column(Modifier.fillMaxWidth().padding(horizontal = if (edgeToEdge) 0.dp else 16.dp)) {
        Bone(Modifier.fillMaxWidth().aspectRatio(16f / 9f), if (edgeToEdge) androidx.compose.ui.graphics.RectangleShape else MaterialTheme.shapes.medium)
        Row(Modifier.padding(12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Bone(Modifier.size(40.dp), CircleShape)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Bone(Modifier.fillMaxWidth(0.9f).height(14.dp))
                Bone(Modifier.fillMaxWidth(0.55f).height(12.dp))
            }
        }
    }
}

@Composable
private fun RowBones() {
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Bone(Modifier.width(144.dp).aspectRatio(16f / 9f))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Bone(Modifier.fillMaxWidth().height(14.dp))
            Bone(Modifier.fillMaxWidth(0.7f).height(14.dp))
            Bone(Modifier.fillMaxWidth(0.45f).height(12.dp))
        }
    }
}

/** A list of video cards on its way. */
@Composable
fun CardsSkeleton(modifier: Modifier = Modifier, edgeToEdge: Boolean = true) {
    SkeletonBox(modifier.fillMaxWidth()) { Column { repeat(3) { CardBones(edgeToEdge) } } }
}

/** A list of rows (thumbnail and words) on its way. */
@Composable
fun RowsSkeleton(modifier: Modifier = Modifier, rows: Int = 6) {
    SkeletonBox(modifier.fillMaxWidth()) { Column { repeat(rows) { RowBones() } } }
}

/** A list of channels (picture and name) on its way. */
@Composable
fun ChannelsSkeleton(modifier: Modifier = Modifier) {
    SkeletonBox(modifier.fillMaxWidth()) {
        Column {
            repeat(8) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp), horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                    Bone(Modifier.size(48.dp), CircleShape)
                    Bone(Modifier.fillMaxWidth(0.6f).height(16.dp))
                }
            }
        }
    }
}

/** The watch page under the player: title, channel, actions, then the related rows. */
@Composable
fun WatchSkeleton(modifier: Modifier = Modifier) {
    SkeletonBox(modifier.fillMaxSize()) {
        Column {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Bone(Modifier.fillMaxWidth().height(22.dp))
                Bone(Modifier.fillMaxWidth(0.5f).height(14.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                    Bone(Modifier.size(40.dp), CircleShape)
                    Bone(Modifier.width(160.dp).height(16.dp))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { repeat(3) { Bone(Modifier.width(88.dp).height(32.dp)) } }
            }
            repeat(3) { RowBones() }
        }
    }
}

/** A channel page: banner, identity, tabs and rows. */
@Composable
fun ChannelSkeleton(modifier: Modifier = Modifier) {
    SkeletonBox(modifier.fillMaxSize()) {
        Column {
            Bone(Modifier.fillMaxWidth().aspectRatio(16f / 4f), androidx.compose.ui.graphics.RectangleShape)
            Row(Modifier.padding(16.dp), horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                Bone(Modifier.size(72.dp), CircleShape)
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Bone(Modifier.width(180.dp).height(22.dp))
                    Bone(Modifier.width(120.dp).height(14.dp))
                }
            }
            repeat(3) { RowBones() }
        }
    }
}
