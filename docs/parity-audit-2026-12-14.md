# Native Android: parity audit, 2026-12-14 (round 9)

Follows `NATIVE-PARITY-8.md`. Method: the code paths and the shots of rounds 5 to 8 read against the official YouTube Android app (phone portrait and landscape, tablet), plus the known open items from the owner's list. Rules as before: stock Material 3, no explanatory copy, English and Italian, font scale 2.0 checked. No live YouTube load was used; no sign-in on the emulator was needed for the changes below (they are covered on the JVM).

Grade: A same, B one rough edge, C gap, X blocked by the servers or absent by design.

## Screen by screen

| Screen | Grade | Notes |
|---|---|---|
| Home (engine shelves) | B, fixed | Continue watching, For you, Because you watched, digest, explore, chips and groups are there. The `takeoutChannel` candidates of the engine spec were never fetched, so a Takeout import taught the ranker but fed it no videos from channels the account does not subscribe to. Fixed (1) |
| Shorts | A | Pager, progress line, mute, comments. Source is the subscriptions' Shorts, not a recommendation stream (server limit) |
| Subscriptions | B, fixed (round 15) | The row said avatar strip, but the tab was a Channels / Videos switch with no strip. Now the feed opens first under a channel strip with a dot for unseen uploads, "All" opens the list |
| You / Library | B, fixed | No row for liked videos. Fixed (2) |
| History | A | Search, per-day groups, remove, clear |
| Playlists | A | Watch later, queue, rename, delete. A Liked videos list is now first after Watch later (2) |
| Watch page | B, fixed | The like count was a disabled chip: no way to like. Fixed (2). Dislike has no source (X) |
| Mini player | A | Card on tablets, drag between bar and page |
| Fullscreen gestures | A | Double tap seek, swipe down to leave, swipe up to enter, pinch fill, hold for 2x; the pinch was only checked on the JVM |
| Captions | B, fixed | In portrait the lines stood over the clock row while the controls were up. Fixed (3) |
| Quality, speed, sleep timer, chapters | A | One settings sheet |
| Comments | A | Sheet, replies, inline on tablets |
| Channel page | A | Videos, Shorts, Live, Playlists, About |
| Search | A | Suggestions, history, one filters sheet |
| Notifications | X | Invidious has no notification feed the app can read, no push channel |
| Settings | A | Per profile, includes the Home feed page |
| Share | A | youtube.com address, at current time |
| Cast / remote | B | Remote sheet and Cast session controls; no real Chromecast run |
| PiP | B | Emulator only, Android 11 and 12+ paths coded and unit-tested |
| Downloads | X | Absent by design |

## Gaps ranked by daily-use impact

1. Like on the watch page (hit 5): no action. Done, local (see below).
2. Home candidates from Takeout channels (hit 5 for an owner with a Takeout import): done.
3. Captions over the clock in portrait (hit 4): done.
4. Add to queue and Play next (hit 4): done, a hand-made queue independent of playlists (see below).
5. Subscribe bell and notifications (hit 3): X, server.
6. Dislike with count (hit 3): X, no source; Return YouTube Dislike is read-only here.
7. Liked videos imported from the Takeout `liked` file into the list (hit 2): the seed already carries the ids; no videos to show without a lookup. Open.
8. PiP and pinch on a real phone (hit 2): needs a device.
9. Subscriptions feed and Home pull in more than one page of related for takeout channels when a channel list is short: minor.

## Implemented this round

