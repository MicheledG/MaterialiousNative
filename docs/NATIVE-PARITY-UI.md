# Native Android: UI parity with the YouTube app

Scope: everything except the player (the player has its own note, `NATIVE-PARITY-PLAYER.md`). The rules are the owner's: Kotlin, Compose, Material 3 stock components only, no custom components, no explanatory copy, English and Italian, checked at font scale 2.0.

Method: each behaviour of the official YouTube Android app is compared with ours, from knowledge of the YouTube app and from using ours (code reading plus the emulator with the e2e account). Status: **same**, **differs**, **missing**, or **n/a** (the server or Invidious cannot offer it). A **fixed** mark says which commit batch closed it.

## Feed (Subscriptions)

| Behaviour in YouTube | Ours | Status |
|---|---|---|
| Pull to refresh | `PullToRefreshBox` | same |
| Scroll position kept when leaving for another tab and coming back | feed grid state hoisted; Search and History now hoisted too, their view models live as long as the profile | fixed (batch 1) |
| Top bar slides away on the way down, returns on the first move up | plain pinned bar | fixed (batch 1: `enterAlwaysScrollBehavior`) |
| Tap on the open tab scrolls to top (and shows the bar) | tab reselect did nothing | fixed (batch 1) |
| Chips above the feed (All, Today, Videos, Shorts, Live) | none | fixed (batch 2, client-side filter on the loaded pages, stops paging at 150 videos) |
| Channel strip (avatars of subscriptions) above the feed | none | missing (needs a subscriptions list call; see Remaining) |
| Live, upcoming and Short badges, duration badge | present | same |
| Red progress bar on watched thumbnails | present (from history) | same |
| "views · date" line, channel avatar on cards | present | same |
| Long press on a card opens the options sheet | no long press | fixed (batch 1) |
| Options as a bottom sheet: save to playlist, share, go to channel | dropdown menu | fixed (batch 1: `ModalBottomSheet`) |
| Not interested / Do not recommend channel | no server concept | n/a |
| Save to Watch later | Add to playlist covers it; no dedicated list | differs (accepted) |

## Search

| Behaviour | Ours | Status |
|---|---|---|
| Earlier searches listed on the empty page, each removable | none | fixed (batch 1, per profile, on the device, 20 entries) |
| Suggestions while typing, earlier matches first, arrow to edit without searching | suggestions only | fixed (batch 1) |
| Voice search | none | fixed (batch 1, `RecognizerIntent`, hidden when no recogniser is installed) |
| Filters | four filter chips with menus | same in function; YouTube opens one sheet (accepted) |
| Results mix videos, channels and playlists | present | same |
| Search kept when leaving the tab | lost on tab change | fixed (batch 1) |

## Channel

| Behaviour | Ours | Status |
|---|---|---|
| Banner, avatar, name, verified mark, subscriber count | present | same |
| Handle and video count under the name | handle not shown on the page | differs |
| Subscribe, unsubscribe asks for confirmation | unsubscribed at once | fixed (batch 1) |
| Tabs Videos, Shorts, Live, Playlists, About | present | same |
| Sort Latest, Popular, Oldest | chips | same |
| Share | present | same |

## Watch page, below the player

| Behaviour | Ours | Status |
|---|---|---|
| Title with "views · date …more"; tap opens the description | inline expand of a description paragraph | fixed (batch 2: the title block opens a sheet with numbers, chapters, description) |
| Chapters list, tap to seek | none | fixed in the sheet (batch 2); seeking needs the player hook: `WatchRoute(onSeek)` exists, wiring it is in `ui/Watch.kt`, owned by the player lane |
| Action row as chips (like count, share, save) | text buttons | fixed (batch 2, `AssistChip`) |
| Subscribe beside the channel, confirm on unsubscribe | present, confirm now added | fixed (batch 1) |
| Comments teaser, sheet with Top and Newest | present | same |
| Replies to a comment | counted, not openable | fixed (batch 2: tap opens replies in the sheet, back returns to the list) |
| Related list, paged, ends | chunks of 12 until the list ends | same |
| Like / dislike buttons | no account like on the server side | n/a |

## Library

| Behaviour | Ours | Status |
|---|---|---|
| History grouped by day (Today, Yesterday, date) | one flat list | fixed (batch 2) |
| Remove one entry, clear all with confirmation | present | same |
| Pause history | the setting exists in Settings (watch history) | same |
| Search inside history | field above the list, filters the pages loaded (the server has no history search) | fixed (round 2) |
| Playlists list with Watch later first, collage thumbnails | list of playlists with their first thumbnail | differs (Invidious has no Watch later; no collage) |
| Reorder videos in a playlist | none | missing (needs a move call on both providers) |

