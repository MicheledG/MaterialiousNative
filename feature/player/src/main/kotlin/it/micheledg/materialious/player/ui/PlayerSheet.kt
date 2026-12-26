package it.micheledg.materialious.player.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.exponentialDecay
import androidx.compose.animation.core.spring
import androidx.compose.foundation.clickable
import androidx.compose.foundation.MutatePriority
import androidx.compose.foundation.gestures.AnchoredDraggableState
import androidx.compose.foundation.gestures.DragScope
import androidx.compose.foundation.gestures.DraggableState
import androidx.compose.foundation.gestures.DraggableAnchors
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.animateTo
import androidx.compose.foundation.gestures.anchoredDraggable
import androidx.compose.foundation.gestures.snapTo
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.background
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.lerp as lerpColor
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.layoutId
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import it.micheledg.materialious.player.R
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

/** How far of the way a release commits to the other position without speed: YouTube lets go of the page earlier than half way. */
internal const val SHEET_COMMIT_FRACTION = 0.3f

/** How far of the way to the bar a back gesture pulls the page before it is let go. */
internal const val BACK_PEEK_FRACTION = 0.2f

/** Where the player rests: the whole screen, or the bar above the bottom navigation. In between it only is while a finger or a fling moves it. */
enum class PlayerPosition { Expanded, Minimized }

/** Where the minimised bar docks: the area the destinations use, in window pixels (the bar sits on [bottom], between [left] and [right]). */
@Stable
data class SheetDock(val left: Float, val right: Float, val bottom: Float)

/**
 * The state of the player's sheet: the position it rests in and, while it moves, how far. It is an [AnchoredDraggableState]
 * with two anchors, so a finger moves it continuously and on release it settles on one of them by position and velocity.
 */
@Stable
class PlayerSheetState internal constructor(initial: PlayerPosition, private val velocityThresholdPx: () -> Float) {
    // The state's own settle goes to the nearest anchor whatever threshold it is given, so the release is decided by
    // [settleTarget] in [settle]: YouTube lets go of the page earlier than half way.
    internal val draggable = AnchoredDraggableState(
        initialValue = initial,
        positionalThreshold = { distance -> distance * SHEET_COMMIT_FRACTION },
        velocityThreshold = velocityThresholdPx,
        snapAnimationSpec = spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMediumLow),
        decayAnimationSpec = exponentialDecay(),
    )

    /** The position it rests in, or last rested in; it changes when a move ends, not while it goes. */
    val position: PlayerPosition get() = draggable.settledValue

    /** The position it moves to (or stays in). */
    val target: PlayerPosition get() = draggable.targetValue

    /** 1 when expanded, 0 when minimised, between while it moves. */
    val progress: Float
        get() {
            val distance = draggable.anchors.positionOf(PlayerPosition.Minimized)
            return sheetProgress(draggable.offset, distance, draggable.targetValue == PlayerPosition.Expanded)
        }

    /** The finger lifted at [velocity] (px per second, down positive): the sheet settles where [settleTarget] says. */
    suspend fun settle(velocity: Float) {
        val d = distance
        val offset = draggable.offset
        if (d.isNaN() || offset.isNaN()) return
        draggable.animateTo(settleTarget(offset, d, velocity, draggable.settledValue, velocityThresholdPx()))
    }

    /** Drag state for [sheetDraggable]: deltas move the sheet, and a new touch takes over from a running settle. */
    internal val dragState: DraggableState = object : DraggableState {
        private val scope = object : DragScope {
            override fun dragBy(pixels: Float) { draggable.dispatchRawDelta(pixels) }
        }
        override fun dispatchRawDelta(delta: Float) { draggable.dispatchRawDelta(delta) }
        override suspend fun drag(dragPriority: MutatePriority, block: suspend DragScope.() -> Unit) {
            draggable.anchoredDrag(dragPriority) { _ -> scope.block() }
        }
    }

    /** A back gesture under way, [fraction] of the way through: the open page follows it down a little. */
    internal fun peekBack(fraction: Float) {
        val d = distance
        val offset = draggable.offset
        if (d.isNaN() || offset.isNaN()) return
        draggable.dispatchRawDelta(d * BACK_PEEK_FRACTION * fraction.coerceIn(0f, 1f) - offset)
    }

    suspend fun expand() = draggable.animateTo(PlayerPosition.Expanded)
    suspend fun minimize() = draggable.animateTo(PlayerPosition.Minimized)
    suspend fun snapTo(position: PlayerPosition) = draggable.snapTo(position)

    private var distance = Float.NaN

    internal fun setDistance(distance: Float) {
        if (distance == this.distance) return
        this.distance = distance
        draggable.updateAnchors(DraggableAnchors { PlayerPosition.Expanded at 0f; PlayerPosition.Minimized at distance })
    }
}

