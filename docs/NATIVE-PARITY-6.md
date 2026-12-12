# Native Android: parity round 6

Follows `NATIVE-PARITY-5.md` and takes its ranked deltas 3, 4, 7, 10 and 2. Rules as before: stock Material 3, no explanatory copy, English and Italian, checked at font scale 2.0. No live YouTube load was used.

| # | Delta | Now | Evidence |
|---|---|---|---|
| 1 | Autoplay switch on the player | A stock `Switch` (play icon in the thumb) in the controls' top row. It flips what happens when the video ends at once and writes `autoplayNextByDefault` back to the profile's settings. The controller follows the setting when the setting changes, otherwise the switch decides | `PlayerControlsTest`, `PlaybackControllerTest`, Roborazzi `queue-controls-*` |
| 2 | Playlist queue | A video opened from a playlist page, or from a link with `list=`, plays that playlist: previous and next video take the side buttons (chapters stay reachable from the bar under the seek line), a queue button opens a sheet with the whole list and the playing one marked, and the next video follows by itself at the end whatever the autoplay switch says. Up to 500 videos are read. No wrap-around | `QueueTest`, `PlayerControlsTest`, Roborazzi `queue-sheet-*`, `queue-controls-*` |
| 3 | Watch later | Neither server has such a list, so it is an ordinary private playlist titled `Watch later`, made the first time something is saved to it and shown under the translated name. It is the first row of the save sheet (a stand-in row exists before it is made), first in the playlists list, and has a row in You that opens it | `PlaylistViewModelsTest`, Roborazzi `playlist-*`, `save-*` |
| 4 | `youtube.com/results` and hashtag links | `YouTubeLink.Search`; both are claimed by the manifest on every host and open Search with the query | `YouTubeLinkTest`, `ManifestLinksTest` |
| 5 | Shorts tab | A tab after Home, hidden when Hide Shorts is on, with a full-screen vertical pager over the Shorts of the loaded feed. The page in view has the shared player, looping; its neighbours show their picture; a tap pauses and resumes; channel, title, share and save sit over the picture. More are loaded near the last one and while there are none. Opening the tab closes the watch page or bar | `ShortsTest`, Roborazzi `shorts-*`, `shorts-empty-*`, `tabs-no-shorts-*` |
| 6 | End of video against autoplay | `PlaybackController.onEnded` is now covered: autoplay on starts the countdown, off does nothing, the player switch beats the setting, a playlist goes on with autoplay off, "End of video" on the sleep timer beats both, the countdown opens the next video once | `PlaybackControllerTest` |

## Not done, and why

- Shorts is the Shorts of the subscriptions feed, not a recommendation stream: Invidious has none. With few subscriptions that is a short list.
- The Shorts page shows no progress line, no mute button and no comments: the first two need design, the last needs the comment sheet outside the watch page.
- The Shorts player was not run on a device (every start would be a live load); the pager, the overlay and the tab are covered on the JVM, and the player slot is the same `PlaybackController.play` the watch page uses.
- Queue and Watch later read the whole playlist on open; a playlist of more than 500 videos stops there.

## Remaining, ranked

1. Shorts: progress line, comments, a Shorts shelf in the feed.
2. A queue shuffle and repeat.
3. "Watch later" quick action in the video menu without opening the sheet.
4. Like and dislike, subscribe bell: server-blocked.