| # | Change | Evidence |
|---|---|---|
| 1 | Takeout channel candidates. `TakeoutChannels.pick` takes the channels the import wrote (device `tk`) that the account does not subscribe to, best affinity first (ties by id), at most 10 (6 left 18 slots under the two-per-channel cap, so the first 20 had to take over-cap items). `HomeRecommender` reads the latest 5 uploads of each (`channelVideos`, Newest), caches them like the related lists, and hands them to the engine as `Source.TakeoutChannel` (base affinity 0.10, source 0.9 in the spec). A failing source is an empty list. Wired in `AppRoot` after the profile is loaded; a pull to refresh asks again | `TakeoutChannelsTest`, `HomeRecommenderTest` (two new cases) |
| 2 | Local Like. Neither Invidious nor the account backend can like on YouTube, so the Like chip on the watch page (stock `FilterChip`, filled thumb when on) keeps the video in a private playlist titled `Liked videos` (translated, made on the first like, second in the library after Watch later) and calls `FeedEngine.recordLike` so the Home engine learns from it. Taking the like back removes the video from the list; the engine's counters are not rolled back (the profile is a merge-only structure). The chip shows the server's count, or "Like" when there is none. A row in You opens the list. The chip is hidden when the profile cannot keep playlists | `PlaylistViewModelsTest` (like, unlike, order), shots `feature/watch/shots/phone-details-like{,d}-{light,dark,font13,font20}.png` |
| 3 | Captions in portrait with the controls up sit 12 dp higher, clear of the clock row (full screen unchanged) | `feature/player/shots/captions-roll-portrait-controls.png` |
| 4 | Hand-made queue. `UserQueue` (per profile, persisted in the local prefs, 200 max) holds Play next / Add to queue entries from the card overflow menu and the watch page chip. The mini player shows the count; the queue sheet lists "Next in queue" with Move up, Remove and Clear above the playlist rows. Queued items win over the playlist's next and over autoplay; opening a queued video by hand takes it out of the queue. Adding while idle starts the video; otherwise a snackbar "Added to queue" with View opens the sheet | `UserQueueTest`, `PlayerControlsTest`, shots `feature/player/shots/queue-sheet-{hand,mixed}*.png` |

## Emulator check (2026-12-14)

- Signed in with the owner account on the AVD. The sign-in proof of work takes up to about 390 s on the emulator, past the app's 240 s limit; a real phone is not affected.
- The Takeout profile was in the account all along (23 rows, 45 296 chars, 497 channels, 300 topics, read back with the native crypto). The app had not read it: see the sync fix below.
- Like on a real video turns the chip on; queue entries survive a process restart (checked in the stored prefs).
- Play-through of two queued items was not completed: the emulator is too slow to drive the player controls reliably.

## Profile sync fix (2026-12-14)

- Root cause: `FeedEngine.start()` ran from a `LaunchedEffect`, which runs on the main thread, and `syncNow()` did its network read there. Android refuses a network call on the main thread, the failure was swallowed (`runCatching`), and the next try was 10 minutes later. Home was also marked ready before that read, so it picked its sources from an empty profile. Nothing was ever written over the account's copy: the read always failed before the push. The account's rows were intact when checked (`feedProfile.n` = 23, all chunks open).
- Fixes: the sync runs on the IO dispatcher; Home waits up to 8 s for the first read and picks its sources again when it lands late; a failed read is retried after a minute, not ten. An unreadable copy (another key, a missing chunk, damaged text, a count that is not a number) is now told apart from none stored and is never written over, and a write that would leave fewer channels than the account's copy is refused unless a reset epoch won. Tests with a fake store: `FeedEngineTest`, `FeedProfileSyncTest`.
- The web client (`profileStore.ts`) does replace an incomplete or damaged remote copy with its local one; the same guard is worth porting there.
- Byte level: chunk size 2000, `feedProfile.n` as decimal text, secretbox with a 24-byte nonce, url-safe base64 without padding, plain chunk join: same as the web code. The real account rows (written by the web import) decrypt and parse in the native code.

## History seed (web fork cb7dcecb)

The profile carries `seeded` (minute, merged by max). `FeedEngine.seedFromHistory` seeds once from the app's own watch history (200 most recent entries through the Takeout seed path, device `tk`) when the account's copy has been merged and the profile has no channels, epoch 0 and no `seeded`; Home picks its sources again afterwards. All 25 golden vectors pass, including `cold-start-subscriptions-only`, `cold-start-app-history`, `history-seed-runs-once`, `history-seed-skips-reset-profile`; copied with `tools/sync-feed-vectors.sh` from the fork's cb7dcecb.

## Cold-start diversity

