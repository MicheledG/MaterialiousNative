package it.micheledg.materialious.ui

import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.foundation.background
import android.content.Context
import android.content.Intent
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.filled.Cast
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.WatchLater
import androidx.compose.material.icons.automirrored.filled.PlaylistPlay
import androidx.compose.material.icons.automirrored.filled.PlaylistAdd
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.material.icons.filled.PlaylistPlay
import androidx.compose.material3.Card
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.painter.ColorPainter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import it.micheledg.materialious.data.DeArrowBranding
import it.micheledg.materialious.data.DeArrowClient
import it.micheledg.materialious.data.Thumbs
import it.micheledg.materialious.data.VideoRef
import it.micheledg.materialious.data.WatchProgress

/**
 * What the shell does with a video the user picks from any list. [onAddToPlaylist] null hides the entry
 * (no playlist store on this profile); [onShare] null uses the system share sheet.
 */
class VideoActions(
    val onOpen: (videoId: String) -> Unit,
    val onOpenChannel: (channelId: String) -> Unit,
    val onAddToPlaylist: ((VideoRef) -> Unit)? = null,
    val onShare: ((VideoRef) -> Unit)? = null,
    /** Null hides the TV entries: the profile cannot reach a TV. */
    val onPlayOnTv: ((VideoRef) -> Unit)? = null,
    val onAddToTvQueue: ((VideoRef) -> Unit)? = null,
    /** Entries a screen adds to the menu (remove from the playlist, from the history). */
    val extras: List<VideoMenuEntry> = emptyList(),
    /** Saves to Watch later with no sheet; null hides the entry. */
    val onSaveToWatchLater: ((VideoRef) -> Unit)? = null,
    /** The local Like of the watch page; null hides the button. */
    val likes: VideoLikes? = null,
    /** "Play next" and "Add to queue"; null hides both. */
    val queueing: VideoQueueing? = null,
) {
    /** The same actions with [open] in place of the open action (a list that counts what the viewer opens). */
    fun withOpen(open: (videoId: String) -> Unit) = VideoActions(
        open, onOpenChannel, onAddToPlaylist, onShare, onPlayOnTv, onAddToTvQueue, extras, onSaveToWatchLater, likes, queueing,
    )

    /** The same actions with [open] in place of the one that opens a channel. */
    fun withChannel(open: (channelId: String) -> Unit) = VideoActions(
        onOpen, open, onAddToPlaylist, onShare, onPlayOnTv, onAddToTvQueue, extras, onSaveToWatchLater, likes, queueing,
    )

    /** The same actions with [more] added at the end of the menu. */
    fun withExtras(more: List<VideoMenuEntry>) = VideoActions(
        onOpen, onOpenChannel, onAddToPlaylist, onShare, onPlayOnTv, onAddToTvQueue, extras + more, onSaveToWatchLater, likes, queueing,
    )
}

/**
 * The Like of a video. Neither server has one, so it is kept on this profile (a private "Liked videos" playlist) and
 * teaches the Home feed; [liked] holds the ids that are liked and [onToggle] flips one.
 */
class VideoLikes(val liked: kotlinx.coroutines.flow.StateFlow<Set<String>>, val onToggle: (VideoRef) -> Unit)

/** The queue the viewer builds by hand: [playNext] puts the video first, [add] last. */
class VideoQueueing(val playNext: (VideoRef) -> Unit, val add: (VideoRef) -> Unit)

/** An entry a screen adds to the menu of a video; [icon] defaults to the bin, which fits a removal. */
data class VideoMenuEntry(val label: String, val icon: androidx.compose.ui.graphics.vector.ImageVector? = null, val onClick: (VideoRef) -> Unit)

/** Where lists and the watch page ask for DeArrow titles and thumbnails; null when the profile has it off. */
val LocalDeArrow = androidx.compose.runtime.staticCompositionLocalOf<DeArrowClient?> { null }

/** The DeArrow branding of [videoId]: null until it arrives, and when there is none or DeArrow is off. */
@Composable
fun rememberBranding(videoId: String): DeArrowBranding? {
    val client = LocalDeArrow.current ?: return null
    return androidx.compose.runtime.produceState<DeArrowBranding?>(null, client, videoId) { value = client.branding(videoId) }.value
}

