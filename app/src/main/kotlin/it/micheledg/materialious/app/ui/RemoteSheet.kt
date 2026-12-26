package it.micheledg.materialious.app.ui

import it.micheledg.materialious.ui.OutOfPictureInPicture
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.material3.AssistChip
import it.micheledg.materialious.data.Thumbs
import it.micheledg.materialious.ui.Thumbnail
import it.micheledg.materialious.ui.sheetItemColors
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Cast
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Forward10
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Replay10
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Tv
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import it.micheledg.materialious.R
import it.micheledg.materialious.app.data.PairFailure
import it.micheledg.materialious.app.data.CastFailure
import it.micheledg.materialious.app.data.CastRemote
import it.micheledg.materialious.app.data.RemoteController
import it.micheledg.materialious.app.data.RemoteLink
import it.micheledg.materialious.network.RemoteCommand
import it.micheledg.materialious.network.RemoteQueueItem
import it.micheledg.materialious.network.RemoteState
import it.micheledg.materialious.player.Phase
import it.micheledg.materialious.player.PlayerUiState
import kotlinx.coroutines.delay

private val SPEEDS = listOf(0.5, 0.75, 1.0, 1.25, 1.5, 2.0)

/** m:ss or h:mm:ss. */
fun remoteClock(seconds: Double): String {
    val total = seconds.coerceAtLeast(0.0).toInt()
    val h = total / 3600
    val m = total % 3600 / 60
    val s = total % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
}

/** A video waiting for a TV to be picked: it goes there (or to its queue) as soon as one is connected. */
data class RemoteOffer(val item: RemoteQueueItem, val queueOnly: Boolean = false, val startSeconds: Double? = null)

/** An offer of the video open on the phone, filled with what the phone knows: its words, and where it is in it. */
fun fromPhone(offer: RemoteOffer, phone: PlayerUiState, positionMs: Long, ended: Boolean): RemoteOffer {
    if (phone.videoId != offer.item.videoId) return offer
    val item = offer.item.copy(title = offer.item.title ?: phone.title, author = offer.item.author ?: phone.author)
    // While it loads the player is still on the video before: its position is not this one's.
    val here = positionMs.takeIf { it > 0 && !offer.queueOnly && phone.phase != Phase.LOADING && !phone.isLive && !ended }?.let { it / 1000.0 }
    // The player menu asks with the position in the live's window, which is not a place in the video.
    return offer.copy(item = item, startSeconds = if (phone.isLive) null else here ?: offer.startSeconds)
}

/**
 * The remote: the TVs of the account and the Cast devices to pick from (or a code to link another account's TV), then
 * what the picked one plays with its controls. [offer] is a video the user asked to send.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RemoteSheet(
    remote: RemoteController, cast: CastRemote, offer: RemoteOffer?, onDismiss: () -> Unit, instance: String = "",
    /** Brings an offer up to date with the phone's player as it is sent. */
    fill: (RemoteOffer) -> RemoteOffer = { it },
    /** A video was taken by one of the app's own TVs: the phone stops playing it. */
    onLoadedOnTv: () -> Unit = {},
) {
    val ui by remote.ui.collectAsState()
    val castUi by cast.ui.collectAsState()
    LaunchedEffect(Unit) { remote.refresh(); cast.start(); cast.startDiscovery() }
    // A failure is said while the sheet is up; the next opening starts clean.
    androidx.compose.runtime.DisposableEffect(Unit) { onDispose { cast.stopDiscovery(); cast.clearFailure() } }
    OutOfPictureInPicture {
        ModalBottomSheet(onDismissRequest = onDismiss) {
            Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                val selected = ui.selected
                val casting = castUi.connected
                if (casting != null) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Filled.Cast, null)
                        Text(casting.name, Modifier.weight(1f).padding(start = 12.dp), style = MaterialTheme.typography.titleLarge, maxLines = 1)
                        TextButton(onClick = cast::disconnect) { Text(stringResource(R.string.remote_disconnect)) }
                    }
                    offer?.let { OfferButton(it, castUi.state.videoId) { o -> fill(o).let { f -> cast.play(f.item, f.startSeconds, f.queueOnly) } } }
                    castUi.failure?.let { CastProblem(it) }
                    RemoteControls(castUi.state, castUi.stateAt, cast::send, instance)
                } else if (selected == null) {
                    Text(stringResource(R.string.remote_title), style = MaterialTheme.typography.titleLarge)
                    if (ui.loadFailed) {
                        Text(stringResource(R.string.remote_code_network), color = MaterialTheme.colorScheme.error)
                        TextButton(onClick = remote::refresh) { Text(stringResource(R.string.retry)) }
                    } else if (ui.receivers.isEmpty() && castUi.devices.isEmpty() && ui.loaded) Text(stringResource(R.string.remote_none), style = MaterialTheme.typography.bodyMedium)
                    ui.receivers.forEach { r ->
                        ListItem(
                            colors = sheetItemColors(),
                            modifier = Modifier.fillMaxWidth().clickable { remote.select(r) },
                            leadingContent = { Icon(Icons.Filled.Tv, null) },
                            headlineContent = { Text(r.name) },
                            supportingContent = r.nowPlayingTitle?.let { { Text(it, maxLines = 1) } },
                        )
                    }
                    castUi.devices.forEach { d ->
                        ListItem(
                            colors = sheetItemColors(),
                            modifier = Modifier.fillMaxWidth().clickable { cast.connect(d) },
                            leadingContent = { Icon(Icons.Filled.Cast, null) },
                            headlineContent = { Text(d.name) },
                            supportingContent = if (castUi.connectingId == d.id) ({ Text(stringResource(R.string.remote_connecting)) }) else null,
                        )
                    }
                    castUi.failure?.let { CastProblem(it) }
                    LinkWithCode(ui.pairFailed, remote::pair)
                } else {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Filled.Tv, null)
                        Text(selected.name, Modifier.weight(1f).padding(start = 12.dp), style = MaterialTheme.typography.titleLarge, maxLines = 1)
                        TextButton(onClick = remote::disconnect) { Text(stringResource(R.string.remote_disconnect)) }
                    }
                    when (ui.link) {
                        RemoteLink.Connecting -> Text(stringResource(R.string.remote_connecting))
                        RemoteLink.Offline, RemoteLink.Off -> Text(stringResource(R.string.remote_offline), color = MaterialTheme.colorScheme.error)
                        RemoteLink.Live -> Unit
                    }
                    if (ui.commandFailed) Text(stringResource(R.string.remote_command_failed), color = MaterialTheme.colorScheme.error)
                    offer?.let {
                        OfferButton(it, ui.state.videoId) { o ->
                            val f = fill(o)
                            if (f.queueOnly) remote.send(RemoteCommand.QueueAdd(f.item)) else remote.send(RemoteCommand.Load(f.item.videoId, f.startSeconds), onLoadedOnTv)
                        }
                    }
                    RemoteControls(ui.state, ui.stateAt, remote::send, instance)
                }
            }
        }
    }
}

