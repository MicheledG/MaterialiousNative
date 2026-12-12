# Native Android: parity round 8

Follows `NATIVE-PARITY-7.md` and takes its "Not done" list. Rules as before: stock Material 3, no explanatory copy, English and Italian, checked at font scale 2.0. Fixtures only, no live YouTube load. Shots: `design/shots/parity8/<name>-<device>-{light,dark,font20}.png` for phone, tablet portrait (800x1280 dp) and tablet landscape (1280x800 dp), plus `feature/player/shots/{queue-sheet,queue-sheet-on,resumed-cue}-*.png`.

| # | Delta | Now | Evidence |
|---|---|---|---|
| 1 | Tablet portrait, two columns | A medium window (600 dp up, at least 480 dp tall, not the side-pane case) keeps the full-width video and puts the details at the left and a 360 dp side column at the right, under it (`rememberColumnPane`, `WatchPane.beside = false`). The feed, search and library grids take three columns once the grid is 600 dp wide (`VideoGridCells`) | `WatchColumnsTest`, shots `watch-*`, `feed-*` |
| 2 | Inline comments on the tablet page | The side column (portrait columns and the landscape side pane) has two tabs, Up next and Comments. The Comments tab is the sheet's content in place (sort chips, replies with back); the teaser and sheet remain on the phone | `WatchColumnsTest`, shots `watch-comments-*` |
| 3 | Save to Watch later in one tap | First entry of the video options sheet (`VideoActions.onSaveToWatchLater`); `PlaylistRepository.saveToWatchLater` makes the list on first use, adds once and says "already there" the second time. A toast "Saved to Watch later" offers Change, which opens the save sheet | `PlaylistViewModelsTest`, `OptionsSheetTest`, shots `options-*` |
| 4 | Shorts | A progress line along the foot of the picture, a mute button at the top right (the player's volume, kept from Short to Short and given back on leaving), and a comments button that opens the comments of the Short in a sheet (`VideoCommentsSheet`) | `ShortsTest`, shots `shorts-*`, `shorts-muted-*`, `shorts-comments-*` |
| 5 | Queue shuffle and repeat | Two toggle buttons in the queue sheet. Shuffle makes an order that starts with the video on screen, and previous, next and the end-of-video step follow it. Repeat cycles off, all (wraps at both ends), one (the player loops the video). State lives in `PlayQueue` | `QueueTest`, `PlayerControlsTest`, shots `queue-sheet-*`, `queue-sheet-on-*` |
| 6 | "Resumed at mm:ss" | A toast when a video starts where the history left it (not for a link's own time or a start from zero) | `ResumedCueTest`, shots `resumed-cue-*` |

## Not done

- Nothing was run on a device apart from the R8 smoke; the column layout, mute, comments sheet and queue modes are covered on the JVM with the player replaced by a picture.
- The mute and the repeat-one loop act on the shared player's volume and repeat mode, which was not exercised against a live stream.
- `WatchViewModel` and `CommentsViewModel` repeat the comments paging; folding the first into the second is a follow-up.
- A shuffled order is made once per toggle from the 500 videos read; it is not saved across app restarts (neither is the queue).