The native ranking is the TypeScript algorithm (same vectors): the two-per-channel cap over the first 20 is relaxed at level 2 when no eligible item is left, so a pool of few channels fills the list with one channel. That is by design; what was missing was supply. With the Takeout channels read from the account, 10 channels give 20 capped slots, and the first load shows at most 2 per channel in a pure-unit check. Proposal for the spec, not applied (it changes the vectors): digest a channel by volume alone when the profile has no impressions yet (today a digest needs a click rate under the mean, which a cold start never has), and prefer a shorter first shelf to breaking the cap.

## Not done, and why


- Like state across devices: the list is in the account (backend playlist) when the profile has one, so it follows the account; the Invidious fallback list holds the first 100 videos only, so the chip may read "not liked" for an older like.
- The three changes were not exercised against a live feed on the emulator: the Takeout fetch needs a signed-in profile with an import.


## Round 15 (2026-12-15, branch parity-15)

Checked against the code first: voice search, storyboard scrubbing with the chapter title, accumulating double-tap seek, up-next countdown, the description sheet with chapters and clickable timestamps, search arrow-fill and the "Continue watching" shelf already exist. What was missing:

| # | Change | Evidence |
|---|---|---|
| 1 | Watched bar on every card. History and Home carried their own progress; Subscriptions, Search, Channel, Related and playlists drew none. `WatchProgress` (core/data) batches the asks of the cards on screen into history look-ups (30 ids, 2 min time to live, a failed look-up is asked again at once) and is fed by `HistoryRepository.record` so the bar follows what was just played; `LocalWatchProgress` hands it to `VideoCard` / `VideoListItem` | `WatchProgressTest`, shots `core/ui/shots/phone-watched-bars-*.png` |
| 2 | Mini player release. The AnchoredDraggable settle ignores its positional threshold (probed: 0.3, 0.5 and 0.7 all settle at half way), so the sheet had always committed at half way. `settleTarget` now commits at 30 percent of the travel or on a fling, both ways; the sheet drag is a `draggable` over the state's `anchoredDrag` | `SettleTargetTest`, `PlayerSheetStateTest` |
| 3 | Subscriptions as in YouTube: the feed first, under a channel strip (newest upload first, a picture and a name each, a stock `Badge` dot where the channel uploaded after the viewer last opened it, "All" at the end for the channel list). Opening a channel from the strip marks it seen; a first install fixes a baseline so nothing lights at once. The Channels / Videos switch is gone; the list has a back arrow | `SubscriptionsTest`, shots `design/shots/m1/subscriptions-*` |

## Round 16 (2026-12-15, branch parity-16)

| # | Change | Evidence |
|---|---|---|
| 1 | Subscriptions chips "Continue watching" and "Unwatched", as in YouTube. They read the history through `WatchProgress` (ask for every loaded video, the list follows as answers land): started is 5 percent or more, finished 90 percent or more; shorts, lives and premieres take no part. They are offered only when the profile keeps a history, and not on Home | `FeedFilterTest`, `SubscriptionsTest` |
| 2 | The History shelf on You draws the watched bar like every other card (`WatchedBar` is public now) | code only, no JVM shot (the shelf needs signed-in services) |
| 3 | The end-of-video countdown names what comes next: a card with the ring, the title and the channel, a tap plays it now, Cancel under it. The choice is the one `onEnded` makes (hand queue, playlist, first related), asked through `PlayerEnvironment.nextUp` when the countdown starts; without an answer the bare ring stays | `PlayerControlsTest`, shots `feature/player/shots/up-next-card-*.png` |

## Round 17 (2026-12-15, branch parity-17)

| # | Change | Evidence |
|---|---|---|
| 1 | "Play all" and "Shuffle" under a playlist's title, as in YouTube (stock `Button` and `FilledTonalButton`). The app reads the whole list first (up to five pages, `loadQueue`) so Shuffle mixes all of it, then opens the first video with the queue set; Shuffle starts at a random video with a random order that holds every video once (`playAll`) | `PlayAllTest`, `PlaylistPlayButtonsTest`, shots `feature/playlists/shots/{phone,tablet}-page-owned-*.png` |
| 2 | Debug builds dropped `nextUp` and `playsOn` when wrapping the environment for replay (`debugReplay`), so the countdown card and playlist autoplay were off in debug only; both are passed on now | code only |