## Shell

| Behaviour | Ours | Status |
|---|---|---|
| Bottom bar on phones, rail on wide windows | `NavigationSuiteScaffold` | same |
| Predictive back | `enableOnBackInvokedCallback` was off | fixed (batch 1) |
| Edge to edge | on | same |
| Dark and light, dynamic colour | present | same |
| Empty, error and loading states | `Problem`, `Placeholder`, `Loading`, one spinner | same |
| Large text | grid falls back to cards at 1.5x; nav labels stay and ellipsize at 2.0 | same (shots at 1.3 and 2.0) |

## Remaining (large)

1. Channel strip in the feed (subscriptions list over the Invidious or backend source).
2. Reorder inside a playlist.
4. Chapter seek wiring (player lane).
5. Dedicated Watch later and Liked lists (no server counterpart today).

## Decisions (tiebreaker: the YouTube app, then stock Material 3)

- The options of a video are a `ModalBottomSheet`, opened by long press or the dots (YouTube), not a dropdown.
- The Search tab has no title in its bar and shows the filter chips only once a search has run; a search closes the keyboard.
- Earlier searches are kept per profile on the device (DataStore), 20 entries, newest first, no repeats; the web setting for search history is not read.
- Feed chips filter the pages already loaded; a narrow chip stops paging at 150 videos so it cannot walk the whole feed. Shorts chip is hidden when the profile hides shorts.
- Description, chapters and numbers live in one sheet opened from the title block ("…more"); chapters come from the description with the player's own parser.
- Like count is shown as a disabled assist chip: the server has no like call.
- Detail pages (channel, playlist) hide their bar on scroll like the tabs.

## Evidence

- Emulator (debug build, app id suffix `.ui`, e2e account, no live video load, no setting changed): feed with chips and a bar that hides and returns, search suggestions with edit arrows, a live search, long press sheet, channel page, history grouped by day. Screenshots in `/tmp/native-parity-ui/` (outside the repo).
- Not checked on the emulator: description sheet and replies (they sit under the player, which needs a video load), voice result, tab reselect, unsubscribe dialog. Compose tests cover them.
- Gates: unit tests, Compose tests, `verifyRoborazziDebug` (shots re-recorded on purpose: feed chips, history by day, watch chips and the new description and search history shots), `lintDebug`, `assembleDebug` all green.

## Expected conflicts with `feat-native-parity-player`

- `app/src/main/AndroidManifest.xml` (a `queries` block and `enableOnBackInvokedCallback`).
- `app/.../ui/AppRoot.kt` and `Shell.kt` if the player lane touches navigation; `Watch.kt` is untouched here. Wiring chapter seek is one line there: pass `onSeek = { player.seekTo(it) }` to `WatchRoute`.
- `feature/watch/build.gradle.kts` (activity-compose dependency) and `design/shots/m1` PNGs (re-recorded).

## Round 2 decisions (validator)

- Phone feed cards follow YouTube: the thumbnail runs edge to edge, with no card container, fill or horizontal margin. Under it: a 40dp channel avatar (the stock initial circle when there is no picture), the title in two lines, one line "channel · views · date", and the overflow dots. Wide windows use a grid of the same item with rounded thumbnails and no container. Duration badge and watched bar stay.
- The navigation bar and the rail always show labels: Home (the subscriptions feed), Subscriptions (the channels followed, a tap opens the channel), You (profile, history preview row, playlists, settings, other profiles). Labels ellipsize at large text instead of dropping.
- There is no Search tab. Search is the top bar icon and opens a page; History and Playlists are pages reached from You. Tab state and reselect (back to top, bar returns) are kept.
- The start tab setting is Home, Subscriptions or You; values stored under the old names fall back to Home.
- Search filters live in one bottom sheet opened by one chip that shows how many are on.
- The channel handle under the name is shown where the server returns it (search results); the channel page JSON has no handle, so the page cannot show it (n/a).
- Chapter tap to seek and the mini player stay with the player lane.

## Round 2 remaining

1. Latest videos on the Subscriptions page (the feed is Home today).
2. Channel handle on the channel page (needs a server field).
3. Reorder inside a playlist; Watch later and Liked lists.

## Round 2 conflicts with `feat-native-parity-player`

- `AppRoot.kt` and `Shell.kt` now carry the nav restructure (new keys `SearchKey`, `HistoryKey`, `PlaylistsKey`, `Tab` is Home, Subscriptions, You, `TabStore` removed); a player host or bottom slot added there needs a manual merge of `MainContent` and `TabSuite`.
- `design/shots` PNGs re-recorded.
