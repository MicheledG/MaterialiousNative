package it.micheledg.materialious.player.ui

import androidx.compose.ui.graphics.asImageBitmap
import it.micheledg.materialious.player.PlayerQueue
import it.micheledg.materialious.player.QueueEntry
import android.os.Looper
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.click
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.github.takahirom.roborazzi.captureRoboImage
import it.micheledg.materialious.player.Phase
import it.micheledg.materialious.player.PlayerUiState
import it.micheledg.materialious.player.captions.CaptionEvent
import it.micheledg.materialious.player.captions.CaptionSegment
import it.micheledg.materialious.player.captions.CaptionTimeline
import it.micheledg.materialious.player.captions.CaptionTrackInfo
import it.micheledg.materialious.player.chapters.Chapter
import it.micheledg.materialious.player.chapters.Chapters
import it.micheledg.materialious.player.playback.PlayerFailure
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Renders of the player's screens, light, dark and at twice the font size. Recorded with `-Proborazzi.test.record=true`. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w400dp-h800dp-xxhdpi")
class PlayerShotsTest {
    @get:Rule
    val rule = createComposeRule()

    private val chapters = Chapters(
        listOf(
            Chapter(0, "Introduction example"), Chapter(67_000, "Series preview"), Chapter(162_000, "What are neurons?"),
            Chapter(215_000, "Introducing layers"), Chapter(331_000, "Why layers?"), Chapter(518_000, "Edge detection example"),
        ),
    )
    private val tracks = listOf(
        CaptionTrackInfo("https://t/?lang=en", "en", "English", false, true),
        CaptionTrackInfo("https://t/?lang=en&kind=asr", "en", "English (auto-generated)", true, true),
        CaptionTrackInfo("https://t/?lang=it", "it", "Italian", false, true),
    )
    private val ready = PlayerUiState(
        videoId = "v", phase = Phase.READY, title = "But what is a neural network?", durationMs = 1_120_000, chapters = chapters,
        heights = listOf(1080, 720, 480, 360), playingHeight = 720, captionTracks = tracks, captionsOn = true, activeCaption = tracks[1],
    )

    private enum class Look(val label: String, val dark: Boolean, val fontScale: Float) {
        LIGHT("light", false, 1f), DARK("dark", true, 1f), LARGE("large-font", false, 2f)
    }