## Round 18 (2026-12-15, branch parity-18)

| # | Change | Evidence |
|---|---|---|
| 1 | Playlists shelf on You, as in YouTube: the viewer's own lists as a row of cards (cover, count badge, title, size) with "View all" for the library. Watch later and Liked videos keep their own rows and stay out of the shelf; with no list of their own the plain Playlists row stays, so the library and its "new playlist" button remain one tap away. It follows `PlaylistRepository.changes` | `Parity18Shots`, shots `design/shots/you/playlists-shelf-phone-*.png` |
| 2 | "Play all" and "Shuffle" on a channel's Videos tab. The queue is the channel's uploads list (`UC` becomes `UU`, newest first), read and started by the same `loadQueue` / `playAll` as a playlist, so the queue sheet, shuffle and repeat work unchanged. Hidden on Shorts and Live | `PlayUploadsTest`, `QueueTest`, shots `feature/channel/shots/{phone,tablet}-videos-*.png` |
| 3 | End screen: a video that ended with nothing to play on (autoplay off, no playlist or hand queue) shows a two by two grid of the first four related videos and Replay in the middle, as YouTube does. The player has no image loader, so the host hands it `EndSuggestions` (items and a thumbnail slot); the watch page reports its related list through `onRelated`. Titles sit on the outer edge of each tile, clear of Replay. Not drawn in the bar, in picture in picture, with the countdown up, or with fewer than two suggestions | `PlayerControlsTest` (3 cases), shots `feature/player/shots/end-screen-*.png` |

## Round 19 (2026-12-15, branch parity-19, on top of parity-18)

| # | Change | Evidence |
|---|---|---|
| 1 | The lock screen and notification title follow the chapter. `SessionPlayer` (the player the media session sees) answers `getMediaMetadata()` with the chapter as the title and "video title, channel" as the artist, and tells its listeners when the chapter changes (checked on the 500 ms poll). The media item is never replaced, so the SABR source is not rebuilt, which was the risk in the earlier ranking. Not seen on a device: the notification needs a live video with chapters | `SessionPlayerTest` |
| 2 | "Loop video" switch in the player settings sheet (stock `Switch` row), as in YouTube. It sets `REPEAT_MODE_ONE` for the video on screen and is off for the next one; hidden while the queue's own repeat-one is on | `PlayerControlsTest`, shots `feature/player/shots/settings-sheet-*.png` |

## Round 20 (2026-12-16, branch parity-20, on top of main v0.3.0)

Compared with the web fork's offline work (`feedSnapshots`: Subscriptions first page, channel Videos tab) and its sign-out-others notice. Already there before this round: the Subscriptions feed opens from the last Home cache (60 videos, per profile, `HomeCache`) and a failed pull or next page keeps the list and raises the "No connection" notice with Try again (`feedFailed` in `AppRoot`). Not there: the channel page.