/** The YouTube addresses the app shares: plain links that open anywhere, never the server's own. */
object ShareLinks {
    /** [atSeconds] adds the position (`&t=`); the plain Share leaves it out. */
    fun video(videoId: String, atSeconds: Int? = null): String =
        "https://www.youtube.com/watch?v=$videoId" + (atSeconds?.takeIf { it > 0 }?.let { "&t=$it" } ?: "")
    fun short(videoId: String): String = "https://www.youtube.com/shorts/$videoId"
    fun channel(channelId: String): String = "https://www.youtube.com/channel/$channelId"
    fun playlist(playlistId: String): String = "https://www.youtube.com/playlist?list=$playlistId"
}

fun shareText(context: Context, text: String, subject: String?) {
    val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
    subject?.let { send.putExtra(Intent.EXTRA_SUBJECT, it) }
    context.startActivity(Intent.createChooser(send, null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
}

/** Opens the system share sheet with the video's YouTube address. */
fun shareVideo(context: Context, ref: VideoRef, atSeconds: Int? = null) =
    shareText(context, ShareLinks.video(ref.videoId, atSeconds), ref.title)

/** Where the open video is playing, written by the player host and read when the viewer taps Share. */
class PlaybackPosition {
    @Volatile var videoId: String = ""
    @Volatile var positionMs: Long = 0
}

val LocalPlaybackPosition = androidx.compose.runtime.staticCompositionLocalOf<PlaybackPosition?> { null }

/** Share with a choice of starting where the video is now, as the YouTube app offers; [onShare] gets the second or null. */
@Composable
fun ShareDialog(atSeconds: Int, onShare: (Int?) -> Unit, onDismiss: () -> Unit) {
    var withTime by rememberSaveable { mutableStateOf(true) }
    OutOfPictureInPicture {
        androidx.compose.material3.AlertDialog(
            onDismissRequest = onDismiss,
            title = { Text(stringResource(R.string.share)) },
            text = {
                Row(Modifier.fillMaxWidth().clickable { withTime = !withTime }.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    androidx.compose.material3.Checkbox(checked = withTime, onCheckedChange = { withTime = it })
                    Text(stringResource(R.string.share_start_at, VideoCardModel.clock(atSeconds)), Modifier.padding(start = 8.dp))
                }
            },
            confirmButton = { androidx.compose.material3.TextButton(onClick = { onShare(if (withTime) atSeconds else null) }) { Text(stringResource(R.string.share)) } },
            dismissButton = { androidx.compose.material3.TextButton(onClick = onDismiss) { Text(stringResource(R.string.dialog_cancel)) } },
        )
    }
}

fun shareChannel(context: Context, channelId: String, name: String?) = shareText(context, ShareLinks.channel(channelId), name)

fun sharePlaylist(context: Context, playlistId: String, title: String?) = shareText(context, ShareLinks.playlist(playlistId), title)

/** Asks before an unsubscribe, as YouTube does; a subscribe needs no question. */
@Composable
fun UnsubscribeDialog(channel: String, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    OutOfPictureInPicture {
        androidx.compose.material3.AlertDialog(
            onDismissRequest = onDismiss,
            title = { Text(stringResource(R.string.unsubscribe_confirm, channel)) },
            confirmButton = { androidx.compose.material3.TextButton(onClick = onConfirm) { Text(stringResource(R.string.unsubscribe)) } },
            dismissButton = { androidx.compose.material3.TextButton(onClick = onDismiss) { Text(stringResource(R.string.dialog_cancel)) } },
        )
    }
}

/** Addresses the image host answered 404 for this run, so a scroll does not ask for the same missing still again. */
private val missingStills = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()

/**
 * A video still, fetched at the size it is drawn: the ladder's smallest still that is not blurrier than
 * the box, with the next smaller one as the fallback when the widest does not exist for the video.
 */
@Composable
fun Thumbnail(url: String?, modifier: Modifier = Modifier) {
    val placeholder = ColorPainter(MaterialTheme.colorScheme.surfaceVariant)
    BoxWithConstraints(modifier) {
        // The still is cropped to fill the box, so a tall box needs the width its height implies.
        val w = if (constraints.hasBoundedWidth) constraints.maxWidth else 0
        val h = if (constraints.hasBoundedHeight) constraints.maxHeight else 0
        val px = maxOf(w, h * 16 / 9).takeIf { it > 0 } ?: 480
        val chain = remember(url, w, h) { url?.let { if (w in 1 until h) Thumbs.portrait(it, w, h) else Thumbs.candidates(it, px) }.orEmpty() }
        var step by remember(chain) { mutableIntStateOf(chain.indexOfFirst { it !in missingStills }.coerceAtLeast(0)) }
        AsyncImage(
            model = chain.getOrNull(step) ?: url,
            contentDescription = null,
            placeholder = placeholder,
            error = placeholder,
            fallback = placeholder,
            contentScale = ContentScale.Crop,
            onError = { e ->
                val failed = (e.result.throwable as? coil3.network.HttpException)?.response?.code == 404
                if (failed) {
                    chain.getOrNull(step)?.let(missingStills::add)
                    if (step < chain.lastIndex) step++
                }
            },
            modifier = Modifier.fillMaxSize(),
        )
    }
}

/** The channel pictures known beyond what a list carries; [onCards] is the setting that shows them on video cards. */
class KnownAvatars(private val urls: () -> Map<String, String> = ::emptyMap, private val instance: String = "", val onCards: Boolean = true) {
    operator fun get(channelId: String): String? = urls()[channelId]?.let { Thumbs.absolute(it, instance) }
}

val LocalKnownAvatars = androidx.compose.runtime.compositionLocalOf { KnownAvatars() }

/**
 * The channel's picture ([url] as the list carries it, else the known one), with its first letter on a tonal circle
 * until the picture is there and when there is none.
 */
@Composable
fun ChannelAvatar(url: String?, channelId: String, name: String, size: androidx.compose.ui.unit.Dp, modifier: Modifier = Modifier, onCard: Boolean = false) {
    val known = LocalKnownAvatars.current
    val address = url ?: if (onCard && !known.onCards) null else known[channelId]
    if (address == null) {
        LetterAvatar(name, size, modifier)
        return
    }
    var loaded by remember(address) { mutableStateOf(false) }
    Box(modifier.size(size)) {
        if (!loaded) LetterAvatar(name, size)
        AsyncImage(
            model = address,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            onState = { loaded = it is coil3.compose.AsyncImagePainter.State.Success },
            modifier = Modifier.matchParentSize().clip(CircleShape),
        )
    }
}

@Composable
private fun LetterAvatar(name: String, size: androidx.compose.ui.unit.Dp, modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier.size(size), shape = CircleShape,
        color = MaterialTheme.colorScheme.primaryContainer, contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
    ) {
        Box(contentAlignment = Alignment.Center) { Text(name.trim().take(1).uppercase(), style = MaterialTheme.typography.labelLarge, maxLines = 1) }
    }
}

@Composable
fun Avatar(url: String?, size: androidx.compose.ui.unit.Dp, modifier: Modifier = Modifier) {
    val placeholder = ColorPainter(MaterialTheme.colorScheme.surfaceVariant)
    AsyncImage(
        model = url,
        contentDescription = null,
        placeholder = placeholder,
        error = placeholder,
        fallback = placeholder,
        contentScale = ContentScale.Crop,
        modifier = modifier.size(size).clip(CircleShape),
    )
}

/** The length, "Live" or "Upcoming" chip drawn over a thumbnail. */
@Composable
private fun DurationBadge(model: VideoCardModel, modifier: Modifier = Modifier) {
    val text = when {
        model.live -> stringResource(R.string.live_now)
        model.upcoming -> stringResource(R.string.upcoming)
        model.short && model.duration == null -> stringResource(R.string.short_label)
        else -> model.duration
    } ?: return
    Surface(
        modifier = modifier.padding(6.dp),
        shape = MaterialTheme.shapes.extraSmall,
        color = if (model.live) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.scrim.copy(alpha = 0.8f),
        contentColor = if (model.live) MaterialTheme.colorScheme.onError else Color.White,
    ) { Text(text, modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp), style = MaterialTheme.typography.labelSmall) }
}

