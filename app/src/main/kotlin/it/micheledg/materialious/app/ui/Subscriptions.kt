package it.micheledg.materialious.app.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.ListItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import it.micheledg.materialious.R
import it.micheledg.materialious.data.DataServices
import it.micheledg.materialious.data.Subscription
import it.micheledg.materialious.ui.ChannelAvatar
import it.micheledg.materialious.ui.Loading
import it.micheledg.materialious.ui.Placeholder
import it.micheledg.materialious.ui.Problem
import it.micheledg.materialious.ui.problemOf

private sealed interface Channels {
    data object Loading : Channels
    data class Loaded(val list: List<Subscription>) : Channels
    data class Failed(val error: Throwable) : Channels
}

/** The channels the profile follows, by name; a tap opens the channel. [avatars] are the pictures already known (channel id to address). */
@Composable
fun SubscriptionsScreen(
    services: DataServices,
    avatars: Map<String, String?>,
    onOpenChannel: (String) -> Unit,
    state: LazyListState = rememberLazyListState(),
) {
    var attempt by remember { mutableIntStateOf(0) }
    val channels by produceState<Channels>(Channels.Loading, services, attempt) {
        value = Channels.Loading
        value = try { Channels.Loaded(services.subscriptions.list()) } catch (e: kotlin.coroutines.cancellation.CancellationException) { throw e } catch (e: Exception) { Channels.Failed(e) }
    }
    when (val c = channels) {
        Channels.Loading -> Loading()
        is Channels.Failed -> Problem(problemOf(c.error), onRetry = { attempt++ })
        is Channels.Loaded -> ChannelList(c.list, avatars, onOpenChannel, state)
    }
}

/** The channels as rows: picture, name; a tap opens the channel. */
@Composable
fun ChannelList(channels: List<Subscription>, avatars: Map<String, String?>, onOpenChannel: (String) -> Unit, state: LazyListState = rememberLazyListState()) {
    if (channels.isEmpty()) { Placeholder(stringResource(R.string.subscriptions_empty)); return }
    LazyColumn(Modifier.fillMaxSize(), state = state) {
        items(channels, key = { it.authorId }) { ch ->
            ListItem(
                modifier = Modifier.clickable { onOpenChannel(ch.authorId) },
                leadingContent = { ChannelAvatar(avatars[ch.authorId], ch.author, 48.dp) },
                headlineContent = { Text(ch.author, maxLines = 2, overflow = TextOverflow.Ellipsis) },
            )
        }
    }
}
