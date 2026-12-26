package it.micheledg.materialious.player.ui

import it.micheledg.materialious.ui.OutOfPictureInPicture
import androidx.activity.compose.BackHandler
import androidx.compose.ui.draw.clip
import it.micheledg.materialious.ui.sheetItemColors
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.RepeatOne
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material3.IconToggleButton
import it.micheledg.materialious.player.QueueRepeat
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Bedtime
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.ClosedCaption
import androidx.compose.material.icons.filled.HighQuality
import androidx.compose.material.icons.filled.Cast
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.Switch
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Close
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import it.micheledg.materialious.player.R
import androidx.compose.ui.unit.dp
import it.micheledg.materialious.player.PlayerQueue
import it.micheledg.materialious.player.PlayerUiState
import it.micheledg.materialious.player.playback.Sleep
import it.micheledg.materialious.player.captions.CaptionTrackInfo
import it.micheledg.materialious.player.chapters.Chapters

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChapterSheet(chapters: Chapters, positionMs: Long, onSelect: (Long) -> Unit, onDismiss: () -> Unit, frames: it.micheledg.materialious.player.playback.FrameSource? = null) {
    OutOfPictureInPicture {
        ModalBottomSheet(onDismissRequest = onDismiss) { ChapterSheetContent(chapters, positionMs, onSelect, frames) }
    }
}

/** The chapters in order, each with the video's own frame at its start when the storyboard has one. */
@Composable
fun ChapterSheetContent(chapters: Chapters, positionMs: Long, onSelect: (Long) -> Unit, frames: it.micheledg.materialious.player.playback.FrameSource? = null) {
    val current = chapters.indexAt(positionMs)
    val listState = rememberLazyListState()
    LaunchedEffect(Unit) { if (current > 0) listState.scrollToItem(current) }
    LazyColumn(state = listState) {
        itemsIndexed(chapters.list, contentType = { _, _ -> "chapter" }) { index, chapter ->
            ListItem(
                headlineContent = { Text(chapter.title, maxLines = 2) },
                supportingContent = { Text(formatClock(chapter.startMs)) },
                leadingContent = if (frames == null) null else ({ ChapterFrame(frames, chapter.startMs) }),
                colors = if (index == current) {
                    ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.secondaryContainer)
                } else {
                    sheetItemColors()
                },
                modifier = Modifier.clickable { onSelect(chapter.startMs) },
            )
        }
    }
}