@Composable
private fun CastProblem(failure: CastFailure) {
    val text = when (failure) {
        CastFailure.Network -> R.string.remote_code_network
        CastFailure.Connect -> R.string.remote_cast_failed
        CastFailure.NotCastable, CastFailure.NotConfigured -> R.string.remote_not_castable
    }
    Text(stringResource(text), color = MaterialTheme.colorScheme.error)
}

@Composable
private fun OfferButton(offer: RemoteOffer, playingId: String?, send: (RemoteOffer) -> Unit) {
    if (!offer.queueOnly && playingId == offer.item.videoId) return
    Button(onClick = { send(offer) }, Modifier.fillMaxWidth()) {
        Text(stringResource(if (offer.queueOnly) R.string.remote_add_queue else R.string.remote_play_here))
    }
}

@Composable
private fun LinkWithCode(failure: PairFailure?, onLink: (String) -> Unit) {
    var code by remember { mutableStateOf("") }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(
            value = code, onValueChange = { code = it.uppercase().take(12) }, singleLine = true,
            label = { Text(stringResource(R.string.remote_link_code)) }, modifier = Modifier.weight(1f),
            isError = failure != null,
            supportingText = failure?.let {
                { Text(stringResource(when (it) { PairFailure.NotValid -> R.string.remote_code_invalid; PairFailure.Limited -> R.string.remote_code_limited; PairFailure.Network -> R.string.remote_code_network })) }
            },
        )
        Button(onClick = { onLink(code) }, enabled = code.length >= 4) { Text(stringResource(R.string.remote_link)) }
    }
}

