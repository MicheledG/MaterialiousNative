package it.micheledg.materialious.app.design

import android.content.Context
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.core.app.ApplicationProvider
import it.micheledg.materialious.app.data.AddProblem
import it.micheledg.materialious.app.data.FeedError
import it.micheledg.materialious.app.ui.AddServerScreen
import it.micheledg.materialious.app.ui.AvatarMenu
import it.micheledg.materialious.app.data.ChannelsState
import it.micheledg.materialious.app.data.SeenUploads
import it.micheledg.materialious.app.ui.ChannelListOrder
import it.micheledg.materialious.feed.ChannelOrderMode
import it.micheledg.materialious.app.ui.SubscriptionsMode
import it.micheledg.materialious.app.ui.SubscriptionsScreen
import it.micheledg.materialious.app.ui.ShortsScreen
import it.micheledg.materialious.app.ui.toItem
import androidx.compose.foundation.background
import androidx.compose.ui.Modifier
import it.micheledg.materialious.app.ui.PinScreen
import it.micheledg.materialious.app.ui.ProfilePickerScreen
import it.micheledg.materialious.app.ui.SignInScreen
import it.micheledg.materialious.app.data.AddState
import it.micheledg.materialious.app.data.PasswordProblem
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.unit.dp
import it.micheledg.materialious.app.ui.RemoteControls
import it.micheledg.materialious.network.RemoteCaptionTrack
import it.micheledg.materialious.network.RemoteQueueItem
import it.micheledg.materialious.network.RemoteState
import it.micheledg.materialious.app.ui.ShellActions
import it.micheledg.materialious.app.ui.Tab
import it.micheledg.materialious.app.ui.TabScreen
import it.micheledg.materialious.app.ui.TabSuite
import org.junit.Before
import org.junit.Rule
import org.junit.Test

/** Every screen of M1 in every variant; the two subclasses give it a phone and a tablet. */
abstract class ShotSuite(private val device: String) {
    @get:Rule val compose = createComposeRule()

    @Before fun images() = Samples.fakeImages(ApplicationProvider.getApplicationContext<Context>())

    private fun shot(name: String, screen: Boolean = false, content: @androidx.compose.runtime.Composable () -> Unit) =
        compose.designShot(device, "m1", name, screen = screen, content = content)

    @Test fun picker() = shot("picker") { ProfilePickerScreen(Samples.profiles, {}, {}) }

    @Test fun addServer() = shot("add-server") { AddServerScreen(busy = false, problem = null, first = true, onConnect = {}, onCancel = {}) }

    @Test fun addServerProblem() = shot("add-server-problem") { AddServerScreen(busy = false, problem = AddProblem.NoSignIn, first = false, onConnect = {}, onCancel = {}, initial = "https://yt.example.org") }

    private val server = "https://yt.example.org"
    @androidx.compose.runtime.Composable private fun signIn(state: AddState) = SignInScreen(state, {}, {}, {}, { _, _ -> }, {})

    @Test fun signInCode() = shot("sign-in-code") { signIn(AddState.Code(server, "K7M2Q9XA", 0, canUsePassword = true)) }

    @Test fun signInPassword() = shot("sign-in-password") { signIn(AddState.Password(server, canUseCode = true)) }

    @Test fun signInPasswordBusy() = shot("sign-in-password-busy") { signIn(AddState.Password(server, busy = true, canUseCode = true)) }

    @Test fun signInPasswordWrong() = shot("sign-in-password-wrong") { signIn(AddState.Password(server, problem = PasswordProblem.Wrong, canUseCode = true)) }

    @Test fun signInTwoFactor() = shot("sign-in-two-factor") { signIn(AddState.Password(server, needsTwoFactor = true, canUseCode = true)) }

    @Test fun pin() = shot("pin") { PinScreen(Samples.tablet, "Wrong PIN, 2 tries left", {}, {}) }

    @Test fun feed() = shot("feed") {
        TabSuite(Tab.Home, onSelect = {}) {
            TabScreen(Tab.Home, Samples.alice, Samples.profiles, Samples.settings, Samples.feed, ShellActions())
        }
    }

    @Test fun feedEmpty() = shot("feed-empty") {
        TabSuite(Tab.Home, onSelect = {}) {
            TabScreen(Tab.Home, Samples.alice, Samples.profiles, it.micheledg.materialious.network.SyncedSettings(), it.micheledg.materialious.app.data.FeedState(endReached = true), ShellActions())
        }
    }

    @Test fun avatarMenu() = shot("avatar-menu", screen = true) {
        TabSuite(Tab.Home, onSelect = {}) {
            TabScreen(Tab.Home, Samples.alice, Samples.profiles, Samples.settings, Samples.feed, ShellActions(), menuExpanded = true)
        }
    }

    @Test fun remote() = shot("remote") {
        androidx.compose.foundation.layout.Column(androidx.compose.ui.Modifier.padding(16.dp)) {
            RemoteControls(
                RemoteState(
                    videoId = "aaaaaaaaaaa", title = "La fisica quantistica spiegata ai box", author = "Officina Digitale", status = "paused",
                    position = 312.0, duration = 1160.0, volume = 0.6, speed = 1.0,
                    captionTracks = listOf(RemoteCaptionTrack("0", "Italiano")), activeCaption = "0",
                    queue = listOf(RemoteQueueItem("bbbbbbbbbbb", "Il lievito madre, un anno dopo")),
                ),
                stateAt = System.currentTimeMillis(), send = {},
            )
        }
    }

    @Test fun you() = shot("you") {
        TabSuite(Tab.You, onSelect = {}) {
            TabScreen(Tab.You, Samples.alice, Samples.profiles, Samples.settings, Samples.feed, ShellActions())
        }
    }