    private fun shoot(name: String, look: Look, act: () -> Unit = {}, content: @Composable () -> Unit) {
        rule.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, look.fontScale)) {
                MaterialTheme(colorScheme = if (look.dark) darkColorScheme() else lightColorScheme()) {
                    Box(Modifier.background(MaterialTheme.colorScheme.background).width(400.dp)) { content() }
                }
            }
        }
        shadowOf(Looper.getMainLooper()).idle()
        rule.waitForIdle()
        act()
        shadowOf(Looper.getMainLooper()).idle()
        rule.waitForIdle()
        rule.onRoot().captureRoboImage("shots/${name}-${look.label}.png")
    }

    private fun controls(look: Look, name: String, state: PlayerUiState, captions: CaptionTimeline?, position: Long, player: TestPlayer = TestPlayer(durationMs = 1_120_000, positionMs = position, playing = true), controlsVisible: Boolean = true) {
        shoot(name, look) {
            PlayerContent(player, state, captions, PlayerActions(onFullscreen = {}, onPictureInPicture = {}, onBack = {}), modifier = Modifier.fillMaxWidth().height(225.dp), controlsInitiallyVisible = controlsVisible)
        }
    }

    private val asr = CaptionTimeline(
        listOf(
            CaptionEvent(4_280, 8_360, listOf("This", " is", " a", " three.", " It's", " sloppily", " written").mapIndexed { i, w -> CaptionSegment(4_280 + i * 500L, w) }),
            CaptionEvent(6_830, 6_840, listOf(CaptionSegment(6_830, "\n"))),
            CaptionEvent(6_840, 11_240, listOf("and", " rendered", " at", " an", " extremely", " low").mapIndexed { i, w -> CaptionSegment(6_840 + i * 400L, w) }),
        ),
    )

    @Test fun controlsLight() = controls(Look.LIGHT, "controls", ready, null, 75_000)
    @Test fun controlsDark() = controls(Look.DARK, "controls", ready, null, 75_000)
    @Test fun controlsLargeFont() = controls(Look.LARGE, "controls", ready, null, 75_000)

    private fun live(look: Look, name: String, position: Long) = controls(look, name, ready.copy(isLive = true, chapters = Chapters(emptyList()), captionTracks = emptyList(), captionsOn = false, activeCaption = null), null, position, TestPlayer(durationMs = 1_120_000, positionMs = position, playing = true, liveEdgeMs = 1_100_000))
    @Test fun liveEdgeLight() = live(Look.LIGHT, "live-edge", 1_100_000)
    @Test fun liveEdgeLarge() = live(Look.LARGE, "live-edge", 1_100_000)
    @Test fun liveBehindDark() = live(Look.DARK, "live-behind", 600_000)
    @Test fun liveBehindLarge() = live(Look.LARGE, "live-behind", 600_000)

    private val withSegments = ready.copy(
        segments = listOf(
            it.micheledg.materialious.player.playback.SponsorSegment("a", "intro", 0, 30_000),
            it.micheledg.materialious.player.playback.SponsorSegment("b", "sponsor", 300_000, 360_000),
            it.micheledg.materialious.player.playback.SponsorSegment("c", "selfpromo", 700_000, 730_000),
            it.micheledg.materialious.player.playback.SponsorSegment("d", "outro", 1_060_000, 1_120_000),
        ),
    )
    @Test fun segmentsLight() = controls(Look.LIGHT, "segments", withSegments, null, 75_000)
    @Test fun segmentsDark() = controls(Look.DARK, "segments", withSegments, null, 75_000)

    @Test fun captionsLight() = controls(Look.LIGHT, "captions", ready, asr, 8_900, TestPlayer(durationMs = 1_120_000, positionMs = 8_900, playing = false), controlsVisible = false)
    @Test fun captionsDark() = controls(Look.DARK, "captions", ready, asr, 8_900, TestPlayer(durationMs = 1_120_000, positionMs = 8_900, playing = false), controlsVisible = false)
    @Test fun captionsLargeFont() = controls(Look.LARGE, "captions", ready, asr, 8_900, TestPlayer(durationMs = 1_120_000, positionMs = 8_900, playing = false), controlsVisible = false)

    @Test fun chapterSheetLight() = shoot("chapter-sheet", Look.LIGHT) { Surface(color = MaterialTheme.colorScheme.surfaceContainerLow) { ChapterSheetContent(chapters, 230_000, onSelect = {}) } }
    @Test fun chapterSheetDark() = shoot("chapter-sheet", Look.DARK) { Surface(color = MaterialTheme.colorScheme.surfaceContainerLow) { ChapterSheetContent(chapters, 230_000, onSelect = {}) } }
    @Test fun chapterSheetLargeFont() = shoot("chapter-sheet", Look.LARGE) { Surface(color = MaterialTheme.colorScheme.surfaceContainerLow) { ChapterSheetContent(chapters, 230_000, onSelect = {}) } }

    /** A frame per chapter: a flat colour that tells the chapters apart. */
    private val chapterFrames = it.micheledg.materialious.player.playback.FrameSource { at ->
        val bitmap = android.graphics.Bitmap.createBitmap(160, 90, android.graphics.Bitmap.Config.ARGB_8888)
        bitmap.eraseColor(android.graphics.Color.HSVToColor(floatArrayOf((at / 1000f) % 360f, 0.5f, 0.8f)))
        bitmap.asImageBitmap()
    }
    @Test fun chapterSheetFramesLight() = shoot("chapter-sheet-frames", Look.LIGHT) { Surface(color = MaterialTheme.colorScheme.surfaceContainerLow) { ChapterSheetContent(chapters, 230_000, {}, chapterFrames) } }
    @Test fun chapterSheetFramesDark() = shoot("chapter-sheet-frames", Look.DARK) { Surface(color = MaterialTheme.colorScheme.surfaceContainerLow) { ChapterSheetContent(chapters, 230_000, {}, chapterFrames) } }
    @Test fun chapterSheetFramesLargeFont() = shoot("chapter-sheet-frames", Look.LARGE) { Surface(color = MaterialTheme.colorScheme.surfaceContainerLow) { ChapterSheetContent(chapters, 230_000, {}, chapterFrames) } }

    private fun settings(look: Look, page: Int, name: String, sleep: it.micheledg.materialious.player.playback.Sleep = it.micheledg.materialious.player.playback.Sleep.Off) = shoot(name, look) {
        Surface(color = MaterialTheme.colorScheme.surfaceContainerLow) {
            SettingsSheetContent(ready, 1f, {}, {}, {}, {}, {}, initialPage = page, sleep = sleep, onSleep = {})
        }
    }

    @Test fun settingsLight() = settings(Look.LIGHT, 0, "settings-sheet")
    @Test fun settingsDark() = settings(Look.DARK, 0, "settings-sheet")
    @Test fun settingsLargeFont() = settings(Look.LARGE, 0, "settings-sheet")
    @Test fun sleepLight() = settings(Look.LIGHT, 4, "sleep-sheet", it.micheledg.materialious.player.playback.Sleep.After(15))
    @Test fun sleepDark() = settings(Look.DARK, 4, "sleep-sheet", it.micheledg.materialious.player.playback.Sleep.After(15))
    @Test fun sleepLargeFont() = settings(Look.LARGE, 4, "sleep-sheet", it.micheledg.materialious.player.playback.Sleep.EndOfVideo)
    private val queue = PlayerQueue(
        "Road trip 2026",
        listOf("Packing the van", "Crossing the Brenner pass", "Lake Garda at dawn", "Campsite tour", "The long way home").map { QueueEntry("v", it, "Slow Trails") },
        2, {}, onShuffle = {}, onRepeat = {},
    )
    private val queueOn = PlayerQueue(
        "Road trip 2026",
        listOf("Packing the van", "Crossing the Brenner pass", "Lake Garda at dawn", "Campsite tour", "The long way home").map { QueueEntry("v", it, "Slow Trails") },
        2, {}, shuffle = true, repeat = it.micheledg.materialious.player.QueueRepeat.One, onShuffle = {}, onRepeat = {},
    )
    private val queueByHand = PlayerQueue(
        "", listOf(QueueEntry("v", "Lake Garda at dawn", "Slow Trails")), 0, {}, previousIndex = null, nextIndex = null,
        upNext = listOf("Campsite tour", "The long way home", "Packing the van").map { QueueEntry("v", it, "Slow Trails") },
    )
    private val queueMixed = PlayerQueue(
        "Road trip 2026", queue.entries, 2, {}, upNext = listOf("Campsite tour", "The long way home").map { QueueEntry("v", it, "Slow Trails") },
    )
    private fun queueSheetHand(look: Look) = shoot("queue-sheet-hand", look) { Surface(color = MaterialTheme.colorScheme.surfaceContainerLow) { QueueSheetContent(queueByHand) {} } }
    private fun queueSheetMixed(look: Look) = shoot("queue-sheet-mixed", look) { Surface(color = MaterialTheme.colorScheme.surfaceContainerLow) { QueueSheetContent(queueMixed) {} } }
    @Test fun queueSheetHandLight() = queueSheetHand(Look.LIGHT)
    @Test fun queueSheetHandDark() = queueSheetHand(Look.DARK)
    @Test fun queueSheetHandLarge() = queueSheetHand(Look.LARGE)
    @Test fun queueSheetMixedLight() = queueSheetMixed(Look.LIGHT)
    @Test fun queueSheetMixedLarge() = queueSheetMixed(Look.LARGE)
    private fun queueControls(look: Look) = shoot("queue-controls", look) {
        PlayerContent(TestPlayer(durationMs = 1_120_000, positionMs = 75_000, playing = true), ready, null, PlayerActions(onFullscreen = {}, onPictureInPicture = {}, onBack = {}, onAutoplay = {}), modifier = Modifier.fillMaxWidth().height(225.dp), queue = queue, autoplay = true)
    }
    @Test fun queueControlsLight() = queueControls(Look.LIGHT)
    @Test fun queueControlsDark() = queueControls(Look.DARK)
    @Test fun queueControlsLarge() = queueControls(Look.LARGE)
    private fun fullscreenControls(look: Look, name: String, locked: Boolean) = shoot(
        name, look,
        act = {
            if (locked) {
                rule.onNodeWithTag("lock-screen").performClick()
                rule.mainClock.advanceTimeBy(600)
                rule.onNodeWithContentDescription("Video player").performTouchInput { click(center) }
                rule.mainClock.advanceTimeBy(300)
            }
        },
    ) {
        PlayerContent(TestPlayer(durationMs = 1_120_000, positionMs = 75_000, playing = false), ready, null, PlayerActions(onFullscreen = {}, onPictureInPicture = {}, onBack = {}), modifier = Modifier.fillMaxWidth().height(225.dp), fullscreen = true)
    }
    @Test fun fullscreenControlsLight() = fullscreenControls(Look.LIGHT, "fullscreen-controls", false)
    @Test fun fullscreenControlsLarge() = fullscreenControls(Look.LARGE, "fullscreen-controls", false)
    @Test fun lockedLight() = fullscreenControls(Look.LIGHT, "locked", true)
    @Test fun lockedDark() = fullscreenControls(Look.DARK, "locked", true)
    private fun upNextCard(look: Look) = shoot("up-next-card", look) {
        PlayerContent(
            TestPlayer(durationMs = 1_120_000, positionMs = 1_120_000, ended = true, playing = false), ready, null, PlayerActions(),
            modifier = Modifier.fillMaxWidth().height(225.dp), controlsInitiallyVisible = false, upNext = true,
            nextUp = QueueEntry("n", "Why the tide table lies: harbour hydrology explained", "Coastal Lab"),
        )
    }
    @Test fun upNextCardLight() = upNextCard(Look.LIGHT)
    @Test fun upNextCardDark() = upNextCard(Look.DARK)
    @Test fun upNextCardLarge() = upNextCard(Look.LARGE)
    private fun endScreen(look: Look) = shoot("end-screen", look) {
        PlayerContent(
            TestPlayer(durationMs = 1_120_000, positionMs = 1_120_000, ended = true, playing = false), ready, null, PlayerActions(),
            modifier = Modifier.fillMaxWidth().height(225.dp), controlsInitiallyVisible = false,
            endSuggestions = it.micheledg.materialious.player.EndSuggestions(
                listOf(
                    it.micheledg.materialious.player.EndSuggestion("a", "Why the tide table lies: harbour hydrology explained", "Coastal Lab", null),
                    it.micheledg.materialious.player.EndSuggestion("b", "Moon phases", "Sky", null),
                    it.micheledg.materialious.player.EndSuggestion("c", "Building a sea wall in one weekend", "Slow Trails", null),
                    it.micheledg.materialious.player.EndSuggestion("d", "Lake Garda at dawn", "Slow Trails", null),
                ),
                onOpen = {},
                thumbnail = { _, m -> Box(m.background(androidx.compose.ui.graphics.Color(0xFF5B7A8C))) },
            ),
        )
    }
    @Test fun endScreenLight() = endScreen(Look.LIGHT)
    @Test fun endScreenDark() = endScreen(Look.DARK)
    @Test fun endScreenLarge() = endScreen(Look.LARGE)
    private fun settingsSheet(look: Look) = shoot("settings-loop", look) {
        Surface(color = MaterialTheme.colorScheme.surfaceContainerLow) {
            SettingsSheetContent(ready, 1f, {}, {}, {}, {}, {}, onShareAtTime = {}, onSleep = {}, onPlayOnTv = {}, loop = true, onLoop = {})
        }
    }
    @Test fun settingsSheetLight() = settingsSheet(Look.LIGHT)
    @Test fun settingsSheetDark() = settingsSheet(Look.DARK)
    @Test fun settingsSheetLarge() = settingsSheet(Look.LARGE)
    private fun queueSheet(look: Look) = shoot("queue-sheet", look) { Surface(color = MaterialTheme.colorScheme.surfaceContainerLow) { QueueSheetContent(queue) {} } }
    private fun queueSheetOn(look: Look) = shoot("queue-sheet-on", look) { Surface(color = MaterialTheme.colorScheme.surfaceContainerLow) { QueueSheetContent(queueOn) {} } }
    @Test fun queueSheetOnLight() = queueSheetOn(Look.LIGHT)
    @Test fun queueSheetOnDark() = queueSheetOn(Look.DARK)
    @Test fun queueSheetOnLarge() = queueSheetOn(Look.LARGE)

    // The toast over the page after a video resumed from the history.
    private fun resumed(look: Look) = shoot("resumed-cue", look) {
        val snackbar = androidx.compose.material3.SnackbarHostState()
        Box(Modifier.fillMaxWidth().height(225.dp)) {
            PlayerContent(TestPlayer(durationMs = 1_120_000, positionMs = 201_000, playing = true), ready, null, PlayerActions(onFullscreen = {}, onPictureInPicture = {}, onBack = {}), modifier = Modifier.fillMaxSize(), controlsInitiallyVisible = false)
            ResumedCue(snackbar, "v", 201_000)
            androidx.compose.material3.SnackbarHost(snackbar, Modifier.align(androidx.compose.ui.Alignment.BottomCenter))
        }
    }
    @Test fun resumedCueLight() = resumed(Look.LIGHT)
    @Test fun resumedCueDark() = resumed(Look.DARK)
    @Test fun resumedCueLarge() = resumed(Look.LARGE)
    @Test fun queueSheetLight() = queueSheet(Look.LIGHT)
    @Test fun queueSheetDark() = queueSheet(Look.DARK)
    @Test fun queueSheetLarge() = queueSheet(Look.LARGE)
    @Test fun qualityLight() = settings(Look.LIGHT, 1, "quality-sheet")

    @Test fun errorLight() = controls(Look.LIGHT, "error", PlayerUiState(videoId = "v", phase = Phase.FAILED, failure = PlayerFailure(PlayerFailure.Kind.BOT_CHECK, "Sign in to confirm you're not a bot", userReason = "Sign in to confirm you're not a bot")), null, 0)
    @Test fun errorDark() = controls(Look.DARK, "error", PlayerUiState(videoId = "v", phase = Phase.FAILED, failure = PlayerFailure(PlayerFailure.Kind.BOT_CHECK, "Sign in to confirm you're not a bot", userReason = "Sign in to confirm you're not a bot")), null, 0)
    @Test fun errorLargeFont() = controls(Look.LARGE, "error", PlayerUiState(videoId = "v", phase = Phase.FAILED, failure = PlayerFailure(PlayerFailure.Kind.UNAVAILABLE, "Video unavailable", userReason = "Video unavailable")), null, 0)
    private fun upcoming(look: Look) = controls(look, "upcoming", PlayerUiState(videoId = "v", phase = Phase.FAILED, failure = PlayerFailure.fromPlayability("LIVE_STREAM_OFFLINE", "This live event will begin in 2 hours.")), null, 0)
    @Test fun upcomingLight() = upcoming(Look.LIGHT)
    @Test fun upcomingDark() = upcoming(Look.DARK)
    @Test fun upcomingLarge() = upcoming(Look.LARGE)

    // The player's two layouts: portrait with the watch details under the video, and full screen in landscape.
    private fun layout(look: Look, name: String, landscape: Boolean) {
        org.robolectric.RuntimeEnvironment.setQualifiers(if (landscape) "w915dp-h412dp-xxhdpi" else "w400dp-h800dp-xxhdpi")
        rule.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, look.fontScale)) {
                MaterialTheme(colorScheme = if (look.dark) darkColorScheme() else lightColorScheme()) {
                    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                        PlayerLayout(fullscreen = landscape, inPictureInPicture = false, below = {
                            androidx.compose.foundation.layout.Column(Modifier.padding(16.dp), verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp)) {
                                androidx.compose.material3.Text("But what is a neural network?", style = MaterialTheme.typography.titleMedium)
                                androidx.compose.material3.Text("3Blue1Brown · 18:40", style = MaterialTheme.typography.bodyMedium)
                            }
                        }) { m ->
                            PlayerContent(TestPlayer(durationMs = 1_120_000, positionMs = 75_000, playing = true), ready, null, PlayerActions(onFullscreen = {}, onPictureInPicture = {}, onBack = {}), modifier = m, fullscreen = landscape)
                        }
                    }
                }
            }
        }
        shadowOf(Looper.getMainLooper()).idle()
        rule.waitForIdle()
        rule.onRoot().captureRoboImage("shots/${name}-${look.label}.png")
    }

    @Test fun portraitLight() = layout(Look.LIGHT, "layout-portrait", false)
    @Test fun portraitDark() = layout(Look.DARK, "layout-portrait", false)
    @Test fun portraitLargeFont() = layout(Look.LARGE, "layout-portrait", false)
    @Test fun landscapeLight() = layout(Look.LIGHT, "layout-landscape", true)
    @Test fun landscapeDark() = layout(Look.DARK, "layout-landscape", true)
    @Test fun landscapeLargeFont() = layout(Look.LARGE, "layout-landscape", true)
}
