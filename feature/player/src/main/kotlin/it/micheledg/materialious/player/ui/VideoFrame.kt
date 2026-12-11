package it.micheledg.materialious.player.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.Placeable
import androidx.compose.ui.unit.Constraints
import kotlin.math.roundToInt

/** How a video sits in the space it is given: its own shape inside it, or enlarged until it covers all of it. */
enum class FrameMode { FIT, FILL }

/**
 * The size of a [aspect] (width over height) picture in a [width] x [height] container: [FrameMode.FIT]
 * keeps all of it and letterboxes the rest, [FrameMode.FILL] covers the container and crops the overflow.
 * Without a known aspect the picture is the container.
 */
fun frameSize(width: Int, height: Int, aspect: Float?, mode: FrameMode): Pair<Int, Int> {
    if (aspect == null || aspect <= 0f || width <= 0 || height <= 0) return width to height
    val containerAspect = width.toFloat() / height
    val widthLimited = if (mode == FrameMode.FIT) aspect >= containerAspect else aspect < containerAspect
    return if (widthLimited) width to (width / aspect).roundToInt() else (height * aspect).roundToInt() to height
}

/** Lays [content] out at the picture's own shape inside the container, centred and clipped to it. */
@Composable
fun VideoFrame(aspect: Float?, mode: FrameMode, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Layout(content = content, modifier = modifier.clipToBounds()) { measurables, constraints ->
        val w = constraints.maxWidth
        val h = constraints.maxHeight
        val (fw, fh) = frameSize(w, h, aspect, mode)
        val placeables: List<Placeable> = measurables.map { it.measure(Constraints.fixed(fw.coerceAtLeast(0), fh.coerceAtLeast(0))) }
        layout(w, h) { placeables.forEach { it.place((w - fw) / 2, (h - fh) / 2) } }
    }
}

/** What a pinch asks of the frame, and what the chip then says. */
enum class Zoom { FILL, ORIGINAL }

/**
 * Pinch-to-zoom the way the YouTube app does it: no continuous scaling, a pinch out of at least
 * [FILL_AT] snaps to fill the screen and a pinch in of at most [FIT_AT] snaps back, whatever came in between.
 * Filling a video that already covers the container changes nothing, so it is not offered.
 */
object ZoomPolicy {
    const val FILL_AT = 1.15f
    const val FIT_AT = 0.87f

    /** [scale] is the gesture's total zoom factor; null when it asks for no change. */
    fun target(scale: Float, filled: Boolean, canFill: Boolean): Zoom? = when {
        scale >= FILL_AT && !filled && canFill -> Zoom.FILL
        scale <= FIT_AT && filled -> Zoom.ORIGINAL
        else -> null
    }

    /** True when filling would crop something: the picture's shape differs from the container's by more than 2%. */
    fun canFill(aspect: Float?, containerAspect: Float): Boolean =
        aspect != null && aspect > 0f && containerAspect > 0f && kotlin.math.abs(aspect / containerAspect - 1f) > 0.02f
}

/**
 * The shape of the box the video gets above the watch details. 16:9 for everything as wide as that or
 * wider and for 4:3; a video taller than it is wide gets a taller box, at most 4:5, so it does not become a sliver.
 */
fun inlineAspect(videoAspect: Float?): Float = when {
    videoAspect == null || videoAspect <= 0f -> 16f / 9f
    videoAspect >= 1f -> 16f / 9f
    else -> videoAspect.coerceAtLeast(4f / 5f)
}

/** A picture taller than it is wide. */
fun isVertical(videoAspect: Float?): Boolean = videoAspect != null && videoAspect > 0f && videoAspect < 1f