/** `4.1M views · 3 days ago`; the pieces a list does not carry are left out. */
@Composable
fun metaLine(model: VideoCardModel): String {
    val views = when {
        model.views != null -> stringResource(R.string.views_count, compactCount(model.views))
        model.viewsText.isNotBlank() -> model.viewsText
        else -> null
    }
    // Non-breaking spaces inside each part: a long line wraps at the dot, never inside "1 year ago".
    val date = model.published.takeIf { it.isNotBlank() }?.let { if (model.watched) stringResource(R.string.watched_at, it) else it }
    return listOfNotNull(views, date).joinToString(" · ") { it.replace(' ', '\u00A0') }
}

/** Where cards ask how much of a video was watched; null when the profile keeps no history. */
val LocalWatchProgress = androidx.compose.runtime.staticCompositionLocalOf<WatchProgress?> { null }

/**
 * How much of the video was watched, along the foot of the thumbnail. A card that carries its own progress (History,
 * Home) shows that; any other asks the profile's history and fills in when the answer lands.
 */
@Composable
fun WatchedBar(model: VideoCardModel, modifier: Modifier = Modifier) {
    val source = LocalWatchProgress.current
    androidx.compose.runtime.LaunchedEffect(source, model.videoId, model.progress) { if (model.progress <= 0f) source?.want(model.videoId) }
    val fractions = source?.fractions?.collectAsStateWithLifecycle()
    val progress = if (model.progress > 0f) model.progress else fractions?.value?.get(model.videoId) ?: 0f
    if (progress <= 0f) return
    LinearProgressIndicator(progress = { progress }, modifier = modifier.fillMaxWidth(), drawStopIndicator = {})
}

