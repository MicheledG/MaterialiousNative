# Native player: parity with the official YouTube Android app

Scope: `android-native/feature/player` and `app/.../ui/Watch.kt`. Reference is the YouTube app on a phone as of late 2026, from the maintainers' knowledge of it; the "ours" column was read from the code and checked on the emulator where noted.

Status: **same** (matches), **differs** (exists, behaves differently), **missing**, **n/a** (YouTube does not do it, so we do not either), **won't** (decided against).

## Audit (first pass, before any fix)

| # | Behaviour in the YouTube app | Ours | Status |
|---|---|---|---|
| 1 | Portrait: 16:9 box on top; 4:3 is pillarboxed inside it; vertical videos get a taller box (about 4:5) | Always 16:9 box | differs |
| 2 | Fullscreen fits the video (letterbox for 4:3, 21:9, vertical), never stretched | Fit through `resizeWithContentScale` | same |
| 3 | Fullscreen pinch-out snaps to "fill" (crop), pinch-in back to original; a brief chip says "Zoomed to fill" / "Original" | Snaps, no chip, applies in portrait too | differs |
| 4 | Pinch-out in portrait enters fullscreen | Nothing | missing |
| 5 | Vertical video: fullscreen button keeps portrait and hides the chrome instead of rotating to a tiny landscape picture | Forces landscape | differs |
| 6 | Double tap left/right: 10 s seek with a half-screen ripple and "10 seconds" label; more taps within about a second add up (20, 30, ...) | Seeks 10 s, small badge "+10 s", no accumulation, no ripple | differs |
| 7 | Swipe up enters, swipe down leaves fullscreen | same | `PlayerControlsTest`; seen on the emulator: swipe up from the video area enters fullscreen, swipe down leaves it. A swipe that starts on the seek bar scrubs instead, as in the YouTube app |
| 8 | Swipe down or back minimises to a mini player, following the finger and settling by position and velocity | same | `PlayerSheetTest`, `PlayerSheetStateTest`, `SheetDragOnDeviceTest`; see 33 |
| 9 | Auto-rotate with the sensor into fullscreen, back to portrait when upright | `FullscreenPolicy` + sensor listener | same |
| 10 | Controls hide after about 3 s while playing; tap toggles; stay while paused or a sheet is open | 3.5 s, tap toggles, same rules; hard cut, no fade | differs (fade) |
| 11 | Seek bar scrub shows the time (and chapter title) over the thumb, big in fullscreen | Slider only; time text shows the old position until release | missing |
| 12 | Chapter markers on the seek bar | Gaps drawn in the track | same |
| 13 | Thin progress line stays at the bottom when the controls hide | Nothing | missing |
| 14 | Mini player | same | the same sheet at its lower anchor: video thumbnail, title, channel, play/pause, close; tap or drag up expands, sideways swipe or close stops. Roborazzi `sheet-bar-playing`, `sheet-bar-paused`; emulator screenshots |
| 15 | Picture in picture on home, aspect of the video | On home, fixed 16:9 | differs (aspect) |
| 16 | Background audio, media notification, lock screen controls | `PlaybackService` + MediaSession | same |
| 17 | Notification shows title, channel and thumbnail | Title only | differs |
| 18 | Settings, quality, captions, speed in a bottom sheet | `SettingsSheet` | same |
| 19 | Long press plays at 2x until release, chip shows the speed | 2x, chip "2x" | same |
| 20 | End of video: "Up next" with a 5 s countdown ring and Cancel when autoplay is on | Opens the next video at once | differs |
| 21 | Resume position from history | `resumeMillis` | same |
| 22 | Volume and brightness swipes | none | n/a (keep it that way) |
| 23 | Screen stays on while playing | Nothing sets it; the screen times out during long playback | missing |
| 24 | Audio focus and ducking | Media3 `handleAudioFocus = true` | same |
| 25 | Headphones unplugged pauses | `setHandleAudioBecomingNoisy(true)` | same |
| 26 | Centre buttons: previous, play/pause, next | Previous chapter, back 10, play, forward 10, next chapter | differs (kept: accessible seek alternatives) |
| 27 | Labels and descriptions localised | English hard-coded in `PlayerContent` | differs |
| 28 | Buffering spinner replaces the play button, no overlap | same | `Controls`; emulator, and in the mini player bar |

