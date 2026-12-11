# Public release audit

Audit of the full history (all branches and every commit) before this repository
is made public. Locations only: no secret value, password or token is quoted
here. Date: 2026-12-11. Scope: 66 commits reachable from `main` and
`feature/hide-shorts`, one author, no tags, no stash.

Method: gitleaks 8.18.4 over `--log-opts=--all`; a script that read the
owner's e2e and release-key env files into variables and searched every added
line of every commit for the VALUES (reporting only file and commit); pattern
searches over every added line (private keys, `ghp_`/`github_pat_`/AWS keys,
JWTs, cookies, `visitorData`, PO tokens, `googlevideo.com` URLs, e-mail
addresses, IPs, home paths, the owner's names and hostnames); a list of every
file ever added or deleted by extension (keystores, `.env`, `local.properties`,
`.jks`, databases, APKs, logs); a visual and structural review of every
committed image.

Result: **0 must-fix-before-public findings. No history rewrite is needed.**

| Class | Count |
|---|---|
| Must fix before public (needs a history rewrite) | 0 |
| Fix forward (changed on `release-prep`) | 7 |
| Acceptable (documented) | 9 |

## Must fix before public

None.

- No private key, keystore (`*.jks`, `*.keystore`, `*.p12`), `.env`, or
  `local.properties` was ever committed, on any branch, at any commit
  (the list of files deleted in history holds only screenshots).
- No value from `~/.materialious/e2e.env`, `e2e-second.env` or
  `android-release.env` that is a password, token or key appears in any added
  line. The only matches are the e2e user name and the key alias, which are
  ordinary words that occur inside package names and file names
  (`it.micheledg.materialious...`); they were checked by word boundary and are
  not credentials. The e2e server address appears; see item F1.
- No GitHub, AWS, Home Assistant or Portainer token, no JWT, no session cookie
  (`SID=` appears only as the fake value `SID=x` / `SID=abc` in unit tests),
  no `visitorData`, no PO token value and no `Set-Cookie` content.
- No committed screenshot is an emulator or device capture: all 346 PNGs under
  `design/shots`, `core/ui/shots` and `feature/*/shots` are Roborazzi renders
  of fictional sample data, plus `design/icon/c-icon-512.png` (the launcher
  icon). Nothing from `/tmp` or the emulator was ever committed.

## Fix forward (done on `release-prep`)

| # | Finding | Where (first commit) | Change |
|---|---|---|---|
| F1 | The owner's server address was the hard-coded default of the add-server screen and the host in fixtures, sample data and design shots | `app/.../profiles/Profiles.kt` (`DEFAULT_SERVER`, 03322e8), `ProfileScreens.kt`, `Samples.kt`, `ShotSuite.kt`, `core/data/src/testFixtures/resources/fixtures/{channel-shorts,channel-videos,playlist,search-all,search-video}.json` (a219c67), `docs/NATIVE-ANDROID.md` (63f02e7), and the add-server, picker, sign-in and avatar shots | The field starts empty (the app ships no server). Every occurrence is now `yt.example.org`; shots re-recorded |
| F2 | The owner's and a household member's first names as sample profiles and user names (`Michele`, `Ro`) | `app/src/test/.../design/Samples.kt` (03322e8) and tests using them | Now `Alice` and `Bob`; shots re-recorded |
| F3 | Real third-party commenters (handles, channel ids, avatar URLs, comment text) in a recorded comments fixture | `core/data/src/testFixtures/resources/fixtures/comments.json` (a219c67) | Replaced by invented authors and texts |
| F4 | A third-party business e-mail address in a recorded video description | `feature/player/src/test/resources/fixtures/live/player-hoUmjFI3QFA.scrubbed.json` (6b2b53c) | Replaced by `contact@example.com` |
| F5 | The owner's workstation path and a private artifact URL in design notes | `docs/NATIVE-BACKLOG.md` item 9 (63f02e7), `docs/NATIVE-ANDROID.md` M-notes (63f02e7) | Removed |
| F6 | The app name was the upstream project's bare name | `app/src/main/res/values{,-it}/strings.xml` | Now "Materialious Native" (see Naming below) |
| F7 | The licence list in About missed Lazysodium (MPL-2.0), JNA, googlevideo/YouTube.js and Guava | `SettingsModel.kt` `LICENCES` | Completed; `NOTICE` added |

Old versions of the F1 to F5 files stay in history (see A1, A2, A6).

## Acceptable

| # | Finding | Why it stays |
|---|---|---|
| A1 | The server host `yt.miro.micheledg.it` is in history in the files of F1, and a Meshnet artifact URL and a home path in `docs/` at 63f02e7 | A public DNS name of a server whose API answers only to a signed-in session; a name that certificate transparency logs already expose. The Meshnet name `thinky` only resolves inside the owner's mesh. Rewriting 66 commits for a hostname is not proportionate; the owner may still choose to |
| A2 | The author name and e-mail address on all 66 commits | Public by nature of git. Use a GitHub `noreply` address for future commits if wanted; changing the past needs a rewrite |
| A3 | gitleaks: 65 `generic-api-key` hits, all false positives: 60 YouTube video, channel and playlist ids in 11 API fixtures (a219c67), 3 libsodium golden vectors with throw-away keys (`core/network/src/test/resources/sodium-golden.json`, 03322e8), and 1 `PO_TOKEN_REQUEST_KEY` constant, which is the public request key of Google's BotGuard integration, not a credential (`BackendClient.kt`, 9f6cf9b) | No secret |
| A4 | `core/network/src/test/resources/fixtures/plain-player.json` and `feature/player/.../live/plain-player.json` hold `googlevideo.com` URLs | Synthetic host `sn-test`, `expire=1`, no signature |
| A5 | `playback/sabr/src/test/resources/fixtures/bbb/player-response.json` is a real logged-out player response for "Big Buck Bunny" | The streaming URL carries `ip=REDACTED`, `sig=REDACTED`, `lsig=REDACTED` and expired on 2026-12-10; no cookie, `visitorData` or PO token; the response is logged-out. `player-*.scrubbed.json` have `serverAbrStreamingUrl` scrubbed |
| A6 | Recorded fixtures contain public titles, descriptions and caption text of third-party videos (3Blue1Brown, Breaking Italy, RoBuilder and others) and the media segments are Big Buck Bunny (CC BY 3.0) | Test data from public API answers; attribution is in `NOTICE`. Replace with invented data if a takedown request ever arrives |
| A7 | The release signing certificate is public in every APK and its subject reads "CN=Materialious household fork" | Public information by design; the fingerprint is documented in `docs/install.md`. The subject cannot change without a new key |
| A8 | The design documents describe the owner's own server set-up in general terms (a gate in front of Invidious, "household instance", a rate limit seen from the home IP) | No hostnames, addresses or credentials; reads as an engineering log. Skim `docs/NATIVE-ANDROID.md` lines 42, 60, 105, 108, 395 before publishing and cut whatever the owner prefers private |
| A9 | The launcher icon and `ic_mark` derive from the Materialious logo (credited upstream to SecularSteve) | No YouTube or Google logo exists in any drawable, mipmap, string or design source (checked). The upstream logo is credited in `NOTICE` and the README; ask the upstream author if the app should have an own icon before it is promoted widely |

## Legal and naming decisions

- **Licence**: AGPL-3.0 (`LICENSE`), as upstream Materialious. Ported logic is
  listed in `NOTICE`. The SABR client is a port of `googlevideo` (MIT) and
  the Innertube session is a Kotlin re-implementation of the part of YouTube.js
  (MIT) it needs; both are credited and MIT is compatible with AGPL-3.0.
- **TubeHaus / LibreTube**: `git log --all`, every comment and every
  document were searched; TubeHaus is not mentioned anywhere, and the design
  notes record that LibreTube was read as a reference with nothing copied.
  `NOTICE` says no code from either was copied. The owner should confirm that
  statement for TubeHaus, because it rests on the absence of any trace.
- **Name**: the app label is **Materialious Native** (English and Italian);
  the README calls it an unofficial client everywhere. The word "Materialious"
  stays because it names the server the app needs; "Native" and the explicit
  "unofficial" keep it from reading as the upstream project's own app, which
  upstream ships under the id `us.materialio.app`.
- **Trademarks**: "YouTube" and "Google" appear only in text, to describe
  compatibility; the Disclaimer and `NOTICE` say so. No logo of either is in
  the repository.
- **Data**: no telemetry; the only network peers are the user's own server,
  SponsorBlock, DeArrow and (new) the GitHub releases API for the update check.
