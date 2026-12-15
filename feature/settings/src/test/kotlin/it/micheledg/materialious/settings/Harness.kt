package it.micheledg.materialious.settings

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Alignment
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp

val alice = ProfileRow("p1", "Alice", "alice", hasPin = false, initial = "A")
val bob = ProfileRow("p2", "Bob", "bob", hasPin = true, initial = "B")

val aboutInfo = AboutInfo(
    versionName = "0.4.0", versionCode = 4, debug = false, androidRelease = "16", sdk = 36, device = "Google Pixel 9",
    locale = "en-US", fontScale = 1f, serverHost = "yt.example.org", serverVersion = null, syncedKeys = listOf("darkMode", "captionRules"),
)

class Calls {
    val states = mutableListOf<SettingsState>()
    val log = mutableListOf<String>()
    /** What signing out the other devices answers: how many ended, or null for a failure. */
    var others: Int? = 2
}

@Composable
fun TestAvatar(row: ProfileRow, size: Dp) {
    Surface(shape = CircleShape, color = MaterialTheme.colorScheme.primaryContainer, modifier = Modifier.size(size)) {
        Box(contentAlignment = Alignment.Center) { Text(row.initial) }
    }
}

/** The settings route with its state held here, the way the app holds it in the profile's stores. */
@Composable
fun SettingsHarness(
    calls: Calls = Calls(),
    initial: SettingsState = SettingsState(),
    page: SettingsPage = SettingsPage.Home,
    profile: ProfileRow = alice,
    content: ContentActions = ContentActions(),
    homeFeed: HomeFeedState = HomeFeedState(),
    homeFeedActions: HomeFeedActions = HomeFeedActions(),
) {
    var state by remember { mutableStateOf(initial) }
    SettingsRoute(
        content = content,
        homeFeed = homeFeed,
        homeFeedActions = homeFeedActions,
        state = state,
        onChange = { state = it; calls.states += it },
        profile = profile,
        profiles = listOf(alice, bob),
        account = AccountActions(
            onSwitch = { calls.log += "switch:$it" }, onAdd = { calls.log += "add" }, onSignOut = { calls.log += "signout" },
            onSetPin = { calls.log += "pin:$it" }, onClearPin = { calls.log += "clearpin" },
            onSignOutOthers = { calls.log += "others"; calls.others },
        ),
        about = aboutInfo,
        onBack = { calls.log += "back" },
        avatar = { row, size -> TestAvatar(row, size) },
        initialPage = page,
    )
}
