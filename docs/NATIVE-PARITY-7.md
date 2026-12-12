# Native Android: parity round 7 (usability test, phone and tablet)

Follows `NATIVE-PARITY-6.md`. Rules as before: stock Material 3, no explanatory copy, English and Italian, checked at font scale 2.0. Method: task walkthroughs read against the code paths, Compose UI tests and Roborazzi on phone (412 dp), tablet portrait (800x1280 dp) and tablet landscape (1280x800 dp), fixtures only, no live YouTube load. Not run on a device: every task past the first screen needs a signed-in profile and a live server.

Scores: steps to finish the task in our app against the YouTube app, and the confusion points. Grade A (same or better), B (one extra step or one rough edge), C (a gap).

| # | Task | Phone steps (ours / YouTube) | Tablet | Grade | Confusion points |
|---|---|---|---|---|---|
| 1 | Play from subscriptions | 2 / 2 (tab, card) | same | A | none |
| 2 | Search, filter, open a channel | 4 / 4 | same | A | filters are one sheet, as in YouTube |
| 3 | Chapter seek | 3 / 3 (description teaser or bar under the seek line) | same | A | none |
| 4 | Italian captions | 3 / 3 (settings, captions, track) | same | A | track list shows auto-generated apart |
| 5 | Speed | 3 / 3 (settings, speed, value); hold for 2x | same | A | none |
| 6 | Save to Watch later | 3 / 3 (menu, save, row) | same | A | no quick action without the sheet (known) |
| 7 | Resume from history | 3 / 3 (You, history, card) | same | A | none |
| 8 | Share | 2 / 2 | same | A | none |
| 9 | Cast to TV via the remote sheet | 3 / 3 | same | B | no notification or lock-screen controls while casting (fixed) |
| 10 | Switch profile | 2 / n/a (avatar, profile) | same | A | none |
| 11 | Hide Shorts | 3 / 3 | same | A | none |
| 12 | Fullscreen, pinch to fill, back | 1 / 1 | landscape forced full screen with no page (fixed) | A phone, C tablet | tablet landscape never showed the watch page |
| 13 | PiP | 1 / 1 | same | B | only armed with the page open, none on Android 11 (fixed in v0.1.5) |

## Findings, ranked

1. **Tablet landscape watch page.** The 16:9 video took the whole 1280 dp width (720 dp high out of 800) and landscape was always full screen, so details and Up next were unreachable without leaving full screen. Fixed: on an expanded window (840 dp and up) that is at least 480 dp tall, the video and its details are on the left and Up next runs the full height at the right (400 dp). Landscape is no longer forced to full screen there; the button still does it. A phone on its side stays full screen. Shots: `design/shots/parity7/watch-tablet-{landscape,portrait}-{light,dark,font13,font20}.png`, `feature/player/shots/tablet-landscape-expanded-*.png`. Tests: `PlayerSheetStateTest`, `PlayerSheetTabletShotsTest`, `PhoneKeepsOneColumnTest`, `PhoneOnItsSideTest`.
2. **Minimised player on tablets.** The bar spanned the whole content width with a 112 dp thumbnail at one end and the buttons at the other. Fixed: it is a card at most 440 dp wide, at the right of the area; the rest of the page stays touchable. Shots: `feature/player/shots/tablet-landscape-bar-*.png`.
3. **Cast sessions had no notification or lock-screen controls.** Fixed: a Media3 `MediaSession` bound to the `CastPlayer`, served by `CastSessionService`, with artwork; the phone's own player pauses and drops its notification when a video goes to the TV, so one set of controls is left. Test: `CastSessionServiceTest`. Not run against a real Chromecast.
4. **Shorts on tablets** filled the width with a stretched 9:16 page. Fixed: a centred 9:16 column with the buttons beside it. Shots: `design/shots/parity7/shorts-tablet-*`.
5. Navigation rail and grid were already adaptive (`NavigationSuiteScaffold`, adaptive 300 dp cells): shots `design/shots/parity7/feed-tablet-*` confirm four columns in landscape, two in portrait, and the labels hold at 2.0.

## Not done

- Tablet portrait keeps one column (800 dp is a medium window): details under the video, Up next below, as the YouTube app does.
- Comments on the tablet page stay a teaser that opens a sheet, not an inline list.
- Quick "Watch later" action in the video menu; Shorts progress line and comments; queue shuffle and repeat (from round 6).
- PiP, the side-by-side page and Cast controls were not exercised on a device.