/** The three dots of a card or row: they open the same sheet a long press opens. */
@Composable
fun VideoOverflowMenu(model: VideoCardModel, actions: VideoActions, modifier: Modifier = Modifier) {
    var open by rememberSaveable { mutableStateOf(false) }
    Box(modifier) {
        IconButton(onClick = { open = true }) { Icon(Icons.Filled.MoreVert, contentDescription = stringResource(R.string.more_options)) }
    }
    if (open) VideoOptionsSheet(model, actions, onDismiss = { open = false })
}

/** What can be done with a video from a list, as a bottom sheet like YouTube's. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VideoOptionsSheet(model: VideoCardModel, actions: VideoActions, onDismiss: () -> Unit) {
    val context = LocalContext.current
    OutOfPictureInPicture {
        ModalBottomSheet(onDismissRequest = onDismiss) {
            Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 16.dp)) {
                Text(
                    model.title, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp),
                )
                actions.onSaveToWatchLater?.let { save ->
                    ListItem(
                        colors = sheetItemColors(),
                        modifier = Modifier.clickable { onDismiss(); save(model.ref) },
                        leadingContent = { Icon(Icons.Filled.WatchLater, contentDescription = null) },
                        headlineContent = { Text(stringResource(R.string.save_to_watch_later)) },
                    )
                }
                actions.queueing?.let { q ->
                    ListItem(
                        colors = sheetItemColors(),
                        modifier = Modifier.clickable { onDismiss(); q.playNext(model.ref) },
                        leadingContent = { Icon(Icons.AutoMirrored.Filled.PlaylistPlay, contentDescription = null) },
                        headlineContent = { Text(stringResource(R.string.play_next)) },
                    )
                    ListItem(
                        colors = sheetItemColors(),
                        modifier = Modifier.clickable { onDismiss(); q.add(model.ref) },
                        leadingContent = { Icon(Icons.AutoMirrored.Filled.QueueMusic, contentDescription = null) },
                        headlineContent = { Text(stringResource(R.string.add_to_queue)) },
                    )
                }
                actions.onAddToPlaylist?.let { add ->
                    ListItem(
                        colors = sheetItemColors(),
                        modifier = Modifier.clickable { onDismiss(); add(model.ref) },
                        leadingContent = { Icon(Icons.AutoMirrored.Filled.PlaylistAdd, contentDescription = null) },
                        headlineContent = { Text(stringResource(R.string.add_to_playlist)) },
                    )
                }
                actions.onPlayOnTv?.let { play ->
                    ListItem(
                        colors = sheetItemColors(),
                        modifier = Modifier.clickable { onDismiss(); play(model.ref) },
                        leadingContent = { Icon(Icons.Filled.Cast, contentDescription = null) },
                        headlineContent = { Text(stringResource(R.string.play_on_tv)) },
                    )
                }
                actions.onAddToTvQueue?.let { queue ->
                    ListItem(
                        colors = sheetItemColors(),
                        modifier = Modifier.clickable { onDismiss(); queue(model.ref) },
                        leadingContent = { Icon(Icons.AutoMirrored.Filled.QueueMusic, contentDescription = null) },
                        headlineContent = { Text(stringResource(R.string.add_to_tv_queue)) },
                    )
                }
                ListItem(
                        colors = sheetItemColors(),
                    modifier = Modifier.clickable { onDismiss(); (actions.onShare ?: { shareVideo(context, it) })(model.ref) },
                    leadingContent = { Icon(Icons.Filled.Share, contentDescription = null) },
                    headlineContent = { Text(stringResource(R.string.share)) },
                )
                actions.extras.forEach { entry ->
                    ListItem(
                        colors = sheetItemColors(),
                        modifier = Modifier.clickable { onDismiss(); entry.onClick(model.ref) },
                        leadingContent = { Icon(entry.icon ?: Icons.Filled.Delete, contentDescription = null) },
                        headlineContent = { Text(entry.label) },
                    )
                }
                if (model.channelId.isNotBlank()) {
                    ListItem(
                        colors = sheetItemColors(),
                        modifier = Modifier.clickable { onDismiss(); actions.onOpenChannel(model.channelId) },
                        leadingContent = { Icon(Icons.Filled.AccountCircle, contentDescription = null) },
                        headlineContent = { Text(stringResource(R.string.go_to_channel)) },
                    )
                }
            }
        }
    }
}

/**
 * The vertical item, as in the YouTube app: the thumbnail with its length and progress, then a row with the channel
 * picture, the title and one line "channel · views · date", and the menu. [edgeToEdge] runs the thumbnail to the
 * screen edges (a phone's single column); otherwise it has rounded corners. No container around either.
 */