/**
 * How far the sheet is from minimised to expanded: [offset] is how far down it was dragged out of 0 (expanded) to [distance]
 * (minimised). Before the anchors exist (no offset yet) it is whole in the position it is going to.
 */
internal fun sheetProgress(offset: Float, distance: Float, expanded: Boolean): Float =
    if (offset.isNaN() || distance.isNaN() || distance <= 0f) (if (expanded) 1f else 0f) else (1f - offset / distance).coerceIn(0f, 1f)

@Composable
fun rememberPlayerSheetState(initial: PlayerPosition = PlayerPosition.Expanded, reset: Any? = Unit): PlayerSheetState {
    val density = LocalDensity.current
    return remember(reset) { PlayerSheetState(initial, velocityThresholdPx = { with(density) { 125.dp.toPx() } }) }
}

/**
 * Where a release settles: a fling of [velocityThreshold] or more goes the way it points; slower, the sheet goes to the other
 * position once it left [from] by more than [SHEET_COMMIT_FRACTION] of the [distance], and back otherwise.
 */
internal fun settleTarget(offset: Float, distance: Float, velocity: Float, from: PlayerPosition, velocityThreshold: Float): PlayerPosition {
    if (abs(velocity) >= velocityThreshold) return if (velocity > 0) PlayerPosition.Minimized else PlayerPosition.Expanded
    val travelled = if (from == PlayerPosition.Expanded) offset else distance - offset
    if (travelled <= distance * SHEET_COMMIT_FRACTION) return from
    return if (from == PlayerPosition.Expanded) PlayerPosition.Minimized else PlayerPosition.Expanded
}

/** Lets a finger move the sheet along the vertical and settle it on release; off while the video is full screen. */
internal fun Modifier.sheetDraggable(state: PlayerSheetState, enabled: Boolean): Modifier =
    draggable(state.dragState, Orientation.Vertical, enabled = enabled, onDragStopped = { velocity -> state.settle(velocity) })

/** The rectangles of the sheet's parts at a progress, in window pixels. */
internal data class SheetGeometry(
    /** The surface everything sits on. */
    val sheet: Rect,
    /** The black area at the top: the strip under the status bar and the video; the video is [videoTop] down. */
    val black: Rect,
    /** Where the video's own box starts (below the status bar strip). */
    val videoTop: Float,
)

/**
 * Where the parts are when the sheet is [progress] of the way expanded: the surface goes from the bar at the [dock] to the
 * whole window, the video from its thumbnail in the bar to the full-width box under the status bar, so the video follows the finger.
 * [full] (full screen, picture in picture) is the video over the whole window.
 */
internal fun sheetGeometry(
    progress: Float,
    window: Size,
    dock: SheetDock,
    miniHeight: Float,
    miniVideo: Size,
    statusTop: Float,
    expandedVideoHeight: Float,
    full: Boolean,
    /** The widest the minimised bar gets: on a wide window it is a card at the right of the area, not a strip across it. */
    barMaxWidth: Float = Float.MAX_VALUE,
    /** How wide the video is when expanded: the whole window, or the left pane when the details sit beside it. */
    videoWidth: Float = window.width,
): SheetGeometry {
    if (full) {
        val all = Rect(0f, 0f, window.width, window.height)
        return SheetGeometry(all, all, 0f)
    }
    val p = progress.coerceIn(0f, 1f)
    fun lerp(a: Float, b: Float) = a + (b - a) * p
    val miniTop = dock.bottom - miniHeight
    val barLeft = maxOf(dock.left, dock.right - barMaxWidth)
    val left = barLeft * (1f - p)
    val top = miniTop * (1f - p)
    val sheet = Rect(left, top, lerp(dock.right, window.width), lerp(dock.bottom, window.height))
    val videoTop = top + statusTop * p
    val videoBottom = videoTop + lerp(miniVideo.height, expandedVideoHeight)
    val black = Rect(left, top, left + lerp(miniVideo.width, videoWidth), videoBottom)
    return SheetGeometry(sheet, black, videoTop)
}

private enum class Part { Blocker, Below, Video, Mini }

/**
 * The player as one surface that is a full page and a bar and everything between. [video] fills the black box at the top (one
 * composition, so the picture is never torn down and nothing reloads when it opens or closes), [below] is the watch details
 * under it, [miniBar] the title and buttons of the bar. A vertical drag on the video or the bar moves the sheet continuously
 * ([state]); a sideways drag on the bar closes it ([onClose]).
 *
 * The video is never inside a layer with transparency (a surface view does not survive one): only the details and the bar fade.
 */
