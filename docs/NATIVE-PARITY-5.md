# Native Android: parity round 5

Scope: every screen against the YouTube Android app as of late 2026, from the maintainers' knowledge of it and from the code of this repository. Earlier rounds: `NATIVE-PARITY-UI.md` (non-player screens), `NATIVE-PARITY-PLAYER.md` (player). Rules: stock Material 3 only, no explanatory copy, English and Italian, text checked at font scale 2.0.

Status: **same**, **differs** (exists, behaves differently), **missing**, **n/a** (the server or Invidious cannot offer it). "Hit" is how often a user meets the delta in a normal day: 5 every session, 1 rarely.

## Audit

### Home (chips)

| YouTube | Ours | Status | Hit |
|---|---|---|---|
| Recommendation feed with chips (All, topics, Recently uploaded) | The subscriptions feed with chips All, Today, Videos, Shorts, Live; there is no recommendation source | differs (accepted: Invidious has none) | 5 |
| Pull to refresh, bar hides on scroll, reselect scrolls to top | same | same | 5 |
| Long press or dots: save, share, channel | `ModalBottomSheet` | same | 4 |
| Shorts shelf inside the feed | Shorts are cards, or hidden by the switch | differs | 3 |

### Shorts

| YouTube | Ours | Status | Hit |
|---|---|---|---|
| Shorts tab in the bar and a full-screen vertical pager: swipe up for the next one, like and comment rail, autoplay loop | No Shorts surface. A Short opens as a vertical video in the normal page (4:5 box); next one needs a back and a tap | missing | 4 |
| Hide Shorts switch | present, synced | same | 2 |

### Subscriptions

| YouTube | Ours before this round | Status | Hit |
|---|---|---|---|
| Strip of channel avatars (newest upload first) above the feed; a tap narrows the feed; "All" opens the full channel list | A plain list of channels, no videos | differs | 5 |
| Chips above the feed | on Home only | differs | 4 |

### You / Library

| YouTube | Ours | Status | Hit |
|---|---|---|---|
| History row, "View all", search inside | present | same | 4 |
| Playlists list | present | same | 3 |
| Watch later as a first-class list, "Save" sheet shows it first with a checkbox | Add to playlist covers it; no dedicated list | differs (no server list) | 3 |
| Liked videos | Invidious has no like call, so there is nothing to list | n/a | 2 |
| Downloads, Your videos, Premium | no server concept | n/a | 1 |

### Search

| YouTube | Ours | Status | Hit |
|---|---|---|---|
| Suggestions while typing, earlier searches removable, voice, filters in one sheet | all present | same | 5 |
| Search results address `youtube.com/results?search_query=` opens the app | filter not claimed, parser has no search link | missing | 1 |

### Channel

| YouTube | Ours | Status | Hit |
|---|---|---|---|
| Banner, avatar, name, subscribers, tabs, sort chips | present | same | 4 |
| Subscribe bell (all, personalised, none) next to Subscribed | no notification concept on the server | n/a | 3 |
| Handle under the name | the channel JSON has no handle | n/a | 2 |

### Watch

| YouTube | Ours | Status | Hit |
|---|---|---|---|
| Title block opens the description sheet; chapters; comments teaser, sheet with Top/Newest and replies | present | same | 5 |
| Like and dislike pill | like count as a disabled chip; no like or dislike call; no dislike count source | differs (accepted) | 5 |
| Share defaults to the youtube.com link, share at current time | `ShareLinks`, overflow entry | same | 3 |
| Save to playlist | `AddToPlaylistSheet` | same | 3 |
| Double tap seek 10 s with ripple, accumulating | same | same | 5 |
| Pinch to zoom or fill, only after a pinch | same | same | 3 |
| Swipe down leaves fullscreen, swipe up enters | same | same | 3 |
| Lock screen and notification controls, background playback | `PlaybackService`, MediaSession | same | 4 |
| Speed, quality, captions in a settings sheet | same | same | 4 |
| Sleep timer in the same sheet (5 to 60 min, end of video) | none | missing, fixed in this round | 3 |
| Autoplay switch on the player | the setting is synced and the end-of-video countdown exists, but no switch on the player | missing | 4 |
| Next and previous in a playlist queue, queue sheet | opening from a playlist plays one video; no queue | missing | 3 |
| Related list, endless | same | same | 4 |

### Settings

| YouTube | Ours | Status | Hit |
|---|---|---|---|
| Pages for account, playback, captions, appearance, content, about; update notice | `SettingsPage`, update check against GitHub releases | same | 2 |

### Opening YouTube links

Verified against `AndroidManifest.xml` and `YouTubeLink`:

- Hosts claimed: youtube.com, www., m., music., youtu.be, youtube-nocookie.com and www.; paths `/watch`, `/shorts/`, `/live/`, `/embed/`, `/v/`, `/playlist`, `/@`, `/channel/`, `/c/`, `/user/`, and `/` on youtu.be. SEND of text with an address also works.
- Delta found: the filters listed `https` only, while the parser accepts `http`; an `http://` address was never offered to the app. Fixed (both schemes in every filter).
- Not claimed and not parsed: `/results`, `/hashtag/`, `/clip/`, `/feed/...`. `/results` is the only one a user shares with any frequency.
- There is no Digital Asset Links file for these domains and cannot be one, so Android 12+ shows the "open with" chooser until the viewer enables the links under App info, Open by default. That is the system's rule, not a fault of the filter.

## Ranked deltas

By how often a user meets them, most first. Done in this round: 1, 5, 9.

1. Subscriptions tab: avatar strip with "All", feed under it (hit 5). Done.
2. Like and dislike pill with an action (hit 5). Blocked: no server call.
3. Shorts tab with a vertical pager (hit 4). Large; see Remaining.
4. Autoplay switch on the player (hit 4).
5. Sleep timer (hit 3). Done.
6. Queue from a playlist: next and previous, queue sheet (hit 3).
7. Watch later as a list and as the first row of the save sheet (hit 3).
8. Subscribe bell (hit 3). Blocked: no notification concept.
9. `http` links claimed by the manifest (hit 1, but a silent failure). Done, with a manifest test.
10. `/results` search links (hit 1).

## Shipped

| # | Change | Evidence |
|---|---|---|
| 1 | Subscriptions tab: `SubscriptionsFeed`, `ChannelStrip` (avatars newest upload first, a ring and the primary colour on the selected one, tap again to clear), "All" opens `ChannelsSheet`; chips and paging as on Home; the strip scrolls away with the feed | `SubscriptionsTest` (order, filter, selection, All sheet); Roborazzi `design/shots/m1/subscriptions-*`, `subscriptions-all-*`, `channel-strip-*` (light, dark, 1.3, 2.0; phone and tablet) |
| 5 | Sleep timer in the player settings sheet: Off, 5, 10, 15, 30, 45, 60 min, End of video. End of video wins over autoplay | `SleepTimerTest` (virtual time); Roborazzi `feature/player/shots/sleep-sheet-*`, `settings-sheet-*` |
| 9 | Manifest claims `http` as well as `https` | `ManifestLinksTest` parses the manifest and checks every address the parser understands is claimed on every host |

Live YouTube loads used: 0.