| # | Change | Evidence |
|---|---|---|
| 1 | Channel Videos tab offline. `FileChannelSnapshots` keeps, per profile, the header and the first 60 uploads of the 20 channels opened last (web `channelSnapshot` limits; an empty list never replaces a saved one; a damaged file is no snapshot). With the network down the header opens from it and the first page of the newest uploads is the saved page with nothing after it (no retry row, no crash on load more); the same "No connection" notice is raised. No snapshot keeps the old error screen | `ChannelSnapshotsTest`, `ChannelViewModelTest` (3 cases) |
| 2 | `FeedController` turns an unreadable answer (not an IO or backend error) into a server problem, never an uncaught crash; test covers pull and load more offline over a restored list | `FeedControllerTest` |
| 3 | Sign-out-others wording matches the web in English and Italian ("2 other devices signed out", "No other devices were signed in", "2 altri dispositivi disconnessi") | `SettingsScreensTest` |
| 4 | Channel "Play all" and "Shuffle" follow the sort chip. Latest keeps the uploads list; Popular and Oldest read the Videos tab in that order (`channel:<sort>:<id>` queue key, five pages, `loadQueueOf`), so the queue sheet, shuffle and repeat work unchanged | `QueueTest`, `PlayUploadsTest` |
| 5 | Screen lock in full screen (YouTube's lock): a lock button beside Full screen hides the controls and turns off every gesture; a tap shows an unlock button that goes away after 3 s; leaving full screen unlocks. The full screen button is now 48 dp (was 40) | `PlayerControlsTest` (3 cases), shots `feature/player/shots/{fullscreen-controls,locked}-*.png` |

Cold start: `app/src/main/baseline-prof.txt` is one wildcard rule over the app's own packages, so the new code is covered with no edit; `assembleRelease` emits `baselineProfiles/` in the release output. There is no macrobenchmark module, and the Windows AVD was not reachable from WSL this round, so no startup time was measured and the R8 smoke did not run.

## Startup

Round 16 applies what the web learned (parity-gaps rows 8 to 15) to the native watch screen. Logcat tag `Startup`, one line per stage, from the moment the watch screen opens the video: `history-ready`, `plain-answer`, `load-ready`, `player-prepare`, `first-frame`, `details-ready` (`PlaybackController.startup`, `StartupTrace`).

| Point | State before | Now |
|---|---|---|
| 1 Plain-first | Already in place: `VideoLoader.load` asks `/api/plainPlayer` first and plays from it; title, channel and description come from `loadMetadata` beside playback. | Unchanged. A test with the plain answer at 0.5 s and every other route held 6 s checks that the load returns on the plain answer and calls nothing else. |
| 2 Saved position never blocks | Not in place: the watch screen waited up to 2.5 s for `/api/user/history` before it even started the player. | The player starts at once. The position is asked in parallel: before the source is attached it is the load's start position; after, a seek while under 4 s have played and the viewer has not sought (`LateResume`, `PlaybackController.resumeAt`), with the usual "Resumed at" cue. History writes wait for it, capped at 15 s (`SaveGate`), so a 0 never replaces the stored progress. |
| 3 Thin buffer | `bufferForPlaybackMs` 1500. | 500. `bufferForPlaybackAfterRebuffer` stays 4000, so a stall still refills before it resumes. |
| 4 Defer heavy work | The web player response (session, script timestamp, `/player`), storyboards and the SponsorBlock fetch started with playback. | They start on the first frame, or 3 s after the start if none comes. |
| 5 Start position at load | Already in place: `setMediaSource(source, startPositionMs)`. | A position that lands before the attach is used there, not as a seek afterwards. |

Measured on the JVM against a fake backend (no device; the emulator was not set up this round):

| Stage | Before | After |
|---|---|---|
| History answer at 5 s: start of the load | 2.5 s (the gate's cap) | 0 s |
| History answer at 5 s, plain answer at 0.5 s: `player-prepare` | 3.0 s | 0.5 s |
| Plain answer 0.5 s modelled, `/player` and `/next` 6 s: `VideoLoader.load` returns | n/a | about 1.0 s measured (0.5 s model plus a cold OkHttp and JSON parse), no other route called |

The before figure for the gate is the old rule computed from its constants (`min(history, 2.5 s) + plain`), not a run of the old build. First-frame time itself needs a device: segment fetch through the proxy and decoder start are not modelled.

For the reviewer on a real phone: a video with saved progress should open on the saved second (the cue shows once) whether history is quick or slow; a first-time video must not jump; seeking in the first 4 s must not be undone by a late position; the first frame should come sooner than before and a mid-play stall on a slow network should still refill to about 4 s; the title, channel and chapters should appear a little after the first frame, not before; a stale history write must not reset progress (open a video saved at 10 min, watch 6 s, leave, reopen).

## Thumbnails and the early stall (v0.3.4 candidate)

Owner report on a phone over 5G: soft thumbnails, and a stall a few seconds after the start.

Thumbnails. `Thumbs.best` kept 16:9 entries up to 640 px wide, which in an Invidious list is always `mqdefault` (320x180); `sddefault` and `hqdefault` are 4:3 and `maxres` is over 640. A full-width card (about 1080 px) upscaled it 3.4x. Stills are served by the instance's `/vi/<id>/<name>.jpg`, a straight proxy with no size or quality parameter; Coil adds none (no `size`, `Precision` or `allowRgb565` set). Now `best` returns the widest still and `Thumbnail` measures its box (the wider of its width and its height at 16:9) and asks for the smallest rung of `maxresdefault` 1280 / `sddefault` 640 / `hqdefault` 480 / `mqdefault` 320 that is not blurrier than the box (a tenth of slack). `ContentScale.Crop` removes the black bars of the 4:3 stills. A 404 (no `maxresdefault` for the video) steps to the next rung and is remembered for the run. Every card goes through `Thumbnail`: Home, Subscriptions, search, channel, playlists, history, Up Next, end screen, Shorts. DeArrow addresses are left alone.

| Place | Box (phone, 2.6x) | Before | Now |
|---|---|---|---|
| Full-width card | about 1080 px | `/vi/ID/mqdefault.jpg` | `/vi/ID/maxresdefault.jpg`, then `sddefault`, `hqdefault`, `mqdefault` on 404 |
| Two-column grid, tablet | about 640 px | `mqdefault` | `sddefault` |
| List or Up Next row | about 330 px | `mqdefault` | `mqdefault` (no over-fetch) |

Stall. Startup runs on plain DASH (`SegmentBase`, 5 s chunks one after another through the backend). Playback starts on the first chunk; the next is requested only when that one lands. The platform's bandwidth table answers tens of Mbit/s on 5G, so the first chunk was a 1080p one, slower through the proxy than assumed; the next chunk was late and the player stalled, then waited for the 4 s refill. The storyboards, SponsorBlock and the web metadata fired on the first frame, on the same connection pool, in the same window. Changes: start on 1 s (was 500 ms), refill to 2 s (was 4 s), initial estimate 3 Mbit/s (first rung 480p; the ladder climbs after 10 s buffered), deferred work waits for 8 s ahead (or 10 s after the first frame, 15 s from the start). `StartupProbe` logs under `Startup`: `state`, `rebuffer: BUFFERING after READY`, `load video|audio` with KiB, ms and kbit/s, `video format`, `deferred work starts`.

Measured on a JVM model (`LoadTuningTest`: 5 s chunks, 300 ms request round trip, 8 Mbit/s for 3 s then 3 Mbit/s): old settings start at 5.9 s on 1080p with a stall; new start at 1.7 s on 480p, no stall. A model, not a device run. For 5 s chunks the refill value alone changes nothing (one chunk meets either threshold); the estimate and the deferral carry the fix.

On the phone: `adb logcat -s Startup` while opening three videos on 5G: expect `video format` 480p first, a climb to 720p or more within about 15 s, no `rebuffer:` line in the first 30 s, `deferred work starts` after 8 s ahead. Check a card on Home is sharp, a very old video still shows a picture (maxres 404 falls back), and scrolling fast stays smooth (box measure per card).

## Home was almost empty (v0.3.4 report)

Owner report: one live card from an unknown channel, one "DAZN Italia" shelf, then empty space.

Causes, in the order they hide each other. (1) Every suggestion source came back empty and said nothing: `guarded` turned any failure into an empty list. The related list of a watched video is often empty (the server has none for it), the Takeout pick can be empty, and with no suggestion the code fell back to the instance's popular list, whose one surviving item was a live stream. A fresh live stream scores high (freshness 1.0, discovery affinity base 0.30 against 0.15 for a subscription), so it led. (2) The subscriptions arrive 30 to a page, newest first; when the newest are one prolific channel they all go to its shelf (the engine's digest keeps them out of the ranking), so the ranked list is empty and its length does not change as pages are added. (3) The scroll asks for the next page only when the last visible index changes while the card count changes; a shelf that swallows the new page changes neither, so paging stopped after the first page. The v0.3.4 deferral (`DeferGate`) is player-only and does not touch Home.

Not engine: the shared logic (ranking, digest, caps, vectors) is unchanged and the golden vectors pass; `Ranker.filter` only gained an optional drop callback for the log.

Changes (native only). The fake in `HomeFullTest` models 150 subscriptions, 60 history entries, a profile with 60 known channels, and a feed whose newest 40 uploads are one channel's (30 a page), with empty related lists and one popular live stream: before, For you held 1 item (the live stream) and 1 shelf; now Home asks for pages by itself until For you holds 40 (2 pages here, 3 with no suggestion at all) and reaches 56 (45 from subscriptions alone). Popular and trending are no longer sources. A watched video whose related list is empty is replaced by the search for its title, still seeded by it ("Because you watched"); the profile's followed phrases and strongest topics are searched too (3 per round); eight seeds a round (was five) over two history pages. A live stream is kept only when it comes from a Takeout channel or its title speaks of a followed topic. A Shorts shelf (4 to 12 Shorts of the subscriptions, then of the suggestions) follows the first 24 items. Log tag `HomeFeed`: `load:` (history, Takeout channels, topic queries, suggestions), `round N:` (items and empty lists per source), `source failed: <what> <exception> code=N`, `build:` (per source: in, kept, dropped by reason: short, hiddenVideo, hiddenChannel, never, watched, group, blocked, duplicate; and the seen, filtered and live-unfollowed drops), `fill: page N`.

On the phone: `adb logcat -s HomeFeed` on a cold start of Home. Expect `load:` with `suggestions` above 0, no `source failed` for related, 40 or more items after the first screens of scroll, no live card unless its channel is a Takeout one or a followed topic, the DAZN shelf still there. If `suggestions=0` and `round 0` shows `empty=` equal to `seeds`, the server's related and search both fail: check the instance.

## Home follows the TV (v0.3.6 candidate)

Owner report on v0.3.5: the phone Home still works worse than the TV's. The TV's Home (`src/lib/tv/Home.svelte`, `src/lib/feed/homeData.ts`) and the phone's differed in the sources, in what was done with them and in what was invented only here.

| | TV (web fork) | Phone before | Phone now |
|---|---|---|---|
| Related list of a watched video | YouTube's `/next` through YouTube.js | the instance's Invidious `videos/<id>`, often empty | `/next` (`InnertubeLists.related`), the instance only when YouTube fails or answers nothing |
| Seeds | the last 5 watched to half or more | the last 8 of any watch, then a title search when the list was empty | `Home.relatedSeeds`: the last 5 watched to half or more, 10 items each, one from each in turn |
| Takeout channels | 6 best, latest 5 uploads each, from YouTube | 10, from Invidious | `Home.pickTakeoutChannels` (6, then 6 more a round), `/browse` Videos tab, 5 each |
| Topic search | only when a topic chip is open | also 3 topic searches a round as discovery | chip only, `/search` |
| Trending and popular | trending when the backend has it (none on YouTube.js) | removed in v0.3.5 | none |
| Dropping history and lives | the engine's rules only | also every video in the history and every live stream of an unfollowed channel | the engine's rules only (at most one live stream in For you, watched to 90% dropped) |
| Candidate rules | `engine/home.ts` | a Kotlin copy in `homeFeed` | `Home.assemble`, ported and held by the `home-*` vectors |
| Rows | For you, Shorts, Continue, shelves; cards capped at 40 | Continue, 8 of For you, shelves, up to 24, Shorts, rest | the same blocks, from `Home.layout`, the web new UI's too |
| Shorts shelf | Shorts tab of the first 5 subscriptions, one clip each in turn, about 15 | Shorts of the feed, 4 to 12, shown from 4 | the same list as the TV (`Home.interleaveShorts`), shown from 1 |
| Refresh | pull to refresh, and TV's own on resume | pull to refresh | pull to refresh, and on returning to the app after ten minutes (`HomeAway`) |

The vertical layout follows the new UI: a grid of For you with the Continue shelf above it and the Because / digest / Explore shelves after its first eight items, which is the phone's form of the TV's rows (a TV row is a vertical section here, a shelf where it holds a few cards).

Engine. `core/feed/.../Home.kt` is the Kotlin port of `engine/home.ts`; six vectors (`home-assembly`, `home-assembly-no-shorts`, `home-subscriptions-only`, `home-group`, `home-topic-chip`, `home-sources`) run in `FeedVectorsTest` beside the 45 older ones (51 in all, as on the web side). `HomeSignals` now carries the history instead of the derived `seen`, `watched`, `partial` and `recentWatches`; the Home cache file is version 2, so a first launch after the update builds Home from the network.

YouTube's answers. `InnertubeLists` posts `/youtubei/v1/next`, `/search`, `/browse` through the backend's proxy (the same `ProxyFetcher` the player uses) and reads the new lockup cards and the older video renderers. The fixtures are recorded answers trimmed to a few items. Items carry the instance's `/vi/<id>/` stills, like every other list. Checked live from the JVM on 2026-12-21: a related list of 19, a search of 20, a channel's Videos tab of 30 and its Shorts tab of 48, all parsed with lengths and channels.

On the phone: `adb logcat -s HomeFeed` on a cold start. Expect `load:` with `suggestions` above 0 and `shorts` above 0, no `youtube related failed` lines (a line means YouTube refused and the instance stood in), `round 0:` with `empty=` below the seeds, 40 or more items in For you after the first screens, and one Shorts shelf after the first 24. Put the app away for ten minutes and come back: the list should reload.

## Ranked, what remains

1. Check the chapter title on a real lock screen and notification with a live video (hit 3); if a controller ignores the session's metadata, fall back to a metadata-only `MediaSession.setPlayer` refresh.
2. Notification feed and the bell: X, server.
3. Dislike: X, no source.
4. Pinch, PiP, the sheet release and the new lock on a real phone (hit 2): covered by JVM tests, not by a hand on glass.
5. Stable volume (YouTube player menu, hit 1): needs the video's loudness figure, which the Invidious player data does not carry here; a blind compressor could distort, so it waits for a device to listen on.
6. A macrobenchmark module to measure cold start with the baseline profile (needs a device).
7. Downloads: absent by design.

## PiP while a video is loading

Reported on v0.3.4: leaving the app while a video was still loading gave no PiP window, and the video was playing when the viewer came back. Cause: the auto-enter flag and the leave handler were gated on `isPlaying`, which is false until the first frame, and `playWhenReady` is only set when the load ends, so a load finished in the background started playing unseen (with background play on, as audio; with it off, nothing paused it because the pause ran on leaving, before the load ended). Now `pipDecision` (`EnterPip`, `BackgroundAudio`, `Pause`, `Nothing`) is gated on the play intent (loading, or ready with `playWhenReady` and not ended), the auto-enter params are set while loading, and a held load (app away, no PiP, background play off) starts on return (`BackgroundHold`). The PiP app-op denial is read with `AppOpsManager`.

| Active (loading, buffering, playing) | PiP setting | PiP allowed | Background play | Leaving does |
|---|---|---|---|---|
| no | any | any | any | nothing |
| yes | on | yes | any | enter PiP |
| yes | off or not allowed | | on | audio with notification |
| yes | off or not allowed | | off | pause; a load in flight waits and starts on return |

On the phone: open a video and leave at once with the gesture, with PiP on (window appears, aspect fixes itself at the first size); repeat with PiP off in system settings (audio plays with notification) and with background play off (silence, video starts on return); on the slowest connection available.

## You: History

The You tab keeps the History shelf (latest 15, progress bars, long press to remove, View all) and now always carries a History row before Watch later, so the full history is one tap away even when the shelf is hidden (history off or nothing watched yet).

## You: redesign (v0.3.8)

The You tab follows the YouTube app: Settings is the gear in the top bar; the account header (large avatar, name, handle, chevron) opens an Accounts bottom sheet with every profile, the checked active one and Add profile; the History and Playlists headers with View all always show (shelves only when non-empty), then Watch later and Liked videos. The History row, the Settings row and the profile list are gone.