    private val channelsState = ChannelsState(Samples.channels)

    private val subsFeed = Samples.feed.copy(videos = Samples.feed.videos.mapIndexed { i, v -> v.copy(published = Samples.NOW - i * 3_600L) })

    private val shotOrder = ChannelListOrder(nowSeconds = Samples.NOW)

    @Test fun subscriptions() = shot("subscriptions") {
        TabSuite(Tab.Subscriptions, onSelect = {}) {
            TabScreen(Tab.Subscriptions, Samples.alice, Samples.profiles, Samples.settings, subsFeed, ShellActions(), channels = channelsState, seen = SeenUploads(baseline = Samples.NOW - 3 * 3_600L))
        }
    }

    @Test fun subscriptionsChannels() = shot("subscriptions-channels") {
        TabSuite(Tab.Subscriptions, onSelect = {}) {
            SubscriptionsScreen(channelsState, Samples.settings, "https://yt.example.org", Samples.feed, ShellActions(), initialMode = SubscriptionsMode.Channels, order = shotOrder)
        }
    }

    @Test fun subscriptionsChannelsPage() = shot("subscriptions-channels-page") {
        TabSuite(Tab.Subscriptions, onSelect = {}) {
            TabScreen(
                Tab.Subscriptions, Samples.alice, Samples.profiles, Samples.settings, Samples.feed, ShellActions(),
                channels = channelsState, initialSubscriptionsMode = SubscriptionsMode.Channels,
            )
        }
    }

    @Test fun feedLoading() = shot("feed-loading") {
        TabSuite(Tab.Home, onSelect = {}) {
            TabScreen(Tab.Home, Samples.alice, Samples.profiles, Samples.settings, it.micheledg.materialious.app.data.FeedState(loading = true), ShellActions())
        }
    }

    @Test fun subscriptionsOrderMenu() = shot("subscriptions-order-menu", screen = true) {
        TabSuite(Tab.Subscriptions, onSelect = {}) {
            SubscriptionsScreen(channelsState, Samples.settings, "https://yt.example.org", subsFeed, ShellActions(), initialMode = SubscriptionsMode.Channels, order = shotOrder, initialSortOpen = true)
        }
    }

    @Test fun subscriptionsNewActivity() = shot("subscriptions-new-activity") {
        TabSuite(Tab.Subscriptions, onSelect = {}) {
            SubscriptionsScreen(
                channelsState, Samples.settings, "https://yt.example.org", subsFeed, ShellActions(),
                seen = SeenUploads(baseline = Samples.NOW - 3 * 3_600L), order = ChannelListOrder(ChannelOrderMode.New, nowSeconds = Samples.NOW),
            )
        }
    }

    @Test fun subscriptionsNameOrder() = shot("subscriptions-a-z") {
        TabSuite(Tab.Subscriptions, onSelect = {}) {
            SubscriptionsScreen(channelsState, Samples.settings, "https://yt.example.org", subsFeed, ShellActions(), initialMode = SubscriptionsMode.Channels, order = ChannelListOrder(ChannelOrderMode.Name, nowSeconds = Samples.NOW))
        }
    }

    @Test fun subscriptionsSearch() = shot("subscriptions-search") {
        TabSuite(Tab.Subscriptions, onSelect = {}) {
            SubscriptionsScreen(channelsState, Samples.settings, "https://yt.example.org", Samples.feed, ShellActions(), initialMode = SubscriptionsMode.Channels, initialQuery = "o", order = shotOrder)
        }
    }

    @Test fun homeForYou() = shot("home-for-you") {
        TabSuite(Tab.Home, onSelect = {}) {
            TabScreen(
                Tab.Home, Samples.alice, Samples.profiles, Samples.settings, Samples.floodFeed, ShellActions(),
                home = Samples.homeSignals, now = Samples.NOW,
            )
        }
    }

    @Test fun shorts() = shot("shorts") {
        TabSuite(Tab.Shorts, onSelect = {}) {
            ShortsScreen(
                Samples.videos.map { v -> it.micheledg.materialious.ui.VideoCardModel.from(v.toItem(true), "https://yt.example.org") },
                it.micheledg.materialious.ui.VideoActions({}, {}, onAddToPlaylist = {}),
                onLoadMore = {},
                player = { _, m -> androidx.compose.foundation.layout.Box(m.then(Modifier.background(androidx.compose.ui.graphics.Color(0xFF305F9E)))) },
            )
        }
    }

    @Test fun shortsViewer() = shot("shorts-viewer") {
        val list = Samples.videos.map { v -> it.micheledg.materialious.ui.VideoCardModel.from(v.toItem(true), "https://yt.example.org") }
        it.micheledg.materialious.app.ui.ShortsViewer(
            it.micheledg.materialious.app.ui.ShortsList.Fixed(list), list[1].videoId, "https://yt.example.org",
            it.micheledg.materialious.ui.VideoActions({}, {}, onAddToPlaylist = {}), null, null, {},
            { _, m -> androidx.compose.foundation.layout.Box(m.then(Modifier.background(androidx.compose.ui.graphics.Color(0xFF305F9E)))) },
        )
    }

    @Test fun shortsEmpty() = shot("shorts-empty") {
        TabSuite(Tab.Shorts, onSelect = {}) { ShortsScreen(emptyList(), it.micheledg.materialious.ui.VideoActions({}, {}), {}, { _, _ -> }) }
    }

    @Test fun navigationWithoutShorts() = shot("tabs-no-shorts") {
        TabSuite(Tab.Home, onSelect = {}, hideShorts = true) {
            TabScreen(Tab.Home, Samples.alice, Samples.profiles, Samples.settings, Samples.feed, ShellActions())
        }
    }
}
