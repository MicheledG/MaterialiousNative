# Native Android backlog

Owner feedback from the first install of the release APK on 2026-12-10, in priority order. Agents work through it on their own and test on the emulator. The owner is told only after a large batch is finished; intermediate builds are not published.

## Sign-in
1. [x] **Password sign-in.** Use libsodium/Argon2id natively with Lazysodium, with the same parameters as the web. Measure on the emulator and on a mid-range phone profile. 2FA follows when the server asks for it.
2. [x] **Switch between modes.** The sign-in screen offers both "Code" and "Password", with stock SegmentedButton or Tabs.
3. [x] **Code display.**
   - [x] Today the code wraps onto two random lines. Show it as one monospace group, using stock text styles.
   - [x] Add a Share action (Android share sheet) with the code, or with a deep link to the web approval page when one exists.
   - [x] The approving web page says "connecting a TV". Its copy must be neutral ("another device"), in both the old and the new web UI.

## Player
4. [x] **Portrait.** The video sits at the top, 16:9. Watch details (title, channel, description, comments, related) go below it, which is the M2 `feature/watch`.
5. [x] **Landscape and fullscreen.** Rotating or tapping fullscreen enters immersive fullscreen, keeping the aspect ratio (fit/letterbox). The video is never stretched. Offer a zoom-to-fill toggle as YouTube does (pinch).
6. [x] **Bot check ("YouTube is checking this connection").** The owner got it, and a second Play worked. Retry automatically with backoff: re-mint the PO token and refresh the visitor data, up to N times, before showing an error. Network changes (wifi to mobile) must not break playback. Resume from the current position.
7. [x] Verify the network switch: playback must survive wifi to mobile to wifi, and seeking after a network change must work.

## Feed and shell
8. [x] **Feed.** The top app bar should not say "Subscriptions" as a page title the way it does now. Follow YouTube: the logo (Materialious mark) plus search and avatar actions; the tab label is in the navigation bar.
9. [x] Rebase and finish **M2**: search, channel, playlists, history and watch page, with dates on cards and related videos paged. It was stopped mid-work in `/home/michele/projects/Materialious-wt-native-m2`; resume from its uncommitted state.
10. [x] **M4.** Settings, ported natively with stock Material components and per profile: everything the web settings have that applies to Android (player, captions and caption rules, SponsorBlock, DeArrow, RYD, filters, account, profiles, quick connect approve, export/import).

## Process
- Test everything on the Windows emulator, autonomously.
- Budget the live video loads: at most 3 per hour, and replay the saved responses otherwise.
- Do not publish intermediate APKs.


## Added 2026-12-11

1. [x] **Open YouTube links in the app** (VIEW and SEND; parser unit-tested; start position; sign-in first when no profile).
2. [x] **Share the YouTube address** for videos, channels and playlists.
3. [x] **Share at current time** from the player overflow (`ShareLinks.video(id, seconds)` exists).
4. [x] **Playlists tab stale after delete or remove**: refresh the summaries when a playlist page changes them.
5. [ ] **Pinch zoom and code sign-in approval** still need a device check (no two-finger input over adb, no browser to approve from).
6. [x] **Settings the player ignored** (speed, autoplay next, caption style, background play, picture in picture, SponsorBlock, DeArrow), and history resume.
7. [ ] **Still open after the final batch**: DeArrow title in the player's top bar; SponsorBlock timeline marks and the instance/category settings screens (categories are read from the account, not edited natively); autoplay inside a playlist (it follows related videos); pinch zoom and code approval device checks.