@Composable
private fun ChapterFrame(frames: it.micheledg.materialious.player.playback.FrameSource, startMs: Long) {
    val frame by androidx.compose.runtime.produceState<androidx.compose.ui.graphics.ImageBitmap?>(null, frames, startMs) { value = frames.frameAt(startMs) }
    val shape = androidx.compose.foundation.shape.RoundedCornerShape(8.dp)
    Box(Modifier.width(96.dp).aspectRatio(16f / 9f).clip(shape).background(MaterialTheme.colorScheme.surfaceVariant)) {
        frame?.let { androidx.compose.foundation.Image(it, contentDescription = null, contentScale = androidx.compose.ui.layout.ContentScale.Crop, modifier = Modifier.fillMaxSize()) }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun QueueSheet(queue: PlayerQueue, onDismiss: () -> Unit) {
    OutOfPictureInPicture {
        ModalBottomSheet(onDismissRequest = onDismiss) {
            QueueSheetContent(queue, onSelect = { onDismiss(); queue.onSelect(it) })
        }
    }
}

/** What was queued by hand first, with a way to move or drop each, then the playlist's videos in order, the one playing marked and in view. */
@Composable
fun QueueSheetContent(queue: PlayerQueue, onSelect: (Int) -> Unit) {
    val list = rememberLazyListState(initialFirstVisibleItemIndex = if (queue.upNext.isNotEmpty()) 0 else (queue.index - 1).coerceAtLeast(0))
    Column {
        Row(Modifier.padding(start = 24.dp, end = 12.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
            Text(if (queue.hasList) queue.title else stringResource(R.string.queue), style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            queue.onShuffle?.let { flip ->
                IconToggleButton(checked = queue.shuffle, onCheckedChange = { flip() }) {
                    Icon(Icons.Filled.Shuffle, contentDescription = stringResource(R.string.shuffle))
                }
            }
            queue.onRepeat?.let { flip ->
                val label = stringResource(when (queue.repeat) { QueueRepeat.Off -> R.string.repeat_off; QueueRepeat.All -> R.string.repeat_all; QueueRepeat.One -> R.string.repeat_one })
                IconToggleButton(checked = queue.repeat != QueueRepeat.Off, onCheckedChange = { flip() }) {
                    Icon(if (queue.repeat == QueueRepeat.One) Icons.Filled.RepeatOne else Icons.Filled.Repeat, contentDescription = label)
                }
            }
        }
        LazyColumn(state = list) {
            if (queue.upNext.isNotEmpty()) {
                item(key = "upNextHeader") {
                    Row(Modifier.padding(start = 24.dp, end = 12.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                        Text(stringResource(R.string.queue_next), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary, modifier = Modifier.weight(1f))
                        TextButton(onClick = queue.onUpNextClear) { Text(stringResource(R.string.queue_clear)) }
                    }
                }
                itemsIndexed(queue.upNext, key = { i, e -> "u$i:${e.videoId}" }) { i, e ->
                    ListItem(
                        colors = sheetItemColors(),
                        modifier = Modifier.clickable { queue.onUpNextPlay(i) },
                        headlineContent = { Text(e.title, maxLines = 2, overflow = TextOverflow.Ellipsis) },
                        supportingContent = { Text(e.author, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        trailingContent = {
                            Row {
                                if (i > 0) IconButton(onClick = { queue.onUpNextMoveUp(i) }) { Icon(Icons.Filled.ArrowUpward, contentDescription = stringResource(R.string.queue_move_up)) }
                                IconButton(onClick = { queue.onUpNextRemove(i) }) { Icon(Icons.Filled.Close, contentDescription = stringResource(R.string.queue_remove)) }
                            }
                        },
                    )
                }
                if (queue.hasList) item(key = "listDivider") { HorizontalDivider() }
            }
            if (queue.hasList) itemsIndexed(queue.entries, key = { i, e -> "$i:${e.videoId}" }) { i, e ->
                val now = queue.current && i == queue.index
                ListItem(
                    colors = sheetItemColors(),
                    modifier = Modifier.clickable { onSelect(i) },
                    leadingContent = {
                        // One width for the number and the marker, so the titles line up.
                        androidx.compose.foundation.layout.Box(Modifier.width(24.dp), contentAlignment = androidx.compose.ui.Alignment.Center) {
                            if (now) Icon(Icons.Filled.PlayArrow, contentDescription = stringResource(R.string.now_playing))
                            else Text("${i + 1}", style = MaterialTheme.typography.labelLarge)
                        }
                    },
                    headlineContent = { Text(e.title, maxLines = 2, overflow = TextOverflow.Ellipsis, color = if (now) MaterialTheme.colorScheme.primary else Color.Unspecified) },
                    supportingContent = { Text(e.author, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                )
            }
        }
    }
}

private enum class SettingsPage { MAIN, QUALITY, SPEED, CAPTIONS, SLEEP }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsSheet(
    state: PlayerUiState,
    speed: Float,
    onQuality: (Int?) -> Unit,
    onSpeed: (Float) -> Unit,
    onCaptionsOff: () -> Unit,
    onCaptionTrack: (CaptionTrackInfo) -> Unit,
    onDismiss: () -> Unit,
    onShareAtTime: (() -> Unit)? = null,
    sleep: Sleep = Sleep.Off,
    onSleep: ((Sleep) -> Unit)? = null,
    onPlayOnTv: (() -> Unit)? = null,
    loop: Boolean = false,
    onLoop: ((Boolean) -> Unit)? = null,
) {
    OutOfPictureInPicture {
        ModalBottomSheet(onDismissRequest = onDismiss) {
            SettingsSheetContent(state, speed, onQuality, onSpeed, onCaptionsOff, onCaptionTrack, onDismiss, onShareAtTime = onShareAtTime, sleep = sleep, onSleep = onSleep, onPlayOnTv = onPlayOnTv, loop = loop, onLoop = onLoop)
        }
    }
}

@Composable
fun SettingsSheetContent(
    state: PlayerUiState,
    speed: Float,
    onQuality: (Int?) -> Unit,
    onSpeed: (Float) -> Unit,
    onCaptionsOff: () -> Unit,
    onCaptionTrack: (CaptionTrackInfo) -> Unit,
    onDismiss: () -> Unit,
    initialPage: Int = 0,
    onShareAtTime: (() -> Unit)? = null,
    sleep: Sleep = Sleep.Off,
    /** Null hides the sleep timer entry. */
    onSleep: ((Sleep) -> Unit)? = null,
    onPlayOnTv: (() -> Unit)? = null,
    /** Whether this video plays again when it ends; [onLoop] null hides the switch. */
    loop: Boolean = false,
    onLoop: ((Boolean) -> Unit)? = null,
) {
    var page by remember { mutableStateOf(SettingsPage.entries[initialPage]) }
    // Back leaves a sub-page before it closes the sheet.
    BackHandler(enabled = page != SettingsPage.MAIN) { page = SettingsPage.MAIN }
    run {
        Column(Modifier.verticalScroll(rememberScrollState())) {
            if (page != SettingsPage.MAIN) {
                ListItem(
                    colors = sheetItemColors(),
                    headlineContent = {
                        Text(
                            when (page) {
                                SettingsPage.QUALITY -> stringResource(R.string.quality)
                                SettingsPage.SPEED -> stringResource(R.string.playback_speed)
                                SettingsPage.SLEEP -> stringResource(R.string.sleep_timer)
                                else -> stringResource(R.string.captions)
                            },
                            style = MaterialTheme.typography.titleMedium,
                        )
                    },
                    leadingContent = {
                        IconButton(onClick = { page = SettingsPage.MAIN }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.back)) }
                    },
                )
            }
            when (page) {
                SettingsPage.MAIN -> {
                    if (state.heights.isNotEmpty()) {
                        ListItem(
                            colors = sheetItemColors(),
                            headlineContent = { Text(stringResource(R.string.quality)) },
                            supportingContent = {
                                Text(if (state.selectedHeight == null) "Auto (${state.playingHeight ?: "-"}p)" else "${state.selectedHeight}p")
                            },
                            leadingContent = { Icon(Icons.Filled.HighQuality, contentDescription = null) },
                            modifier = Modifier.clickable { page = SettingsPage.QUALITY },
                        )
                    }
                    ListItem(
                        colors = sheetItemColors(),
                        headlineContent = { Text(stringResource(R.string.playback_speed)) },
                        supportingContent = { Text(formatSpeed(speed)) },
                        leadingContent = { Icon(Icons.Filled.Speed, contentDescription = null) },
                        modifier = Modifier.clickable { page = SettingsPage.SPEED },
                    )
                    if (state.captionTracks.isNotEmpty()) {
                        ListItem(
                            colors = sheetItemColors(),
                            headlineContent = { Text(stringResource(R.string.captions)) },
                            supportingContent = { Text(state.activeCaption?.let { captionLabel(it) } ?: stringResource(R.string.off)) },
                            leadingContent = { Icon(Icons.Filled.ClosedCaption, contentDescription = null) },
                            modifier = Modifier.clickable { page = SettingsPage.CAPTIONS },
                        )
                    }
                    onLoop?.let { change ->
                        ListItem(
                            colors = sheetItemColors(),
                            headlineContent = { Text(stringResource(R.string.loop_video)) },
                            leadingContent = { Icon(Icons.Filled.Repeat, contentDescription = null) },
                            trailingContent = { Switch(checked = loop, onCheckedChange = null) },
                            modifier = Modifier.toggleable(value = loop, role = androidx.compose.ui.semantics.Role.Switch, onValueChange = change),
                        )
                    }
                    onSleep?.let {
                        ListItem(
                            colors = sheetItemColors(),
                            headlineContent = { Text(stringResource(R.string.sleep_timer)) },
                            supportingContent = { Text(sleepLabel(sleep)) },
                            leadingContent = { Icon(Icons.Filled.Bedtime, contentDescription = null) },
                            modifier = Modifier.clickable { page = SettingsPage.SLEEP },
                        )
                    }
                    onPlayOnTv?.let { play ->
                        ListItem(
                            colors = sheetItemColors(),
                            headlineContent = { Text(stringResource(R.string.play_on_tv)) },
                            leadingContent = { Icon(Icons.Filled.Cast, contentDescription = null) },
                            modifier = Modifier.clickable { onDismiss(); play() },
                        )
                    }
                    onShareAtTime?.let { share ->
                        ListItem(
                            colors = sheetItemColors(),
                            headlineContent = { Text(stringResource(R.string.share_at_time)) },
                            leadingContent = { Icon(Icons.Filled.Share, contentDescription = null) },
                            modifier = Modifier.clickable { onDismiss(); share() },
                        )
                    }
                }
                SettingsPage.QUALITY -> {
                    RadioRow(stringResource(R.string.auto), state.selectedHeight == null) { onQuality(null); onDismiss() }
                    for (h in state.heights) RadioRow("${h}p", state.selectedHeight == h) { onQuality(h); onDismiss() }
                }
                SettingsPage.SPEED -> for (s in SPEEDS) RadioRow(formatSpeed(s), s == speed) { onSpeed(s); onDismiss() }
                SettingsPage.SLEEP -> for (c in Sleep.choices) RadioRow(sleepLabel(c), c == sleep) { onSleep?.invoke(c); onDismiss() }
                SettingsPage.CAPTIONS -> {
                    RadioRow(stringResource(R.string.off), !state.captionsOn) { onCaptionsOff(); onDismiss() }
                    for (t in captionTracksSorted(state)) RadioRow(captionLabel(t), state.captionsOn && state.activeCaption?.baseUrl == t.baseUrl) {
                        onCaptionTrack(t)
                        onDismiss()
                    }
                }
            }
        }
    }
}

@Composable
internal fun sleepLabel(s: Sleep): String = when (s) {
    Sleep.Off -> stringResource(R.string.off)
    is Sleep.After -> stringResource(R.string.sleep_minutes, s.minutes)
    Sleep.EndOfVideo -> stringResource(R.string.sleep_end_of_video)
}

/** The language of the active or the first track first, uploaded before automatic, then the rest by name. */
internal fun captionTracksSorted(state: PlayerUiState): List<CaptionTrackInfo> {
    val lead = (state.activeCaption ?: state.captionTracks.firstOrNull { !it.isAuto })?.languageCode
    return state.captionTracks.sortedWith(
        compareBy<CaptionTrackInfo> { it.languageCode != lead }.thenBy { it.isAuto }.thenBy { it.name },
    )
}

@Composable
internal fun captionLabel(t: CaptionTrackInfo): String {
    val name = t.name.ifBlank { t.languageCode }
    return when {
        t.translatedTo != null -> stringResource(R.string.caption_translated, name)
        t.isAuto && !t.name.contains("auto", true) -> stringResource(R.string.caption_auto_generated, name)
        else -> name
    }
}

@Composable
private fun RadioRow(label: String, selected: Boolean, onClick: () -> Unit) {
    ListItem(
        colors = sheetItemColors(),
        headlineContent = { Text(label) },
        leadingContent = { RadioButton(selected = selected, onClick = null) },
        modifier = Modifier.clickable(onClick = onClick),
    )
}