## Status after the work (2026-12-11)

| # | Item | Status | Evidence |
|---|---|---|---|
| 1 | Inline box per shape (16:9, 4:3 pillarboxed, 21:9, vertical 4:5) | same | `inlineAspect`, `VideoFrameTest`, Roborazzi `parity-portrait-*` |
| 2 | Fullscreen fit | same | `parity-fullscreen-*-fit` |
| 3 | Pinch snaps to fill / original with chip, fullscreen only, not offered when the shape already covers the screen | same | `ZoomPolicy`, `PlayerControlsTest`, `parity-fullscreen-*-fill`, instrumentation test `PinchOnDeviceTest` passed on the emulator |
| 4 | Pinch out in portrait enters fullscreen | same | `PlayerControlsTest` |
| 5 | Vertical video fullscreen stays upright | same | `FullscreenPolicyTest` (`VERTICAL_VIDEO`); not seen on a device |
| 6 | Double tap, ripple, accumulating 10/20/30 s | same | `SeekAccumulatorTest`, `PlayerControlsTest`; adb cannot time a double tap, so not seen on a device |
| 7 | Swipe up enters, swipe down leaves fullscreen | same | `PlayerControlsTest`; seen on the emulator: swipe up from the video area enters fullscreen, swipe down leaves it. A swipe that starts on the seek bar scrubs instead, as in the YouTube app |
| 8 | Swipe down or back minimises to a mini player, following the finger and settling by position and velocity | same | `PlayerSheetTest`, `PlayerSheetStateTest`, `SheetDragOnDeviceTest`; see 33 |
| 9 | Auto rotate with the sensor | same | unchanged |
| 10 | Controls fade, hide after 3.5 s | same | `AnimatedVisibility` |
| 11 | Scrub shows a frame, the time and the chapter over a round thumb that grows while held | same | `PlayerControlsTest`, Roborazzi `seek-preview`; see 36 |
| 12 | Chapter markers | same | unchanged |
| 13 | Thin progress line when controls hide | same | emulator screenshots |
| 14 | Mini player | same | the same sheet at its lower anchor: video thumbnail, title, channel, play/pause, close; tap or drag up expands, sideways swipe or close stops. Roborazzi `sheet-bar-playing`, `sheet-bar-paused`; emulator screenshots |
| 15 | PiP aspect from the video | same | `pipRatio` |
| 16 | Background audio, notification, lock screen | same | unchanged |
| 17 | Notification title, channel, thumbnail | same | `mediaMetadata`; the thumbnail comes from the Invidious instance |
| 18 | Settings sheet | same | unchanged |
| 19 | Long press 2x | same | unchanged |
| 20 | Up-next countdown with Cancel (autoplay on) | same | `PlayerControlsTest`, `PlaybackController.upNext` |
| 21 | Resume | same | unchanged |
| 22 | Volume and brightness swipes | n/a | not added |
| 23 | Keep screen on while playing | same | `KeepScreenOn` |
| 24, 25 | Audio focus, headphones unplug | same | unchanged |
| 26 | Centre buttons | differs, kept | back and forward 10 s stay as accessible alternatives |
| 27 | Localisation EN and IT | same | all player strings are resources |
| 28 | Buffering spinner replaces the play button, no overlap | same | `Controls`; emulator, and in the mini player bar |
| 29 | Times in the description and comments (1:23, 1:02:03) are links that seek the shared player | same | `findTimestamps`, `TimestampsTest`; `WatchRoute(onSeek)` wired in `ui/Watch.kt` to `PlaybackController.skipTo`; chapter sheet already seeks |
| 30 | SponsorBlock segments drawn on the seek bar, SponsorBlock category colours | same (JVM) | Roborazzi `segments-*`; fetch and skip honour the synced switch (`sponsorBlock` off gives null prefs: no fetch, no bands, no skip). No segments exist on the replays, so not seen on a device |
| 31 | Double tap on a device | same | `DoubleTapOnDeviceTest` passed on the emulator |
| 32 | Landscape fullscreen on the main display | same | `user_rotation 1`, accelerometer off: controls and 4:3 pillarbox fit seen; fill only on the JVM, adb cannot pinch |
| 33 | Drag down on the page: the video, the details and the navigation follow the finger and settle on release by position and velocity; same from the bar going up | same | One `PlayerSheet` (`AnchoredDraggable`, two anchors) over the destinations; Roborazzi `sheet-drag-25`, `sheet-drag-50`; `SheetDragOnDeviceTest`; emulator screenshots |
| 34 | Opening the page from the bar neither reloads nor rebuffers | same | One surface and one `PlayerScreen` for as long as the player is up; see "Causes" |
| 35 | Dismissing the picture-in-picture window (the X) pauses and drops the media session and notification; the app shows the video paused | same | `PipDismissTest`, `PlaybackControllerTest`; emulator |
| 36 | Seek preview: frame from the storyboard, time, chapter; round thumb | same | `Storyboard` (Invidious `/api/v1/storyboards/<id>`, sheets through the backend proxy, cached per video), `StoryboardTest`, `StoryboardFramesTest`; time only when a video has no storyboard |