@Composable
fun VideoCard(model: VideoCardModel, actions: VideoActions, modifier: Modifier = Modifier, edgeToEdge: Boolean = false) {
    val branding = rememberBranding(model.videoId)
    val title = branding?.title ?: model.title
    val open = spokenCard(model)
    var menu by rememberSaveable { mutableStateOf(false) }
    if (menu) VideoOptionsSheet(model, actions, onDismiss = { menu = false })
    Column(
        modifier = modifier.fillMaxWidth().semantics { contentDescription = open }
            .combinedClickable(role = androidx.compose.ui.semantics.Role.Button, onClick = { actions.onOpen(model.videoId) }, onLongClick = { menu = true }, onLongClickLabel = stringResource(R.string.more_options)),
    ) {
        Box(if (edgeToEdge) Modifier else Modifier.clip(MaterialTheme.shapes.medium)) {
            Thumbnail(branding?.thumbnailUrl ?: model.thumbnailUrl, Modifier.fillMaxWidth().aspectRatio(16f / 9f))
            DurationBadge(model, Modifier.align(Alignment.BottomEnd))
            WatchedBar(model, Modifier.align(Alignment.BottomCenter))
        }
        Row(
            Modifier.padding(start = if (edgeToEdge) 12.dp else 0.dp, top = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            ChannelAvatar(model.avatarUrl, model.channelId, model.channel, 40.dp, onCard = true)
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                val secondary = listOf(model.channel, metaLine(model)).filter { it.isNotBlank() }.joinToString(" · ")
                if (secondary.isNotEmpty()) Text(secondary, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            VideoOverflowMenu(model, actions)
        }
    }
}

/**
 * A Short in a grid, as in the YouTube app: its cover, upright, with the views over the foot. The title is what TalkBack
 * says and what the menu (a long press) opens with; [titled] draws it above the views, for a row of different channels.
 */
@Composable
fun ShortCard(model: VideoCardModel, actions: VideoActions, modifier: Modifier = Modifier, titled: Boolean = false) {
    val open = spokenCard(model)
    var menu by rememberSaveable { mutableStateOf(false) }
    if (menu) VideoOptionsSheet(model, actions, onDismiss = { menu = false })
    Box(
        modifier.fillMaxWidth().aspectRatio(SHORT_ASPECT).semantics { contentDescription = open }
            .combinedClickable(role = androidx.compose.ui.semantics.Role.Button, onClick = { actions.onOpen(model.videoId) }, onLongClick = { menu = true }, onLongClickLabel = stringResource(R.string.more_options)),
    ) {
        Thumbnail(model.thumbnailUrl, Modifier.fillMaxSize())
        val views = metaLine(model.copy(published = ""))
        // A veil that darkens towards the foot, so white text reads on any cover.
        if (titled || views.isNotEmpty()) Column(
            Modifier.align(Alignment.BottomStart).fillMaxWidth()
                .background(androidx.compose.ui.graphics.Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.7f))))
                .padding(start = 8.dp, end = 8.dp, top = 24.dp, bottom = 8.dp).clearAndSetSemantics {},
        ) {
            if (titled) Text(model.title, color = Color.White, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (views.isNotEmpty()) Text(views, color = Color.White, style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        WatchedBar(model, Modifier.align(Alignment.BottomCenter))
    }
}

/** A Short is a vertical picture, 9:16. */
const val SHORT_ASPECT = 9f / 16f

/** What TalkBack says for a card: the action with the title, then the channel, the meta line and the length. */
@Composable
private fun spokenCard(model: VideoCardModel): String {
    val duration = when {
        model.live -> stringResource(R.string.live_now)
        model.upcoming -> stringResource(R.string.upcoming)
        else -> model.duration
    }
    return (listOf(stringResource(R.string.open_video, model.title)) + listOfNotNull(model.channel.takeIf { it.isNotBlank() }, metaLine(model).replace('\u00A0', ' ').takeIf { it.isNotBlank() }, duration)).joinToString(", ")
}

/**
 * The row: the thumbnail, the words, the menu. Not the stock list item: its margins around the leading and trailing
 * slots left the words so narrow on a phone that the views and the date never fitted one line.
 */
@Composable
fun VideoListItem(model: VideoCardModel, actions: VideoActions, modifier: Modifier = Modifier) {
    val branding = rememberBranding(model.videoId)
    val title = branding?.title ?: model.title
    val open = spokenCard(model)
    var menu by rememberSaveable { mutableStateOf(false) }
    if (menu) VideoOptionsSheet(model, actions, onDismiss = { menu = false })
    Row(
        modifier = modifier.fillMaxWidth()
            .combinedClickable(role = androidx.compose.ui.semantics.Role.Button, onClick = { actions.onOpen(model.videoId) }, onLongClick = { menu = true }, onLongClickLabel = stringResource(R.string.more_options))
            .semantics { contentDescription = open }
            .padding(start = 16.dp, top = 8.dp, bottom = 8.dp),
    ) {
        Box(Modifier.width(144.dp)) {
            Thumbnail(branding?.thumbnailUrl ?: model.thumbnailUrl, Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(MaterialTheme.shapes.small))
            DurationBadge(model, Modifier.align(Alignment.BottomEnd))
            WatchedBar(model, Modifier.align(Alignment.BottomCenter))
        }
        Column(Modifier.weight(1f).padding(start = 12.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
            val small = MaterialTheme.typography.bodySmall
            val muted = MaterialTheme.colorScheme.onSurfaceVariant
            if (model.channel.isNotBlank()) Text(model.channel, style = small, color = muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val meta = metaLine(model)
            if (meta.isNotEmpty()) Text(meta, style = small, color = muted, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        VideoOverflowMenu(model, actions)
    }
}

/** A channel search result: picture, name, subscriber count. */
@Composable
fun ChannelListItem(name: String, avatarUrl: String?, subscribers: Long, onClick: () -> Unit, modifier: Modifier = Modifier, handle: String? = null) {
    ListItem(
        modifier = modifier.clickable(onClick = onClick),
        leadingContent = { Avatar(avatarUrl, 56.dp) },
        headlineContent = { Text(name, maxLines = 2, overflow = TextOverflow.Ellipsis) },
        supportingContent = {
            val parts = listOfNotNull(handle, subscribers.takeIf { it > 0 }?.let { stringResource(R.string.subscribers_count, compactCount(it)) })
            if (parts.isNotEmpty()) Text(parts.joinToString(" · "), maxLines = 2, overflow = TextOverflow.Ellipsis)
        },
    )
}

/** A playlist result or tab item: cover, title, owner and size. */
@Composable
fun PlaylistListItem(model: PlaylistRowModel, onClick: () -> Unit, modifier: Modifier = Modifier, trailing: (@Composable () -> Unit)? = null) {
    ListItem(
        modifier = modifier.clickable(onClick = onClick),
        leadingContent = {
            Box(Modifier.width(144.dp)) {
                Thumbnail(model.thumbnailUrl, Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(MaterialTheme.shapes.small))
                Surface(
                    modifier = Modifier.align(Alignment.BottomEnd).padding(6.dp),
                    shape = MaterialTheme.shapes.extraSmall,
                    color = MaterialTheme.colorScheme.scrim.copy(alpha = 0.8f),
                    contentColor = Color.White,
                ) {
                    Row(Modifier.padding(horizontal = 6.dp, vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Filled.PlaylistPlay, contentDescription = null, modifier = Modifier.size(14.dp))
                        Text(model.videoCount.toString(), style = MaterialTheme.typography.labelSmall)
                    }
                }
            }
        },
        headlineContent = { Text(model.title, maxLines = 2, overflow = TextOverflow.Ellipsis) },
        supportingContent = {
            Column {
                if (model.author.isNotBlank()) Text(model.author, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(pluralStringResource(R.plurals.videos_count, model.videoCount, model.videoCount), maxLines = 1)
            }
        },
        trailingContent = trailing,
    )
}