/** What the TV plays and its controls, laid out like a player: picture, words, position, transport, volume, up next. */
@Composable
fun RemoteControls(state: RemoteState, stateAt: Long, send: (RemoteCommand) -> Unit, instance: String = "") {
    val playingId = state.videoId
    if (playingId == null) { Text(stringResource(R.string.remote_idle)); return }
    // The position moves between reports; a drag holds it still until released.
    var clockNow by remember { mutableStateOf(System.currentTimeMillis()) }
    LaunchedEffect(state, stateAt) { while (true) { clockNow = System.currentTimeMillis(); delay(500) } }
    var dragging by remember { mutableStateOf<Float?>(null) }
    val position = dragging ?: state.positionAfter(clockNow - stateAt).toFloat()
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Thumbnail(
            still(instance, playingId),
            Modifier.align(Alignment.CenterHorizontally).widthIn(max = 400.dp).fillMaxWidth().aspectRatio(16f / 9f).clip(MaterialTheme.shapes.large),
        )
        Column {
            Text(state.title, style = MaterialTheme.typography.titleLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(state.author, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (!state.live && state.duration > 0) Column {
            Slider(
                value = position.coerceIn(0f, state.duration.toFloat()), valueRange = 0f..state.duration.toFloat(),
                onValueChange = { dragging = it },
                onValueChangeFinished = { dragging?.let { send(RemoteCommand.Seek(it.toDouble())) }; dragging = null },
            )
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(remoteClock(position.toDouble()), style = MaterialTheme.typography.labelMedium)
                Text(remoteClock(state.duration), style = MaterialTheme.typography.labelMedium)
            }
        }
        val playing = state.status == "playing" || state.status == "buffering"
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { send(RemoteCommand.Previous) }) { Icon(Icons.Filled.SkipPrevious, stringResource(R.string.remote_previous), Modifier.size(32.dp)) }
            IconButton(onClick = { send(RemoteCommand.SeekBy(-10.0)) }) { Icon(Icons.Filled.Replay10, stringResource(R.string.remote_back_10), Modifier.size(32.dp)) }
            FilledIconButton(onClick = { send(if (playing) RemoteCommand.Pause else RemoteCommand.Play) }, modifier = Modifier.size(96.dp)) {
                Icon(if (playing) Icons.Filled.Pause else Icons.Filled.PlayArrow, stringResource(if (playing) R.string.remote_pause else R.string.remote_play), Modifier.size(48.dp))
            }
            IconButton(onClick = { send(RemoteCommand.SeekBy(10.0)) }) { Icon(Icons.Filled.Forward10, stringResource(R.string.remote_forward_10), Modifier.size(32.dp)) }
            IconButton(onClick = { send(RemoteCommand.Next) }) { Icon(Icons.Filled.SkipNext, stringResource(R.string.remote_next), Modifier.size(32.dp)) }
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            IconButton(onClick = { send(RemoteCommand.Mute(!state.muted)) }) {
                Icon(if (state.muted) Icons.AutoMirrored.Filled.VolumeOff else Icons.AutoMirrored.Filled.VolumeUp, stringResource(if (state.muted) R.string.remote_unmute else R.string.remote_mute))
            }
            var volume by remember(state.volume) { mutableStateOf(state.volume.toFloat()) }
            val volumeName = stringResource(R.string.remote_volume)
            Slider(value = volume, onValueChange = { volume = it }, onValueChangeFinished = { send(RemoteCommand.Volume(volume.toDouble())) }, modifier = Modifier.weight(1f).semantics { contentDescription = volumeName })
            IconButton(onClick = { send(RemoteCommand.Stop) }) { Icon(Icons.Filled.Stop, stringResource(R.string.remote_stop)) }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (state.captionTracks.isNotEmpty()) Box {
                var open by remember { mutableStateOf(false) }
                val active = state.captionTracks.firstOrNull { it.id == state.activeCaption }?.label ?: stringResource(R.string.remote_captions_off)
                AssistChip(onClick = { open = true }, label = { Text(stringResource(R.string.remote_captions) + ": " + active) })
                DropdownMenu(open, { open = false }) {
                    DropdownMenuItem(text = { Text(stringResource(R.string.remote_captions_off)) }, onClick = { open = false; send(RemoteCommand.Captions(null)) })
                    state.captionTracks.forEach { t -> DropdownMenuItem(text = { Text(t.label) }, onClick = { open = false; send(RemoteCommand.Captions(t.id)) }) }
                }
            }
            Box {
                var speedOpen by remember { mutableStateOf(false) }
                AssistChip(onClick = { speedOpen = true }, label = { Text(stringResource(R.string.remote_speed) + ": " + "%sx".format(state.speed.toString().removeSuffix(".0"))) })
                DropdownMenu(speedOpen, { speedOpen = false }) {
                    SPEEDS.forEach { r -> DropdownMenuItem(text = { Text("%sx".format(r.toString().removeSuffix(".0"))) }, onClick = { speedOpen = false; send(RemoteCommand.Speed(r)) }) }
                }
            }
        }
        if (state.queue.isNotEmpty()) Column {
            Text(stringResource(R.string.remote_queue), style = MaterialTheme.typography.titleSmall)
            state.queue.take(8).forEachIndexed { index, item ->
                Row(
                    Modifier.fillMaxWidth().clickable { send(RemoteCommand.QueuePlay(index)) }.padding(vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Thumbnail(still(instance, item.videoId), Modifier.width(96.dp).aspectRatio(16f / 9f).clip(MaterialTheme.shapes.small))
                    Text(item.title ?: item.videoId, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                    IconButton(onClick = { send(RemoteCommand.QueueRemove(index)) }) { Icon(Icons.Filled.Close, stringResource(R.string.remote_queue_remove)) }
                }
            }
        }
    }
}

/** The instance's still of a video: what a TV reports carries no picture. */
private fun still(instance: String, videoId: String) = Thumbs.absolute("/vi/$videoId/mqdefault.jpg", instance)