## Causes found in the second pass (2026-12-11)

- **Jump at the end of the gesture.** The page was a navigation destination and the bar a different composable under it, so the only thing a drag could do was cross a threshold and swap one for the other. Now both are one `PlayerSheet` laid out from a single progress value.
- **Spinner, `0:00 / 0:00` and a resume at the saved second after expanding.** The decision to stop the player was made when the old watch destination left the composition (after its exit animation), reading the bar state at that moment; expanding before that stopped the video, and the new page then started it again from the history. Besides, the page was rebuilt (and the surface detached) on every expand, and waited for the history before showing anything. The player is now never a destination: it is created once and only closed by its own close button, and expanding moves the same surface.
- **Dismissed picture-in-picture kept playing.** Nothing looked at how the window ended. `PipDismissDetector`: a mode change to "not in picture in picture" while the activity is stopped (or a stop that follows it before any resume) is a dismissal; one into a resumed activity is the viewer opening the app again.

## Remaining, ranked
1. Switching profile while a video is minimised stops it (the bar belongs to the old profile); not exercised on a device.
2. Vertical-video fullscreen and fill zoom on the main display need a real device or a multi-touch harness; SponsorBlock bands need a video that has segments.
3. Rotation on a secondary overlay display is letterboxed by the system, so fullscreen landscape was only checked on the JVM and as a portrait letterbox.

### Merge touch points
- `app/.../ui/AppRoot.kt`: `watching` (the open video, or null) and `sheet` in `MainContent`; `Box { TabSuite { Box(onGloballyPositioned -> dock) { NavDisplay } }; WatchHost }`; opening a channel or playlist from the page minimises the player first. There is no watch destination in the back stack any more. `Shell.kt` is untouched.
- `app/.../ui/Watch.kt`: `WatchHost` is one `PlayerScreen` for the open video; the artwork and storyboard lambdas feed the notification and the seek preview.


Live YouTube loads used: 0 (saved replays, plus one sign-in). The e2e account was signed in on the emulator; no synced setting was changed.

On-device evidence (debug build, emulator, 2026-12-11): a slow swipe down from the expanded page captured mid-gesture shows the video scaled toward the bar with the details fading and the bottom navigation sliding in; it settles on the bar with the same video still playing. A swipe up from the bar and Back both move the same surface with no spinner and no reload. The instrumentation test `SheetDragOnDeviceTest` asserts at least 8 distinct in-between progress values in both directions. Dismissing the picture-in-picture window is covered by `PipDismissTest` only; not exercised on the emulator.