@Composable
fun PlayerSheet(
    state: PlayerSheetState,
    dock: SheetDock,
    videoAspect: Float?,
    full: Boolean,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    /** True on a window wide enough for the details to sit beside the video instead of under it. */
    sidePane: Boolean = false,
    /** True on a medium window: the video keeps the width and the details are in two columns under it. */
    columns: Boolean = false,
    miniBar: @Composable () -> Unit,
    below: @Composable ColumnScope.() -> Unit,
    video: @Composable () -> Unit,
) {
    val density = LocalDensity.current
    val miniHeight = with(density) { MINI_HEIGHT.toPx() }
    val miniVideo = with(density) { Size(MINI_VIDEO_WIDTH.toPx(), MINI_VIDEO_HEIGHT.toPx()) }
    val statusTop = WindowInsets.statusBars.getTop(density).toFloat()
    val barMax = with(density) { MINI_BAR_MAX_WIDTH.toPx() }
    val sideWidth = with(density) { SIDE_PANE_WIDTH.toPx() }
    // What the details need to know about the page they are drawn on: how much of the left is the video, how wide the right is.
    val windowWidthDp = androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp.dp
    val windowHeight = androidx.compose.ui.platform.LocalWindowInfo.current.containerSize.height.toFloat()
    val detailsMin = with(density) { DETAILS_MIN_HEIGHT.toPx() }
    val pane = when {
        sidePane -> {
            val videoWidthDp = windowWidthDp - SIDE_PANE_WIDTH
            val videoHeight = pageVideoHeight(with(density) { videoWidthDp.toPx() }, videoAspect, windowHeight - statusTop, detailsMin)
            WatchPane(SIDE_PANE_WIDTH, with(density) { (statusTop + videoHeight).toDp() })
        }
        columns -> WatchPane(COLUMN_PANE_WIDTH, 0.dp, beside = false)
        else -> null
    }
    val distance = (dock.bottom - miniHeight).coerceAtLeast(1f)
    SideEffect { state.setDistance(distance) }
    val scope = rememberCoroutineScope()
    val surface = MaterialTheme.colorScheme.surface
    val bar = MaterialTheme.colorScheme.surfaceContainerHigh
    val line = MaterialTheme.colorScheme.outlineVariant
    // Sideways on the bar: how far it is dragged out of the way, to close it.
    val away = remember { Animatable(0f) }
    val minimized by remember { derivedStateOf { state.position == PlayerPosition.Minimized && state.progress <= 0f } }
    // The bar stays composed the whole way, invisible past BAR_UNTIL, and until the page is settled: the drag that began on it,
    // and the settle that ends it, run in its node, and losing the node would cut both short.
    val showBar by remember { derivedStateOf { state.position != PlayerPosition.Expanded || state.progress < 1f } }
    val belowClip = remember { mutableFloatStateOf(Float.MAX_VALUE) }
    val expandNow: () -> Unit = { scope.launch { state.expand() } }

    // The sheet paints its own surface with drawBehind, not a Surface, so nothing here provides a content colour: without
    // this a Text with no colour falls back to LocalContentColor's default, black, which is unreadable on a dark scheme.
    CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onSurface) {
    Layout(
        modifier = modifier
            .fillMaxSize()
            .drawBehind { drawRect(Color.Black, alpha = SCRIM * state.progress) },
        content = {
            // Blocks what is behind the sheet and is its surface.
            Box(
                Modifier.layoutId(Part.Blocker)
                    .drawBehind {
                        val p = state.progress
                        drawRect(lerpColor(bar, surface, p))
                        if (p < 1f) drawRect(line.copy(alpha = 1f - p), size = Size(size.width, 1.dp.toPx()))
                    }
                    .pointerInput(Unit) { detectTapGestures { } },
            )
            CompositionLocalProvider(LocalWatchPane provides pane) {
                Column(
                    Modifier.layoutId(Part.Below)
                        .drawWithContent {
                            // The details are cut off where the surface ends while it shrinks.
                            clipRect(bottom = belowClip.floatValue) { this@drawWithContent.drawContent() }
                        },
                    content = below,
                )
            }
            Box(
                Modifier.layoutId(Part.Video)
                    .background(Color.Black)
                    .sheetDraggable(state, enabled = !full),
            ) {
                // The picture starts under the status bar strip, which is black like the video and shrinks away with it.
                Box(
                    Modifier.layout { measurable, c ->
                        val top = if (full) 0 else (statusTop * state.progress).roundToInt()
                        val placeable = measurable.measure(Constraints.fixed(c.maxWidth, (c.maxHeight - top).coerceAtLeast(0)))
                        layout(c.maxWidth, c.maxHeight) { placeable.place(0, top) }
                    },
                ) { video() }
            }
            if (showBar) {
                Box(
                    Modifier.layoutId(Part.Mini)
                        .sheetDraggable(state, enabled = !full)
                        .clickable(onClickLabel = stringResource(R.string.expand_player)) { expandNow() },
                ) {
                    Box(
                        Modifier.draggable(
                            rememberDraggableState { delta -> scope.launch(start = CoroutineStart.UNDISPATCHED) { away.snapTo(away.value + delta) } },
                            Orientation.Horizontal, enabled = minimized,
                            onDragStopped = { velocity ->
                                val width = minOf(dock.right - dock.left, barMax)
                                if (abs(away.value) > width * 0.4f || abs(velocity) > 1_500f) {
                                    away.animateTo(if (away.value + velocity * 0.1f < 0) -width else width)
                                    onClose()
                                } else away.animateTo(0f)
                            },
                        ),
                    ) { miniBar() }
                }
            }
        },
    ) { measurables, constraints ->
        val w = constraints.maxWidth
        val h = constraints.maxHeight
        val videoWidth = if (sidePane) w - sideWidth else w.toFloat()
        val expandedVideoHeight = pageVideoHeight(videoWidth, videoAspect, h - statusTop, detailsMin)
        val progress = if (full) 1f else state.progress
        val g = sheetGeometry(progress, Size(w.toFloat(), h.toFloat()), dock, miniHeight, miniVideo, statusTop, expandedVideoHeight, full, barMax, videoWidth)
        val dx = if (full) 0 else away.value.roundToInt()
        fun Rect.fixed() = Constraints.fixed(width.roundToInt().coerceAtLeast(0), height.roundToInt().coerceAtLeast(0))
        val byPart = measurables.associateBy { it.layoutId as Part }
        val blocker = byPart[Part.Blocker]!!.measure(g.sheet.fixed())
        val video = byPart[Part.Video]!!.measure(g.black.fixed())
        // Under the video, or (beside it) the whole page, with the video drawn over the corner it leaves free.
        val belowHeight = (if (sidePane) h.toFloat() else h - (statusTop + expandedVideoHeight)).roundToInt().coerceAtLeast(0)
        val below = byPart[Part.Below]!!.measure(Constraints.fixed(w, belowHeight))
        val mini = byPart[Part.Mini]?.measure(Constraints.fixed(g.sheet.width.roundToInt().coerceAtLeast(0), miniHeight.roundToInt()))
        layout(w, h) {
            blocker.place(g.sheet.left.roundToInt() + dx, g.sheet.top.roundToInt())
            // The details follow the video down and fade; once the sheet is a bar they are not placed, so nothing of them can take a touch.
            // Full screen and picture in picture have none either: composed, never placed.
            if (!full && progress > 0.001f) {
                val belowTop = if (sidePane) g.sheet.top else g.black.bottom
                belowClip.floatValue = g.sheet.bottom - belowTop
                below.placeWithLayer(g.sheet.left.roundToInt(), belowTop.roundToInt()) { alpha = ((progress - 0.3f) / 0.7f).coerceIn(0f, 1f) }
            }
            video.place(g.black.left.roundToInt() + dx, g.black.top.roundToInt())
            mini?.placeWithLayer(g.sheet.left.roundToInt() + dx, g.sheet.top.roundToInt()) { alpha = ((BAR_UNTIL - progress) / BAR_UNTIL).coerceIn(0f, 1f) }
        }
    }
    }
}

/** The height of the video on the page: its own at [width], less when the window is so short that nothing of the details would be left. */
internal fun pageVideoHeight(width: Float, videoAspect: Float?, available: Float, detailsMin: Float): Float =
    minOf(width / inlineAspect(videoAspect), maxOf(available - detailsMin, available / 2)).coerceAtLeast(0f)

/** What a short window keeps for the details under the video. */
internal val DETAILS_MIN_HEIGHT: Dp = 96.dp

/** Height of the bar: the 16:9 thumbnail and the thin progress line under it. */
internal val MINI_VIDEO_WIDTH: Dp = 112.dp
internal val MINI_VIDEO_HEIGHT: Dp = 63.dp
internal val MINI_HEIGHT: Dp = 67.dp

/** The widest the bar gets. */
internal val MINI_BAR_MAX_WIDTH: Dp = 440.dp
private const val BAR_UNTIL = 0.35f
private const val SCRIM = 0.4f
