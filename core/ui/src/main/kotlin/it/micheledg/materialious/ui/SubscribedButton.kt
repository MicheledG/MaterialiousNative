package it.micheledg.materialious.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.NotificationsOff
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp

/** How much of a subscribed channel the viewer wants. There is no notification backend: it steers Home only. */
enum class Bell { All, Personalized, None }

/** Reads and sets the [Bell] of a channel; absent (null) where nothing stores it, and the button asks to unsubscribe at once. */
class ChannelBell(val of: (channelId: String) -> Bell, val onSet: (channelId: String, Bell) -> Unit)

val LocalChannelBell = staticCompositionLocalOf<ChannelBell?> { null }

/** The Subscribed button: a menu with the bell choices and Unsubscribe, or just Unsubscribe when no bell is stored. */
@Composable
fun SubscribedButton(
    channelId: String,
    label: String,
    enabled: Boolean,
    onUnsubscribe: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val bells = LocalChannelBell.current
    if (bells == null) {
        FilledTonalButton(onClick = onUnsubscribe, enabled = enabled, modifier = modifier) { Text(label, maxLines = 1) }
        return
    }
    var open by remember { mutableStateOf(false) }
    val bell = bells.of(channelId)
    val bellText = stringResource(bell.label())
    // The menu opens at the box, so at the button and not at the row it is in.
    Box(modifier) {
        FilledTonalButton(onClick = { open = true }, enabled = enabled, modifier = Modifier.testTag("subscribed-button").semantics { stateDescription = bellText }) {
            Icon(bellIcon(bell), contentDescription = null, modifier = Modifier.padding(end = 8.dp).size(18.dp))
            Text(label, maxLines = 1)
            Icon(Icons.Filled.ArrowDropDown, contentDescription = null, modifier = Modifier.padding(start = 4.dp).size(18.dp))
        }
        DropdownMenu(expanded = open && !LocalPictureInPicture.current, onDismissRequest = { open = false }) {
            for (b in Bell.entries) {
                DropdownMenuItem(
                    text = { Text(stringResource(b.label())) },
                    leadingIcon = { Icon(bellIcon(b), contentDescription = null) },
                    trailingIcon = { if (b == bell) Icon(Icons.Filled.Check, contentDescription = null) },
                    onClick = { open = false; bells.onSet(channelId, b) },
                    modifier = Modifier.testTag("bell-${b.name}").semantics { selected = b == bell; role = Role.RadioButton },
                )
            }
            HorizontalDivider()
            DropdownMenuItem(text = { Text(stringResource(R.string.unsubscribe)) }, onClick = { open = false; onUnsubscribe() }, modifier = Modifier.testTag("bell-unsubscribe"))
        }
    }
}

private fun bellIcon(b: Bell) = when (b) {
    Bell.All -> Icons.Filled.NotificationsActive
    Bell.Personalized -> Icons.Filled.Notifications
    Bell.None -> Icons.Filled.NotificationsOff
}

private fun Bell.label() = when (this) {
    Bell.All -> R.string.bell_all
    Bell.Personalized -> R.string.bell_personalized
    Bell.None -> R.string.bell_none
}
