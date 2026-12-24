# Native Android app: architecture plan

> **Repository move (2026-12-11).** The native app lives in its own repository. Paths below written as `android-native/...` are at the repository root now (`app/`, `core/`, `bin/`, ...). The SvelteKit app, the server and `fork-*.yml` workflows stay in the [Materialious fork](https://github.com/MicheledG/Materialious). Text about the app being "not a separate repository" is the original decision, kept for history.

Status: proposal, 2026-12-10. No application code exists yet. The owner has already decided the shape; this note decides how it is built and in what order.

## Decided (not reopened here)

- The Android app becomes a native app: Kotlin, Jetpack Compose, Material 3 Expressive, stock Material components only, no custom components.
- The web app and the PWA keep the SvelteKit code (new interface on stock shadcn-svelte, see [NEW-UI](./NEW-UI.md)).
- The Capacitor APK (`us.materialio.app`, built by `.github/workflows/fork-android.yml`) stays shipped until the native app reaches parity.
- Multi-user from day one: profiles are Materialious accounts on the device, a picker, switching without a password, an optional device PIN, Guest, and adding an account by Quick Connect code or password.

## What was read

Fork docs ([FORK](./FORK.md), [NEW-UI](./NEW-UI.md)); `materialious/src/routes/api/*` and `src/lib/api/{backend,invidious}`; `src/lib/player/**` including `sabr/*`; `src/lib/profiles/*`; `materialious/android/` and the Android workflow; `nassino/stacks/youtube/{docker-compose.yml,gate.conf}`; the sibling `invidious-companion` checkout; OhMyShift's `android/` (the owner's current native Android conventions, which follow SingleMall's). Online: LibreTube, NewPipe issue 12248, yt-dlp PO token guide (links in "Evidence").

Not done, on purpose: no live YouTube load, no call to the NAS or TV. Statements about what plays today come from `FORK.md`'s own measurements (2026-12-09) and are marked as such.

## Facts the design rests on

### The backend contract

The Materialious server is a plain JSON API; everything a native client needs exists already.

| Need | Route | Notes |
|---|---|---|
| Server identity | `GET /api/config` | `backend: "materialious"`, `version`, `forkBuild`, `internalAuth`, `requireAuth`, `registrationAllowed`. The first-run probe. |
| Salts | `GET /api/user/<name>/public` | `passwordSalt`, `decryptionKeySalt`. |
| Sign in | `POST /api/user/login` | Body `{username, passwordHash, captchaPayload, twoFactorToken?}`. Returns `{token, masterKeyCipher, masterKeyNonce}`. Error `two_factor_required` asks for a code. The token is an opaque bearer, sent as `Authorization: Bearer`. |
| Who am I | `GET /api/user/me` | Username and the key material. |
| Session for another device | `POST /api/user/session` | Used by Quick Connect; one session row per device, so signing out of one never ends another. |
| Sign out | `DELETE /api/user/logout` | |
| Quick Connect, receiving side | `POST /api/user/quickConnect`, `.../<code>/receiver`, `GET .../<code>`, `GET .../<code>/credentials`; pairing `POST .../pair` | The receiver registers an X25519 public key; the signed-in device sends `crypto_box_seal({token, masterKey, username})`. A device with a keyboard types the code of a device that shows one. |
| Synced settings | `GET/POST/DELETE /api/user/keyValue/<key>` | Value encrypted with the master key; the allowed keys are `persistedStoreKeys` in `src/lib/externalSettings/settings.ts` (about 60: theme, player defaults, SponsorBlock, DeArrow, the Invidious link, ...). |
| Subscriptions (Materialious-owned) | `GET /api/user/subscriptions`, `PATCH .../<hash>` | Channel id and name encrypted; the row key is `BLAKE2b(channelId, key=masterKey)`. |
| History, playlists | `/api/user/history`, `/api/user/playlists/*` | Same encrypted-field scheme. |
| Invidious link | `POST /api/invidious/login`, then the link lives in keyValue | The server logs in to Invidious on the user's behalf. |
| Playback token | `POST /api/poToken` `{requestKey, contextData: <videoId>, forceRefresh}` | JSDOM + BotGuard mint, bound to the video id. Needs a session when `requireAuth`. |
| General proxy | `/api/proxy/<percent-encoded target>` | Allow-list: `www.youtube.com`, `youtubei.googleapis.com`, `*.googlevideo.com`, `*.ytimg.com`, `www.google.com`. Keeps method, headers, body; streams the answer. |

The session rule on the household instance: the nginx gate (`gate.conf`) answers `/api/v1/*` and `/api/manifest/*` only to a valid Materialious session, checked by calling `GET /api/user/isLoggedIn` with the cookie or the `Authorization` header. Thumbnails (`/vi/`, `/ggpht/`, `/sb/`) are public; `/companion/` is open but its key-protected routes answer 401. The Capacitor app already sends `Authorization: Bearer` for exactly this reason; a native client does the same, and only to the backend's own origin (rule in `src/lib/api/sessionBearer.ts`).

### The cryptography is libsodium, with fixed parameters

A native client must reproduce, byte for byte:

- login hash: `crypto_pwhash` (Argon2id) 32 bytes, **`OPSLIMIT_SENSITIVE` / `MEMLIMIT_SENSITIVE`** (4 passes, **1 GiB**), the account's `passwordSalt` (`src/lib/workers/derivePassword.ts`);
- decryption key: `crypto_pwhash` 32 bytes, `OPSLIMIT_INTERACTIVE` / `MEMLIMIT_INTERACTIVE` (2 passes, 64 MiB), `decryptionKeySalt`;
- master key: `crypto_secretbox` (XSalsa20-Poly1305) opened with the decryption key; every keyValue, history and subscription field is `crypto_secretbox_easy` under the master key with a random nonce;
- Quick Connect: `crypto_box_seal` / `crypto_box_seal_open`; subscription row key: `crypto_generichash` keyed.

Two consequences. First, the native client needs libsodium itself (Tink has no XSalsa20 secretbox or sealed box): Lazysodium-android (bundles libsodium; Argon2id and secretbox, box seal are in the standard build). Second, the 1 GiB Argon2 pass on a phone is a real risk: it can fail on a low-RAM device and takes seconds. Quick Connect avoids it (no password derivation on the new device), which is one more reason for it to be a first-class path, not a fallback. The parameters cannot change without a server migration, so the plan is to measure on the household phones in M1 and keep password sign-in if it passes.

### How playback works today

- The web/Capacitor/Tizen player is Shaka + `googlevideo`'s `SabrStreamingAdapter` (`src/lib/player/sabr/*`, `ShakaPlayerAdapter.ts` is 920 lines). Metadata (`/player`, `/next`, `/browse`) comes from YouTube.js on the page, every request rewritten through `/api/proxy`. The SABR POSTs to googlevideo (a small protobuf out, UMP parts in) go through the proxy too. The playback PO token is minted by the backend (`/api/poToken`).
- Measured on 2026-12-09 (FORK.md "Playback token"): backend-minted token bound to the video id gives `STREAM_PROTECTION_STATUS` 1 every time, when the process zone is not UTC; UTC gives 2 (media for about a minute, then nothing); a page's own BotGuard gave 2 every time in headless Chromium; a token bound to visitor data, or none, gives 2. The live stack runs `TZ: Europe/Rome` for this.
- Invidious (2.20261114) + companion remain as the safety net: Invidious DASH/muxed streams through `?local=true`, which FORK.md says YouTube limits to about 1 MiB per URL and falls back to muxed 360p after a 403. The companion in the stack is a local build with a fix for media URLs lacking `pot` (iv-org/invidious-companion#413); upstream `latest` was broken for that in December. Companion routes: `/youtubei/v1/player` (key-protected, not reachable through the gate), `/latest_version`, `/api/manifest/dash/id/<id>`, `/api/v1/captions`, `/videoplayback` (a chunking proxy).
- Rate limit seen: about 50 video loads/day from the household IP produced `LOGIN_REQUIRED` on 2026-12-08. Test budgets stay at 4-6 loads/hour. A phone on the home Wi-Fi shares that IP with the NAS.

## Question 1: playback

### Options

**(a) Media3/ExoPlayer on the backend's streams** (Invidious DASH manifest or companion `/api/manifest/dash/id/<id>`).
Pros: stock Media3, MediaSession, PiP and background audio come with it; small. Cons: it is the path YouTube is removing. The repo already treats it as the fallback and documents its limits (1 MiB URLs, 403, muxed 360p). Whether it still serves HD today is not measured in this plan (no live load allowed); it is the first thing the spike measures.

**(b) A native SABR client under Media3.**
Facts found: there is no maintained SABR library in Kotlin/Java from upstream YouTube tooling that can simply be added as a dependency. What exists: LuanRT's `googlevideo` (TypeScript, the one this fork already uses); LibreTube v32.0 (2026) ships a Kotlin SABR client with a UMP parser and PO token support, per its release notes (license and code layout not verified; to check before porting); SmartTube has Java SABR classes inside an ExoPlayer 2.10.6 fork; the PipePipe fork of NewPipe has a large SABR implementation (about 5,100 extractor-side lines plus about 3,600 of player glue, per its docs); upstream NewPipe's issue 12248 is still an open coordination thread and NewPipeExtractor does not ship SABR. Grayjay was not researched. So the work is a port, with three Kotlin/Java references and one TypeScript reference that this fork already runs and has measured.

**(c) The existing web player inside a WebView in a Compose screen.**
Pros: the fastest way to parity of playback, and it keeps the fork's PO-token and SABR fixes for free. Cons: contradicts "native, stock components" for the one screen users look at longest; background audio, PiP, MediaSession, gestures and fullscreen all need bridges (the Capacitor app already carries Java for PiP and a media-session plugin, which is what a WebView solution would re-create); Chromium/WebView version drift on devices; and a SvelteKit page has to be served in a form that expects a Compose host.

### Recommendation

**(b) as the target, (a) as the first thing that plays, (c) only as an escape hatch.** Concretely, behind one interface `PlaybackSource` (`resolve(videoId) -> MediaSource + diagnostics`):

1. M3 starts with a **time-boxed SABR spike** (a debug-only module, no UI), because everything else in the player depends on its result: can a native client obtain a player response, mint or fetch a token, hold `STREAM_PROTECTION_STATUS` 1 for five minutes, and feed Media3?
2. Implementation of (b): the player response (`/youtubei/v1/player`) is fetched through the backend's `/api/proxy` (the app does not call YouTube directly; same allow-list, same session); the token comes from `POST /api/poToken` bound to the video id, refreshed by the same policy as `poTokenSession.ts`; the SABR POSTs go through the proxy or straight to googlevideo (a native client has no CORS constraint, and a phone's own egress may be kinder than the NAS's; measure which one YouTube accepts). UMP parsing, the SABR request protobuf and the segment-to-format demux are ported from `googlevideo` and `ShakaPlayerAdapter.ts` (this fork's tested copy), cross-checked against LibreTube's Kotlin. In Media3 the adapter is a custom `DataSource` plus a synthetic DASH-like timeline over the response's formats, so the player, caches, tracks, MediaSession and PiP are all stock Media3 pieces.
3. (a) ships as the automatic fallback (`engineFallbacks` already models this), so M3 has a working player before the SABR port finishes.
4. (c) is not built. If the spike fails and (a) is not good enough, the decision comes back to the owner with data; the cheapest rescue is a WebView screen showing the existing watch page, built then and not before.

On-device token minting (a hidden WebView running BotGuard, as LibreTube does) is a second-priority spike: FORK.md measured a page's own BotGuard as worse than the backend's in headless Chromium, but a real phone WebView was not tried. The backend mint stays the default.

### Risks specific to playback

| Risk | Mitigation |
|---|---|
| YouTube changes SABR or BotGuard; the port breaks | Same exposure the web player has. One interface, `StreamProtectionStatus` diagnostics copied from `poTokenSession.ts`, and the fallback (a) so the app degrades, not dies. Companion/Invidious upgrades stay deliberate (the stack pins them). |
| Token accepted at status 2 only (the UTC-zone failure) | Diagnostics surface it; backend zone is fixed in the stack; the spike's pass criterion is status 1 for five minutes. |
| About 50 loads/day bot check | Spike and tests budget at 4-6 loads/hour; unit tests replay recorded UMP fixtures instead of loading; the app caches player responses for a session. |
| Background play, PiP, MediaSession | Media3 `MediaSessionService` and `Activity` PiP are first-party; a `MediaSessionService` with a foreground service of type `mediaPlayback` keeps audio when the screen is off. The service is started, not bound, so it adds its session itself (`addSession`); without that the media card never appears. The session's player is wrapped to offer previous and next (queue neighbour or the autoplay video), and the Cast service takes the controls over while casting. PiP: auto-enter covers the home gesture and a task launched from the app; `onUserLeaveHint` also asks for the window. These are why (a) and (b) beat (c). |
| Port licensing | Fork is AGPL; check the licence of every file ported (LibreTube is believed GPL; SmartTube and `googlevideo` to confirm) and record it in the port's header. |
| Casting | The web player's Cast works only for plain DASH/HLS; native Media3 + Cast SDK is a later, separate decision. Not in scope. |

## Question 2: API layer

- **HTTP**: Ktor client (OkHttp engine) with kotlinx.serialization. Ktor over Retrofit because the proxy and SABR calls need streaming bodies, per-request header policy and one place to attach the bearer; Retrofit would still need OkHttp for that. One `HttpClient` per profile, because the bearer and the base URL are per profile.
- **Two APIs**: `MaterialiousApi` (the table above) and `InvidiousApi` (the 25 functions in `src/lib/api/invidious/*`: feed, search, channel, playlist, video details, comments, subscriptions with the linked SID as `X-Invidious-Sid`, which the gate turns into the cookie Invidious reads). Models are written from the Invidious JSON the web client types in `src/lib/api/model.ts`, with `ignoreUnknownKeys`. The bearer goes only to the backend origin.
- **Crypto module** (`:core:crypto`): the libsodium operations above, with golden vectors generated by the web code (`libsodium-wrappers-sumo`) and committed, so Kotlin and TypeScript are proven to agree on login hash, secretbox, sealed box and subscription row keys. This is the first test written.
- **Storage per profile**: a profile directory keyed by profile id. Secrets (token, master key) are encrypted with an AES-GCM key held in the Android Keystore, one alias per profile, stored in DataStore (EncryptedSharedPreferences is deprecated; Tink's `AndroidKeysetManager` with a Keystore master key is an acceptable wrapper). Non-secret per-profile state (settings cache, local history, local subscriptions) in a Room database named per profile; the registry (id, label, username, server, added) and the active-profile pointer in a global DataStore. This also finishes what the web multi-user list leaves open (a per-profile local database, per-profile secure-storage prefixes).
- **keyValue sync**: a typed `Settings` layer over the `persistedStoreKeys` contract. Pull on sign-in and on open (with a freshness window), write-through on change, last write wins like the web client. Only keys the native app uses are modelled; unknown keys are left alone, so the web and native clients never clobber each other. `androidAutoPip` and friends are `excludeFromBookmarklet` keys the web app syncs too, so the native app can honour them.
- **Subscriptions**: two sources, as on the web: the Invidious link (feed and subscription list from Invidious) and the Materialious-owned list. M1 supports whichever the account uses (`subscriptionsFromInvidious`), reading `invidiousAuth` from keyValue.
- **Sign-in flows**: password (with the 2FA and captcha branches; the altcha captcha, if enabled on a server, needs a proof-of-work solver in Kotlin, and the household instance has registration closed so it is skipped there), and Quick Connect (receiver side first). Sending credentials to another device (the "approve" side) comes with settings in M4.
- **Profiles**: `ProfileRepository` with the same rules as `src/lib/profiles/` (dedupe by server + username, profile #1 is not special on native, Guest is a pseudo profile that is never listed). A switch is an in-process swap of the `ProfileScope` (HTTP client, DB, settings), no reload, so it is warm and needs no password. PIN: same behaviour the web picker specifies (4 digits, salted hash, three wrong tries add a 30 s wait, a lock for the tablet and not security); the hash uses the Argon2 already in the crypto module instead of PBKDF2. Removing a profile erases its Keystore alias, database and settings.

Open point for the owner: **Guest on this instance.** On the web Guest means trending with no account, but the household gate answers `/api/v1/*` only to a signed-in session, so Guest here would see nothing. Options: Guest as a real read-only Materialious account whose token ships in the app config (a secret in the APK: no), Guest disabled when the server `requireAuth` is true (recommended: honest, and the picker hides it), or a gate rule for a guest bearer. Decide before M1 ends.

## Question 3: architecture

**Stack** (matches OhMyShift/SingleMall, which build on this workstation and in CI): AGP 9.x, Kotlin 2.3.x, KSP, JDK 21, compileSdk/targetSdk 36, Compose BOM (the then-current one), Navigation 3, Room, DataStore, WorkManager, kotlinx.serialization, Roborazzi + Robolectric, a single `gradle/libs.versions.toml`. Versions are copied from OhMyShift at start and bumped together. `minSdk`: OhMyShift uses 31, the Capacitor app 24; the plan assumes 31 and needs a check that every household device is on Android 12 or later (open question).

**Modules** (more than OhMyShift's single module, because the player and the protocol code are the large, risky, separately testable parts):

```
android-native/
  app/              Activity, Application, nav graph, DI wiring, PiP, service declarations
  core/model        data classes, no Android
  core/crypto       libsodium operations, golden-vector tests (JVM)
  core/network      Ktor client, MaterialiousApi, InvidiousApi, session bearer rule (JVM)
  core/data         repositories, Room, DataStore, keyValue sync, profiles
  feature/profiles  picker, add account, PIN, Guest
  feature/feed      subscriptions feed, trending
  feature/search    search, suggestions
  feature/library   channel, playlist, history
  feature/player    watch screen, MediaSessionService, PlaybackSource
  playback/sabr     UMP, SABR client, PO token session (JVM, replay-tested)
  design            theme, expressive opt-in, string resources; no custom components
```

`core/*` and `playback/sabr` are plain Kotlin/JVM so their tests run without an emulator. Feature modules depend on `core/*` and `design`, never on each other; `app` wires them.

**DI**: manual constructor injection with a small `AppContainer` and a per-profile `ProfileScope`, no Hilt/Koin. Reasons: the owner's native apps use none; the one dynamic thing here (a scope that is rebuilt on profile switch) is easier explicit than as a Hilt custom component; fewer annotation processors on a constrained machine. Revisit if the graph outgrows it.

**Navigation**: Navigation 3 (`navigation3-runtime`/`ui`, `lifecycle-viewmodel-navigation3`). Typed keys: `Feed`, `Search`, `Library`, `Channel(id)`, `Playlist(id)`, `Watch(id, t)`, `Settings`, `ProfilePicker`. Two top-level stacks (Feed, Library) plus Search, each with its own back stack; the watch screen is a destination that a mini player and PiP can hold. Deep links for `https://yt.example.org/watch?v=` and `youtube.com` links, plus the existing `materialious-auth` scheme during transition.

**Adaptive**: Material 3 window size classes with `NavigationSuiteScaffold` (bar on phones, rail on tablets and unfolded foldables), Navigation 3 scenes for list-detail (feed/search list beside the channel or watch pane at Medium and up), video player as the detail pane in expanded widths, posture handling for foldables (tabletop: video above, controls below), landscape and fullscreen handled by the player screen. The grids use the stock adaptive grid; breakpoints follow window size classes, not hand-picked widths. Android TV and Chromebook layouts: noted, not planned. TV is covered by the Tizen app; a later native TV is a new top-level destination set, not a rewrite.

**Images**: Coil 3 with its OkHttp network fetcher; Invidious thumbnails come from the public `/vi/` paths, so thumbnails need no token. DeArrow thumbnail replacement is a later setting.

**Paging**: Paging 3 for feed, search results, channel videos, playlists, comments, with `RemoteMediator` only where a local cache is wanted (history). Invidious uses page numbers and continuation tokens; both fit `PagingSource`.

**Material 3 Expressive**: use only the library's stock components and its expressive theme entry point (opt-in annotation in one file, `design/`), with dynamic colour on and the user's theme choice from keyValue honoured where it maps. The Expressive APIs were still marked experimental at the time of the owner's other apps (OhMyShift pins "stable Material 3 only"); M1 starts by confirming which expressive components the current BOM exposes, and the plan does not depend on any one of them. No custom components also means no custom controls for the player: Media3's Compose UI building blocks and stock `Slider`, `IconButton`, `Surface` only.

**Interface copy**: follows the owner's global rule (no explanatory subtitles; text only for rules, irreversible consequences, definitions). Every screen is reviewed against it before its render is approved.

## Question 4: repo layout and CI

**Where**: `android-native/` at the top level of this fork (not under `materialious/`, which is the SvelteKit app, and not a separate repository). Reasons:

- The contract is this repository's server. CI already builds the full image and runs `ci/smoke.sh`; a native contract-test job can start that same image (or the node build) and run the Kotlin `core/network` and `core/crypto` tests against it with a throwaway account, so a server change that breaks the native app fails in the PR that causes it. A separate repo loses that.
- Upstream sync is a daily merge of `upstream/main`; a new top-level directory cannot conflict with it.
- One place for docs, the signing secrets and the release flow.
- Cost: the fork's Markdown-only path filter on `fork-image.yml` must keep ignoring `android-native/**` (native changes must not rebuild and publish the server image). The existing `fork-image.yml` filters on "something other than Markdown"; it needs an explicit ignore for `android-native/**`.

**CI** (`.github/workflows/fork-android-native.yml`):

- on pull request and push touching `android-native/**`: `./gradlew testDebugUnitTest lintDebug verifyRoborazziDebug` plus the contract job; no APK kept.
- on tag `native-v*`: build `assembleRelease`, sign with `apksigner` exactly as `fork-android.yml` does (zipalign 16 KB, `--v4-signing-enabled false`, keystore decoded into a temp dir, removed in an `always()` step), upload to the GitHub release.
- Version: `versionCode` and `versionName` from the tag, like OhMyShift (`MATERIALIOUS_VERSION_CODE`, derived, not hand-edited). The Capacitor workflow stays unchanged and keeps its `android-v*` tags.

**Package id and signing**:

- **Reuse the existing signing key.** One key already signs the fork's APKs (secrets `ANDROID_SIGNING_KEY`, `ANDROID_KEY_ALIAS`, `ANDROID_KEYSTORE_PASSWORD`, `ANDROID_KEY_PASSWORD`). A second key would be a second thing to lose; Android lets one certificate sign several packages.
- **During the transition use a new id**, `it.micheledg.materialious` (debug `.debug`), installed beside the Capacitor app. Nothing is lost if the native app is bad, and the two can be compared on one phone.
- **At parity, cut over under the old id** `us.materialio.app`, with a higher `versionCode` than the last Capacitor build (315 at this writing), signed by the same key. Android treats it as an update, so users see no reinstall. Whether the new app can import the old app's saved profiles is **not verified**: the Capacitor secure-storage plugin keeps its values in the app's own storage and Keystore, which a same-uid native app can read, but the exact format must be inspected in a spike before this is promised; if it is not readable the cutover is a one-time sign-in per profile, by Quick Connect, which the design makes cheap.
- **The key is the single point of failure for an in-place update.** FORK.md describes the secrets, not a backup. Before the cutover, check that the keystore and its passwords are backed up the way the owner's other projects do (the `coding:aws-project-bootstrap` skill's SSM split-parameter procedure, with the restore proven by sha256); I did not find evidence of such a backup for this key and did not query AWS.

## Question 5: testing

Follows `testing-setup` and OhMyShift's conventions.

| Layer | Tool | What | Runs in CI |
|---|---|---|---|
| Unit (JVM) | JUnit 4, kotlinx-coroutines-test, Turbine | crypto golden vectors; bearer-origin rule (port of `test/android-session-bearer.test.mjs`); profile registry and PIN rules (port of `profiles-add-account.test.ts`); keyValue merge; Quick Connect state machine; Invidious/Materialious JSON fixtures; UMP parser and SABR request builder on recorded byte fixtures | yes, every push |
| Contract | same JVM tests against the fork's own server in a container (`ci/smoke.sh` setup) | register, login, Quick Connect round trip, keyValue write then read through Kotlin crypto, 401 shapes | yes, on `android-native/**` and `materialious/src/routes/api/**` changes |
| Compose UI | `ui-test-junit4` on Robolectric | picker, add-account, PIN, feed states (loading, empty, error, content), player controls with a fake player | yes |
| Screenshot | Roborazzi on Robolectric, `design/shots/` committed, `verifyRoborazziDebug` | each screen in light, dark and large font (1.3x as OhMyShift, and 2.0x because the owner checks 200% text), phone and expanded width, plus the unfolded foldable shape | yes (verify); records are a deliberate local step |
| Media | Media3 test utils, a fake `DataSource` serving fixtures | track selection, error recovery, fallback from SABR to DASH | yes |
| Instrumented | `connectedDebugAndroidTest` on a managed device or a physical phone | playback end to end against the real instance, PiP, background audio | no: manual, budgeted (4-6 loads/hour) |

Design work goes through the `ui-design-workflow` skill: HTML variants decide direction, then the real Compose renders (Roborazzi PNGs) decide pixels and are what the owner approves. The verify gate on this machine is the OhMyShift one (`wsmon run ... ./gradlew ... --max-workers=1`, then `./gradlew --stop`); the Gradle build is heavy, so it is run by one worker at a time.

## Question 6: milestones

Estimates are Sonnet-agent working time including review and fixes, one build at a time on this workstation; they assume the previous milestone is merged. They are ranges, not promises.

**M0, spikes (parallel with M1, 1-2 days of agent time).** (1) Argon2id 1 GiB login hash on a real household phone with Lazysodium. (2) The SABR spike above, budgeted. (3) Can a same-uid native app read the Capacitor secure-storage values. Output: three short appendices to this note and a go/no-go per item.

**M1, skeleton, sign-in, multi-user, subscriptions feed (about 5-8 days).** Gradle build and version catalog, modules `app`, `core/*`, `design`, `feature/profiles`, `feature/feed`; CI workflow and signing; the crypto module with golden vectors; first-run server screen (prefilled with `https://yt.example.org`, `GET /api/config` probe, accepts 401/403 like the web app); password sign-in with 2FA; Quick Connect receive; profile registry, picker, switch without password, add account, delete, optional PIN, Guest decision applied; per-profile Keystore secrets and Room; Invidious link read from keyValue; subscriptions feed (Invidious or Materialious source) with Paging and Coil; adaptive shell (bar/rail); theme from synced settings; Roborazzi shots for each screen. Exit: install beside the Capacitor app on a phone and a tablet, add two profiles, switch both ways with no password, feed shows. Everything in M1 can be verified without loading a video.

**M2, search, channel, playlists, history (about 5-7 days).** Search with suggestions, channel page (videos, playlists, about), playlists (Materialious-owned and Invidious), watch history list and per-video progress sync (encrypted history route), subscribe/unsubscribe, trending, hashtag, notifications, deep links, list-detail scenes. Exit: all browsing paths of the web app work; video cards open a placeholder detail screen with metadata and comments.

**M3, player (about 8-15 days; the range is the SABR spike).** M3a (3-4 days): Media3 on the fallback streams, `MediaSessionService`, background audio, PiP, fullscreen and rotation, captions, speed, quality, chapters, SponsorBlock segments, DeArrow, resume position, queue and autoplay. M3b (5-10 days): `playback/sabr` and the Media3 data source, token session and refresh, status diagnostics, fallback policy. Exit: the spike's five-minute status-1 run on the phone, then a manual session within the load budget; background play with the screen off; PiP.

**M4, settings, sync, polish (about 4-6 days).** All settings screens mapped to the synced keys (theme, player, SponsorBlock, DeArrow, engine fallbacks, Invidious link), Quick Connect approve side, 2FA management, password reset, account deletion, download of videos if the owner still wants the Android local downloads (`docs/superpowers/specs/2026-12-07-android-local-downloads-design.md` is its own design and is not assumed here), update check, error and empty states, accessibility pass (TalkBack, 200% text), the copy sweep.

**Parity and retirement.** Parity checklist built from the web app's feature list, signed off by the owner on his phone and the tablet; two weeks of daily use; then the cutover release under `us.materialio.app`, the Capacitor workflow frozen (kept for rebuilds, not deleted), and the Capacitor Android project, `nodejsAndroid` and the `@capacitor/*` plugins removed from the SvelteKit build in a separate change. Total, to parity: about 22-36 agent days, dominated by M3b.

## First milestone, concretely

M1 is the first one built. The first pull request inside it is the contract and crypto module, because every later screen depends on it and it is testable without a UI:

1. `android-native/` skeleton: Gradle wrapper, `libs.versions.toml` copied from OhMyShift, modules `core:model`, `core:crypto`, `core:network`; no UI.
2. `core:crypto` with Lazysodium: `deriveLoginHash`, `deriveDecryptionKey`, `openMasterKey`, `secretbox`/`open`, `sealOpen`, `rowKey`; golden vectors produced by a script that uses `libsodium-wrappers-sumo` from `materialious/node_modules`, committed as JSON.
3. `core:network`: `GET /api/config`, public salts, login, `me`, logout, keyValue get/put, the session-bearer rule with a Kotlin port of its tests.
4. The contract job in CI against the fork's own image.

Then the profile layer, the picker and the feed on top of it.

## Evidence and open questions

Sources:
- LibreTube v32.0 release notes (SABR, UMP parser, SABR client, PO token commits): https://github.com/libre-tube/LibreTube/releases
- NewPipe, "Coordinating efforts on SABR implementation": https://github.com/TeamNewPipe/NewPipe/issues/12248 (still open, last event 2026-12-08; references `googlevideo`, `yt-sabr-shaka-demo`, SmartTube)
- yt-dlp PO token guide (tokens are per client and bound to the video id): https://github.com/yt-dlp/yt-dlp/wiki/PO-Token-Guide
- PipePipe documentation on its SABR implementation: https://priveetee.github.io/Docs-PipePipe/developer-guide/sabr-origins.html
- This repository's own measurements: [FORK](./FORK.md), "Playback path" and "Playback token: what was measured".

Open questions for the owner:

1. Guest on a gated instance (see Question 2).
2. `minSdk` 31 or lower: which devices must the app run on?
3. Cutover under `us.materialio.app` as an in-place update, or leave both installed for good?
4. Is the Android local downloads design (2026-12-07) part of parity or a separate item?
5. Is a keystore backup in place for this fork's signing key?

## Spike result: native SABR on the JVM (2026-12-10)

Code: `android-native/` (`core:network`, `playback:sabr`, `tools:sabr-probe`). The `app` module (Media3 wiring) is not built yet.

Result: PASS, on one real video (a 10 minute public video, itags 140 audio and 136 video, direct path).

| Run | Requests | Audio contiguous | Video contiguous | Stream protection |
|---|---|---|---|---|
| Downloader (as fast as the server answers) | 14 | 5:19 | 5:09 | 1 throughout |
| Paced like a player (playhead follows the wall clock, 20 s readahead, 5 min of real time) | 19 | 349 s | 335 s | 1 on all 19 answers |

No `sabr.media_serving_enforcement_id_error`, no gaps or overlaps, and ffmpeg decodes the saved files without errors. The paced run is the one that matters: status 1 holds past the 65 s after which a pending token would stop serving media. The token was never refreshed (`tokenGeneration=0`).

Live loads used: 2 recorded in the budget log, and 4 real `/player` requests (3 failed proxy attempts, 1 direct). The 8 loads of the run budget were not exhausted. The emulator was not used.

### Decisions and findings

1. **Wire format is a byte-for-byte port.** The request encoder matches the golden bytes generated by googlevideo 5.1.0 (MIT, the port source). Zero and false fields that the TypeScript client sets must be written too.
2. **The `n` challenge is required for the SABR URL**, not only for classic format URLs. Without the solved `n` the first POST is a 403. The spike solves it with a node crutch (YouTube.js analyzer on `base.js`), which does not exist on a phone. Options for M3, in order of preference: a backend endpoint (`/api/nsig`, the backend already carries the JS stack and a cache per player id), or an embedded engine (Rhino) with a Kotlin port of the extraction. Blocker for production, not for the spike.
3. **Login needs the altcha captcha** on this instance (earlier assumption: none). Solved natively: PBKDF2/SHA-256, password = 16 byte nonce followed by a big-endian counter, about 1 s multithreaded. Argon2id (libsodium parameters, 1 GiB) is done with BouncyCastle and verified against libsodium output. The whole sign-in takes about 13 s on the workstation; the 1 GiB Argon2 will be heavier on a phone and needs measuring.
4. **Direct versus proxy.** The `/player` request through the backend proxy returned `LOGIN_REQUIRED` until the Innertube session was built the way YouTube.js builds it (`/sw.js_data`, `/youtubei/v1/config` for the config hashes, player id from `/iframe_api`, `signatureTimestamp` from `base.js`). The proxy path is still unverified after that fix; the pass is on the direct path. The signed URL is bound to `ip=`: the player request, every SABR request and the PO token must leave from one egress.
5. **PO token** comes from `POST /api/poToken` on the backend, bound to the video id, in about 0.7 to 1 s. The server time zone must be Europe/Rome (deployed).
6. **Failure handling** is covered by 17 scripted tests with a fake clock: backoff doubling from 500 ms capped at 5 s, redirect, fallback host after an I/O error, reload after an expired address, stop after two consecutive 403s, stall detection, and `LOGIN_REQUIRED` returned at once instead of retried (retries on it burned requests during the spike).
7. **Format choice** prefers stereo AAC, no voice boost, original track, and 30 fps H.264 at 720p or below; the first run picked surround and 60 fps.
8. **LibreTube licence.** LibreTube is GPL-3.0. GPLv3 section 13 allows combining GPL-3.0 code with AGPL-3.0 code, so reuse in this AGPL-3.0 fork is legally possible. Nothing was copied: the port source is googlevideo (MIT) and the fork's own TypeScript; LibreTube stays a reference to read.

### Tests

    cd android-native
    ./gradlew :playback:sabr:test :core:network:test --max-workers=1     # 42 tests, 0 failures

Covers: wire golden bytes, UMP reader (split chunks, 5 byte varints), URL handling (signed query untouched), the request loop, Argon2id against libsodium, the Innertube session request, and recorded fixtures (`playback/sabr/src/test/resources/fixtures/bbb`: a scrubbed player response and the first UMP answers, with no visitor data, signature, PO token or bearer).

Probe, for a manual re-run (uses live loads; budget file `~/.materialious/sabr-probe-loads.log`, 4 per hour):

    tools/sabr-probe/build/install/sabr-probe/bin/sabr-probe run <videoId> --direct --paced --minutes 5 --web-dir <materialious web dir>

### Next steps

- M3: the `n` solver (backend endpoint or embedded), then verify the proxy path for `/player` and a SABR run that stays on one egress.
- M3: wrap `playback:sabr` in a Media3 `MediaSource` (two tracks fed from `SegmentSink`, seek via a new request at the target time) and check mid-session seek, quality switch and token refresh on a video longer than 6 hours of address validity.
- M1: `core:network` is ready for sign-in, config and PO token; measure Argon2id 1 GiB on a low-end phone before fixing the sign-in UX.

## Media3 integration and backend `n` solver (2026-12-10)

### `n` challenge: `POST /api/nsig`

The backend solves it, so the phone needs no JavaScript engine. `materialious/shared/src/nsig.ts` (route `src/routes/api/nsig/+server.ts`) takes `{playerId, n: string[]}` and answers `{solved: {<n>: <solved>}, signatureTimestamp}`.

- It fetches `https://www.youtube.com/s/player/<id>/player_es6.vflset/en_US/base.js` (the id must be 8 hex characters, so the host and path are fixed), extracts the `n` function with YouTube.js's own `JsAnalyzer`/`JsExtractor` and `nsigMatcher` (the code the web client runs), and keeps up to three extracted scripts in memory.
- The extracted script is YouTube's code, so it runs in a fresh `node:vm` context with a 5 s limit and no `process`. The existing download path evaluates it with `new Function`; this endpoint does not.
- Authenticated like `/api/poToken` (a session when `requireAuth`). `n` may be empty: the answer then only carries `signatureTimestamp`, which saves the phone the 2.7 MB script download.
- Tests (`shared/test/nsig.test.mjs`, 7): extraction and solving on a small fixture shaped like the real script, no-function error, a spinning loop is cut off and `process` is unreachable, one fetch per player id and only from youtube.com, a failed fetch is not cached, request validation, and (with `NSIG_REAL_PLAYER=<base.js>`) the real script. On the saved real script the endpoint's value equals the node crutch's.
- **Needs a server deploy** (not done). Until then the debug app and the probe use a loopback stand-in with the same handler: `tools/sabr-probe/support/nsig-server.mjs`, pointed at with `MATERIALIOUS_NSIG_URL` (probe) or `-PnsigUrl=` (app build).
- The node path stays in the probe only (`--nsig-node`).

### Proxy path and egress: decided, everything through `/api/proxy`

One probe run with `/player`, the SABR POSTs and the PO token all through the backend proxy, with the YouTube.js-like session (`/sw.js_data`, `/youtubei/v1/config`, signature timestamp), `n` from `/api/nsig`: `/player` OK on the first call (1 load), status 1 on all 10 answers, audio 139.8 s and video 113.6 s contiguous in a 90 s paced run, no gaps. The earlier `LOGIN_REQUIRED` came from the incomplete session, not from the proxy. Since the signed address is bound to `ip=` and the answers were 200 (a different egress is a 403), `/player`, the address, SABR and the token share the NAS egress.

Decision: **the app never talks to YouTube or googlevideo directly; only to the Materialious backend.** One egress, no phone-side bot signals, and the app needs no YouTube TLS or header handling. Cost: all media bytes cross the NAS (measured bursts of 3 to 4 MB per answer, fine on the LAN, to be checked over a mobile link). The direct path stays in the probe (`--direct`) as the comparison.

### Media3 design (module `app`, package `it.micheledg.materialious.app.playback`)

SABR answers one request with audio and video interleaved and wants to be told what the player holds, so it does not fit a per-track byte pull. Pieces:

- `SabrSession`: one thread (the pump) runs `SabrClient.step()` and files segments per track. Readers take them in order and block when empty. The pump asks for more only while less than 30 s are buffered ahead of the playhead, which the player reports every 500 ms, and stops above 64 MB queued. A seek outside what the player holds, or a quality switch, starts a new epoch: the queue is dropped, the request in flight is cut short (`SabrClient.abortRequested`), and `SabrClient.seekTo` / `switchVideo` make the next request ask from the new time (session state, cookie and initialized formats are kept, like a player's own seek). Readers of an older epoch fail with `EpochSupersededException`.
- `SabrDataSource`: one track as a fragmented MP4 stream of unknown length: the container header once per media source, then the segments. Its positions encode a time (`time_ms << 36 | byte offset`), because segments are fetched by time.
- `SabrMp4Extractor`: stock `FragmentedMp4Extractor` with a seek map that names those positions and the player's duration. Without it the stream is unseekable and Media3 restarts at 0 on every seek.
- `SabrMediaSource`: audio and video as two `ProgressiveMediaSource`s in a `MergingMediaSource`. `setContinueLoadingCheckIntervalBytes(Int.MAX_VALUE)` is required: with the default 1 MiB, Media3 parks the video loader mid-segment and the merged load control never resumes it while the audio loader waits for the pump (a deadlock seen on the emulator at 10.8 s).
- `VideoLoader`: session, `/api/nsig`, `/player` (retries only "OK without streams"), format choice (H.264 and AAC in MP4 only: the extractor is the MP4 one), `n`, PO token, reloader for server-requested reloads (not exercised live). Quality switch: `SabrSession.switchVideo` then a new source from `SabrMediaSource.create(..., generation)` resumed at the playhead.
- PO token refresh is `PoTokenSession` from `playback:sabr` (status 2/3 handling, cooldown); the glue only supplies the minter, so refresh is covered by that module's tests, not by a Media3 run.

Stock Compose only: `PlayerSurface` from `media3-ui-compose`, `OutlinedTextField`, `Button`, `Slider`, `FilterChip`. Material 3 Expressive is not applied: `MotionScheme.expressive()` is internal in the Material 3 1.4.0 the BOM resolves; it comes with 1.5 (needs compileSdk 37 and AGP 9.1).

### Tests

    cd android-native
    ./gradlew :playback:sabr:test :core:network:test :app:testDebugUnitTest --max-workers=1
    cd ../materialious/shared && npm test        # 43 tests, with NSIG_REAL_PLAYER also the real script

`app` tests (13): the session against a fake googlevideo that serves real fMP4 (ffmpeg test pattern and sine, 10 s, five 2 s segments per track, in `app/src/test/resources/fixtures/fmp4`) framed as UMP and split into parts: order, readahead pause and resume, seek epoch and kept headers, repeated seek, quality switch, failure to IOException, close frees a blocked reader; the data source; and (Robolectric) the extractor with a real seek, which yields 100 more samples starting at exactly 6 s and no second header. The recorded SABR fixtures of `playback:sabr` carry cut media (33 bytes), so they cannot feed a decoder; the fMP4 fixtures are generated instead.

### Emulator run (Windows AVD `medium_phone`, API 36, 2 GB, software GL)

- Debug APK: `android-native/app/build/outputs/apk/debug/app-debug.apk` (41 MB).
- Playback through the backend proxy and `/api/nsig` stand-in: 720p H.264 and AAC played from 0:00 to 1:49 continuously, a slider seek far outside the buffer to 8:15 landed on the right scene (credits), a switch from 720p to 480p at 8:20 resumed at the same position with the lower resolution, 8:45 reached. Stream protection status 1 on every answer (about 20 SABR requests), no player error.
- **Not a live `/player` load.** The emulator's own `/player` call answered `LOGIN_REQUIRED` once (the NAS egress had just served the probe load; four loads were already in the hourly budget), after which the run replayed the `/player` response saved by the probe's proxy load (debug builds only, `player-<id>.json` in the app files; the PO token, `n` and every SABR request were live). The in-app `/player` path therefore still needs one successful run.
- **Sign-in on the device was not exercised**: typing the password through `adb input` breaks on shell characters, so the run used a session token. The 1 GiB Argon2id will not fit the emulator's 576 MB heap; this stays the M1 risk (Quick Connect avoids it).

### Loads used in this run

2 live video loads: the proxy probe (succeeded) and the emulator's own (`LOGIN_REQUIRED`). The emulator playback used none.

### Next steps

- ~~Deploy the server with `/api/nsig`; drop the stand-in and the `nsigUrl` build property.~~ Done in M3 (below).
- One in-app `/player` run when the budget allows; then compare `LOGIN_REQUIRED` rates between probe and app (they send the same requests).
- Pump and ExoPlayer start a throwaway epoch at 0 before the first seek or the resume position; harmless but wasteful, fix by passing the start position to the sources.
- Test a video longer than the 6 h address validity (reloader), a token refresh under Media3, and Opus/VP9 (needs a Matroska extractor wrapper).
- Argon2id 1 GiB on real phones; Quick Connect receiving side.

## M3: the player module (2026-12-10)

Code: `android-native/feature/player` (package `it.micheledg.materialious.player`). The Media3 glue moved out of `app` (`SabrSession`, `SabrDataSource`, `SabrMediaSource`, extractors, `VideoLoader`); `app` keeps only a prototype shell that calls `PlayerScreen`.

### What the app shell must wire

1. **Dependency and manifest.** `implementation(project(":feature:player"))`. The library manifest adds `PlaybackService` (media playback foreground service) and the permissions `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_MEDIA_PLAYBACK`, `POST_NOTIFICATIONS`, `WAKE_LOCK`. The host activity declares `android:supportsPictureInPicture="true"`, `android:resizeableActivity="true"` and `android:configChanges="orientation|screenSize|screenLayout|smallestScreenSize|keyboardHidden"` (a rotation or the picture-in-picture resize must not restart the video). Ask for the notification permission once at shell level (Android 13+); without it playback works and only the notification is hidden.
2. **The call.** `PlayerScreen(videoId, environment, modifier, startPositionMs, onBack, below)`. `below` is drawn under the 16:9 video (title, description, comments). In landscape or full screen the video fills the composable, so the shell must give it the whole window (hide its bars while the player is on screen). Leaving the composition (back) stops playback; sending the app to the background does not.
3. **The environment**, one per opened video, built from the active profile:

        PlayerEnvironment(
            backend = BackendClient(url, sessionToken),            // /api/proxy, /api/nsig, /api/poToken
            captionRules = CaptionRules.fromJson(keyValue["captionRules"]),
            chapters = null,                                       // or Invidious chapters; null reads the description
            fallback = FallbackResolver { id -> ... },             // optional: Invidious/companion stream
            onProgress = { id, positionMs, durationMs -> ... },    // history, about every 10 s and on pause/stop
        )

   `fallback` returns a `FallbackStream(url, ManifestKind.HLS|DASH, viaProxy)` and is asked only when the SABR load fails (not for a refused sign-in). `viaProxy = true` sends the manifest and every segment through `/api/proxy`.
4. **`captionRules`** is a per-profile keyValue key (the web app shares the name). The settings screen reads and writes the string with `CaptionRules.fromJson` / `toJson`; the player never writes it. Unreadable or missing means the defaults. Shape:

        {"version":1,"rules":[
          {"videoLanguage":"it","captions":"off"},
          {"videoLanguage":"*","captions":"on","language":"en","prefer":"uploaded","translate":true}
        ]}

   The first rule whose `videoLanguage` matches the spoken language of the video decides (`*` matches all; a region suffix is ignored; the spoken language is the language of the automatic caption track, else the original audio track). `captions` is `on` or `off`; `language` is the language to show (default `en`); `prefer` is `uploaded` (captions somebody wrote, then automatic) or `auto`; `translate` machine-translates another track when none exists in `language`. The default is the two rules above: Italian video, no captions; anything else English, uploaded before automatic. The caption button in the player overrides the rule for that video only.
5. **Debug replay** is optional: `PlayerEnvironment.replay/saveReplay/recordFixture` let a debug build keep the answer of one live `/player` load in the app's files and replay it, so UI work spends no video load (the prototype shell shows the wiring).

### What works, and how it is built

- **`/api/nsig`** is the deployed backend endpoint; the loopback stand-in, `-PnsigUrl` and `MATERIALIOUS_NSIG_URL` are removed.
- **Start position without a wasted epoch.** `SabrSession(startPositionMs)` makes the first request ask from there. Media3 opens each track at 0 to read the header and then again at the resume position; a track's first open at 0 is read as the start position, and a second open at the same position before any segment was handed to that track rejoins the epoch. Only a repeated seek after data was consumed starts a new one.
- **Containers.** H.264 and AAC through the fragmented MP4 extractor, VP9 and Opus through the Matroska extractor, both wrapped by `SabrSeekableExtractor` (seek map by time). The Matroska extractor must be built with `FLAG_DISABLE_SEEK_FOR_CUES`: the header names a Cues element that SABR never delivers and the default would seek for it. The format ladder has one format per height, preferred codec first (default `avc1` then `vp09`; AV1 is not played).
- **Quality.** Auto steps by the throughput the SABR answers measure (`ThroughputEstimator`, `AutoQuality`): down at once when the network cannot carry the format or the buffer is under 8 s, up one rung after 20 s of buffer and at most every 30 s. A manual height is a `SabrSession.switchVideo` and a new source resumed at the playhead.
- **Fallback to a manifest.** A player response without SABR formats (post-live, premiere) or a live video plays its HLS (else DASH) manifest through `ResolvingDataSource`, which sends every request through `/api/proxy` with the bearer. If the whole SABR load fails and the environment has a `fallback`, that stream plays. Quality selection is not offered on manifests.
- **Errors.** `PlayerFailure` kinds (bot check, unavailable, sign-in, network, other) become a panel with a title, the reason and, when retrying can help, "Try again". One automatic reload per two minutes on a player error (new addresses, same position). PO token refresh, SABR redirects, backoff and reloads are the `playback:sabr` client's (unchanged, covered by its tests).
- **Controls** (stock Material 3 on Media3 `PlayerSurface`): tap toggles, double tap on the left or right half jumps 10 s, hold plays at 2x until release, fullscreen (landscape), speed 0.25x to 2x, captions button, chapter title under the seekbar with a gap in the track at each chapter start, tap on the title opens the chapter list, previous and next chapter buttons (previous restarts the chapter after 3 s, else goes back one). Text over the video follows the system font up to 1.3x.
- **Background and session.** One `ExoPlayer` per process in `PlaybackController`; `PlaybackService` (a `MediaSessionService`) gives it the media notification and lock-screen controls; audio focus and becoming-noisy handling are on; seek increments are 10 s. Picture in picture: auto-enter while playing, plus a button.
- **Captions.** Automatic captions (`json3` with word timings; `srv3` is also parsed) roll like YouTube's: words appear as they are spoken, two lines at most, the oldest scrolls off, a 2.5 s silence starts a fresh paragraph. Uploaded captions show whole cues. The timed text of automatic captions answers an empty body without a playback token; the controller retries once with `&pot=...&c=WEB` (measured on 2026-12-10).

### Tests

    cd android-native
    ./gradlew :feature:player:testDebugUnitTest :core:network:test :playback:sabr:test --max-workers=2
    ./gradlew :feature:player:recordRoborazziDebug --max-workers=2     # re-record shots/ (a deliberate step)
    ./gradlew :feature:player:verifyRoborazziDebug --max-workers=2

`feature/player` has 97 tests: session (start position, rejoin), MP4 and WebM extractors, loader on saved responses, caption parser, timeline and rules on synthetic and recorded fixtures, chapters, auto quality, failures, Compose controls on a fake `SimpleBasePlayer`, Roborazzi. Shots are in `feature/player/shots/` (controls, captions, chapter sheet, settings, quality, error; light, dark and 2x font).

### Loads used

One live `/player` load in the app (the 3Blue1Brown neural-network video `aircAruvnKk`, 18:40, 12 chapters in the description, uploaded and automatic English captions, 30 audio languages), logged in `~/.materialious/sabr-probe-loads.log`. Everything after it replayed the saved response (live PO token, nsig and SABR, no `/player`).

## M1 result: shell, sign-in, multi-user, feed (2026-12-10)

Code under `android-native/app` (UI, profiles, data) and `android-native/core/network` (account and Invidious clients, libsodium formats on BouncyCastle).

**Sign-in.** Quick Connect receive is the only sign-in in M1: the app asks the backend for a code, the user types it under Settings, Account, Quick connect on a signed-in device, and the app opens the sealed `{token, masterKey, username}` it polls for. Password sign-in is hidden. Argon2id measured on the emulator with BouncyCastle (192 MiB heap): 2 passes / 64 MiB takes 5.5 s; 3 passes / 256 MiB and 4 passes / 1 GiB (the web client's sensitive profile) both fail with OutOfMemoryError. Password sign-in therefore waits for native libsodium (Lazysodium) and a spike in M2; there is no 2FA path until then.

**Multi-user.** A profile is server URL + username. The registry is a JSON file; the token and master key live in Keystore-backed AES-GCM blobs, one alias per profile. Each profile has its own OkHttp client, Room database and feed controller, built as a `ProfileScope` and swapped in-process by `AppContainer`, so switching needs no restart and no credentials. A picker shows at launch when there is more than one profile. An optional per-profile PIN (PBKDF2-SHA256, 120k iterations, salt; device-only; three wrong tries add a 30 s wait) gates the switch. Removing a profile erases its secrets and database. Adding the same server and username again refreshes the existing profile.

**Settings sync.** Read from keyValue per key (no batched endpoint on main; 404 = unset): authToken (the Invidious link), invidiousInstance, darkMode, hideShorts, region, displayThumbnailAvatars.

**Feed.** `GET /api/v1/auth/feed` with `X-Invidious-SID` only: the gate passes `Authorization` on to Invidious on that path, which rejects a Materialious bearer. The household instance returns the unwatched videos under `notifications` and `videos` empty, and labels every item `shortVideo`, so the client merges both lists and treats an item as a short only when it is labelled so and lasts at most 180 s.

**Known gaps.** Navigation labels truncate at font scale 2.0; the avatar menu popup ignores the font-scale override in Roborazzi shots; Expressive motion is internal in Material3 1.4.0, so the stock theme is used; the feed pages by number rather than Paging 3 and has no Room cache; tab switching resets scroll.

## Integration: M1 shell and M3 player in one app (2026-12-10)

Branch `feat-native-app` = `feat-native-m3` + a merge of `feat-native-m1`. One installable app, `it.micheledg.materialious` (debug builds keep the `.debug` suffix).

**Merge decisions.** M1 owns `app` (shell, navigation, profiles, feed, tests under `app/src/test`); M3 owns `feature/player` and `playback/sabr`. M1's prototype `PlayerScreen`/`PlayerViewModel` and the old `app/playback` code are gone; `core/network` is one module (M1's account and Invidious clients next to M3's `BackendClient` changes). Roborazzi is 1.81.0 (M3's), the version catalog is the union of both.

**Wiring (all in `app`).**
- `ui/Watch.kt`: a tap on a feed card pushes `WatchKey`; `WatchHost` builds a `PlayerEnvironment` from the active `ProfileScope` (its `BackendClient`, `captionRules` from the synced key of that name, `defaultQuality` as the format ceiling) and calls `PlayerScreen`. The environment is rebuilt per profile, so a switch never reuses another profile's session.
- `SyncedSettings` gained `defaultQuality` and `captionRules`; `ProfileScope.refreshSettings` reads them with the other keys.
- The bottom bar is hidden while the player is up (the player gets the whole window); back pops the watch destination, and inside the player it first leaves full screen.
- `MainActivity` keeps M1's manifest flags (`supportsPictureInPicture`, `configChanges`) and asks for `POST_NOTIFICATIONS` once on Android 13+. `PlaybackService` and the media permissions come from the `feature:player` manifest.
- Debug builds only: `DebugReplay.kt` saves and replays one live `/player` answer (a test run then spends no video load).
- M1 open list: the bottom bar shows icons only (with content descriptions) from font scale 1.5, and the feed grid state is hoisted above the tab switch, so scroll survives tab changes and a visit to a video.

**Release build.** `app` has a `release` type with R8 and resource shrinking (`app/proguard-rules.pro`). Gradle never sees the key: `android-native/bin/sign-release.sh` builds `assembleRelease`, then zipaligns (16 KB) and signs with `apksigner` using `~/.materialious/android-release.env` (alias and passwords, sourced with `set -a`) and `~/.materialious/android-release.jks`, as `fork-android.yml` does for the Capacitor app. Output: `app/build/outputs/signed/materialious-native.apk`. CI builds `assembleRelease` unsigned to keep R8 honest.

**Live check on the emulator (release APK, 2026-12-10).** Quick Connect sign-in (approved from the web app), live subscriptions feed, a second profile added the same way with its own feed, switch between the two without credentials, PIN on one profile (wrong PIN reports the tries left, the right one unlocks), scroll kept across tabs, opening a video shows the player with a live `/player` request, back returns to the feed. Both `/player` loads were answered with "YouTube is checking this connection" (bot check from the NAS egress, the same answer M3 saw on its emulator run), so **live playback, PiP and background audio were not verified in this build**; they were verified by M3 on a debug build replaying a saved response. Next step for whoever has load budget: one load from a phone on the household network.

**For M2 (rebase).** M2 branched from M3, so it already has `feature/player` and no `app` shell. Rebase onto `feat-native-app`: new feature modules go in `settings.gradle.kts` and `app/build.gradle.kts` (one line each); screens plug into `ui/AppRoot.kt` (`TabKey` tabs, `entry<...>` for channel, playlist and so on) and `ui/Shell.kt` (`TabScreen`); the watch screen is `WatchHost` and its `below` slot is where video details and comments go; history progress goes into `PlayerEnvironment.onProgress` in `playerEnvironment()`. Expect conflicts only in `settings.gradle.kts`, `libs.versions.toml` and `app/build.gradle.kts`.

## M2: search, channel, playlists, history, watch details (2026-12-10)

Branch `feat-native-m2b` = `feat-native-app` + a merge of `feat-native-m2` (the stopped M2 work, committed as is). Kotlin, Compose, stock Material 3, minSdk 31, EN and IT strings, no explanatory copy.

**Modules.**
- `core/data` (JVM): `InvidiousApi` (search, suggestions, channel, channel tabs, video, comments, playlists, subscriptions) and `AccountApi` (history, playlists, subscriptions on the encrypted backend), repositories choosing the Invidious link or the account like the web client, Paging 3 sources (`numberedSource`, `continuationSource`, `chunkedSource` for the related list), recorded fixtures as test fixtures. `MasterKeyCipher` seals fields with `crypto_secretbox_easy` and hashes row ids with keyed BLAKE2b exactly as `encryption.ts` does (the row-key vector was made with BLAKE2b, key 0..31, 32 bytes).
- `core/ui`: `VideoCard`, `VideoListItem` (thumbnail, length, progress bar, title, channel, views and publish date, overflow menu with add to playlist, share, go to channel and per-screen extras), channel and playlist rows, `PagedGrid` (rows on a phone, a 300 dp adaptive grid from a medium window or at font scale 1.5 and up, footer spinner and retry, one empty state), problem and loading states, and the Roborazzi helpers (`shootAllLooks`: light, dark, font 1.3, font 2.0 plus a contact sheet).
- `feature/search`: field with suggestions, type, date, duration and sort filters, paged results (videos, channels, playlists).
- `feature/channel`: banner, identity, subscribe (optimistic, rolled back on refusal), tabs Videos, Shorts, Live, Playlists, About, sort chips, paging by continuation token.
- `feature/playlists`: library of both stores (Materialious account and the linked Invidious account), create, rename (Invidious only), delete, page with remove, and the "Save to" sheet (tick adds, untick removes, create and add).
- `feature/history`: paged list with progress bars and "watched" times, remove one, clear all with a confirmation.
- `feature/watch`: below the player in portrait: title, views and date, channel row with subscribe (its own line at font 1.5 and up), likes, share, save, expandable description, a comments row that opens a sheet with paged comments and Top/Newest, and the related videos paged in chunks of 12 with dates.

**App wiring.** `ProfileScope.dataServices(settings)` builds the services of a profile (same Invidious instance and link as the feed, region and language as query parameters). `TabScreen` shows `SearchRoute`, `PlaylistsRoute` and `HistoryRoute`; `AppRoot` has `entry<ChannelKey>` and `entry<PlaylistKey>` with a back bar and `WatchKey` hosts the details through `PlayerScreen(below = ...)`. A related video replaces the current watch destination (one player at a time); opening a channel from the watch page leaves the player, so back reloads the video (a live `/player` load unless replaying). The feed uses the shared card. History: `WatchHost` hands the video reference to `ProgressRecorder` when the details load; it adds the video to the history and `PlayerEnvironment.onProgress` (every 10 s and on pause) updates the progress. Debug builds accept `-PidSuffix=.m2` to install next to another debug build.

**Settings.** `watchHistoryEnabled` joined the synced keys (default on).

**Tests.** `./gradlew :core:network:test :core:data:test :core:ui:testDebugUnitTest :feature:search:testDebugUnitTest :feature:channel:testDebugUnitTest :feature:history:testDebugUnitTest :feature:watch:testDebugUnitTest :feature:playlists:testDebugUnitTest :app:testDebugUnitTest --max-workers=2`, all green. View model tests run on the fixtures with fake APIs. Shots: `recordRoborazziDebug` per module writes `shots/` (phone and tablet, light, dark, font 1.3 and 2.0); the contact sheets are in each module's `build/sheets/`.

**Open.** The feed still has its own list client in `core/network` (`InvidiousClient`) next to `core/data`; merging them is a refactor. History resume position is not applied when reopening a video. Replies of a comment are counted, not expanded.

## Sign-in, retry and fullscreen fixes (2026-12-10)

### Password sign-in
- Lazysodium (libsodium `crypto_pwhash`, Argon2id 1.3) with the web parameters: login hash 4 passes / 1 GiB, decryption key 2 passes / 64 MiB. The master key is opened with `secretbox_open`. Keys are derived once, kept for the two-factor step and wiped.
- Measured on the 4-cpu, 2.5 GB emulator: 64 MiB 1.0 s, 256 MiB 2.9 s, 1 GiB 11.6 s, peak RSS 1.23 GB. 1 GiB runs. Under heavy host contention (load 12, another app running) the same sign-in took 24 s for the keys plus 140 s for the captcha proof of work, so the proof-of-work timeout is 240 s. A phone is much faster.
- Flow: public user lookup, captcha (altcha, solved natively), `POST /api/user/login`; 401 `two_factor_required` opens the six-digit prompt, 404 means wrong credentials, 400 means captcha refused.
- The sign-in screen has a stock segmented Code/Password switch, only when both methods exist. The quick-connect code is one monospace line with a Share action (code only: the web has no approval URL that prefills it). The web copy says "another device" (branch `fix-qc-copy`).

### Player
- Load retry: up to 3 tries with 1.5 s and 4 s backoff, each retry with a fresh PO token and new visitor data, progress shown, position kept.
- Playback errors: network errors resume after 1/2/4 s; a dead SABR session or repeated failure reloads, at most once per 120 s. A default-network callback evicts the connection pool and cancels in-flight proxy calls on a network change.
- Portrait: 16:9 video on top, details slot below. Landscape or the fullscreen button gives immersive fullscreen with fit; pinch toggles fill. Back or rotation exits (`FullscreenPolicy`).
- Emulator check: wifi off and data on mid-playback keeps buffering with no player error, and a seek afterwards works.

## Integration of M2 and the fixes (2026-12-11)

`feat-native-app` = `feat-native-m2b` (fast-forward) + `feat-native-fixes` (one conflict, in this file only; the code merged cleanly). The feed bar is the Materialious mark, search and avatar; the watch page is the player on top with M2's details below in portrait, and the fixes' fullscreen in landscape.

**Gates.** All module unit tests, the Compose UI tests and `verifyRoborazziDebug` pass; `assembleDebug` is green. Shots re-recorded on purpose: the feed and avatar menu (shared card with overflow menu), channel (Share next to Subscribe), playlist page (Share), history (the clock is pinned to noon so "Watched <date>" no longer moves with the run). `lintDebug` stops on 80 `UnsafeOptInUsageError` in `feature:player` (Media3 `@UnstableApi`), present before the merge; its one `NewApi` error was real and is fixed below.

**Bugs found on the emulator and fixed.**
- Network change crashed the app: `BackendClient.onNetworkChanged` closed pooled TLS sockets on the main thread (`NetworkOnMainThreadException`). Eviction now runs on its own thread.
- Every `DELETE` to the account backend answered 403 (SvelteKit's form-CSRF check treats a body-less request without a content type as a form): remove from playlist, delete playlist, remove from history, clear history, unsubscribe, logout. Empty bodies now carry `application/json`.
- `URLEncoder.encode(s, Charset)` and `URLDecoder.decode(s, Charset)` need API 33; minSdk is 31. Replaced with the charset-name overloads in `core:network`, `core:data`, `playback:sabr` and `feature:player` (the JVM modules are not linted, so this had been invisible; it would have broken the username lookup and every proxied URL on Android 12).

**Open links and shared text (`app/link/YouTubeLink.kt`).** `MainActivity` (single task) takes `VIEW` on https for `youtube.com`, `www.`, `m.`, `music.`, `youtu.be`, `youtube-nocookie.com` (`/watch`, `/shorts/`, `/live/`, `/embed/`, `/v/`, `/playlist`, `/@handle`, `/channel/`, `/c/`, `/user/`) and `SEND text/plain` containing such an address. The parsed link waits in `AppController.link` until a profile is open, so with no profile the sign-in comes first. `t`/`start` (`42`, `1m30s`, `1h2m3s`) becomes the start position; a video with `list` opens the video; a playlist opens the playlist page; handles, `c/` and `user/` are resolved through Invidious `resolveurl`. Android cannot verify `youtube.com` for an app, so such links reach the app through the chooser or after "Open supported links" is enabled for it in system settings.

**Sharing (`ShareLinks`).** Video, channel and playlist share the plain YouTube address (`/watch?v=`, `/channel/`, `/playlist?list=`); `ShareLinks.video(id, atSeconds)` also builds the `&t=` form for a future "share at current time" in the player overflow, which does not exist yet. Account-backed (private) playlists have no public address and no Share.

**Emulator run (Windows AVD `medium_phone`, API 36, debug build, 2026-12-11).** Password sign-in of the e2e account (keys 10 s, login 132 s with the captcha; one earlier try timed out at 240 s on an idle host); feed bar; search to channel to watch; portrait layout with the details below; fullscreen button to landscape (pillarboxed 4:3 and 16:9 sources, not stretched) and back; `https://youtu.be/<id>?t=42` opens at 0:42; wifi off and on during playback keeps going after the fix; history lists the watched videos with progress bars; a private playlist was created, a video added from the history menu, removed, and the playlist deleted. Not verified: pinch zoom (adb cannot send two fingers), code sign-in approval (no browser available to approve from; the code screen and the share sheet do open).

**Open.** After deleting a playlist or removing its last video the Playlists tab shows the old row and count until the tab is reopened. Reopening a video from the history does not resume at the saved position (already listed as open).

## M4: settings (2026-12-11)

`feature/settings` is reached from the avatar menu (Settings). Pages: Account (profiles, switch, add, sign out, PIN set/change/remove), Playback, Captions, Appearance, Content, About (version, licences, copy diagnostics). Phones show the page list then one page; windows of 720 dp or more keep the list on the left.

### Storage
- Values the web also syncs use the same keyValue keys and text forms and travel through `POST /api/user/keyValue/<key>` sealed with the master key (`SyncedSettings.encrypt`): `defaultQuality`, `autoplayNextByDefault`, `defaultPlaybackSpeed`, `savePlaybackPosition`, `captionRules`, `subtitleSettings` (the background merged into the object the web wrote, other fields kept), `sponsorBlock`, `sponsorBlockDisplayToast`, `deArrowEnabled`, `deArrowTitlesOnly`, `darkMode` (written when Light or Dark is picked). They are cached in the per-profile Room `setting` table and written there first; a failed push keeps the local value, like the web. Refresh now reads all keys with `GET /api/user/keyValue` and falls back to per-key reads on 404/405.
- Device-only values (theme choice incl. System, dynamic colour, start tab, background play, picture in picture) live in a Preferences DataStore per profile (`files/local-settings/<id>.preferences_pb`, deleted with the profile).
- `captionRules` is the web shape `{"v":1,"rules":[{match,action,lang}]}` (docs/CAPTIONS.md in the web repo). The native player used to read a different shape, so web rules were ignored; `CaptionRules.fromJson/toJson` now map to the web shape through `CaptionRulesDocument` (core:network), and the default no longer machine-translates, as on the web.

### Applied by the player
Everything the settings store reaches the player (see "Final batch" below): theme and dynamic colour (live), start tab, default quality, caption rules, caption size and background, default speed, autoplay next, background play, picture in picture, SponsorBlock, DeArrow, resume from history and recording of progress (`savePlaybackPosition`; Watch.kt waits up to 2.5 s for the history entry).

### Tests
Unit: `CaptionRulesDocumentTest` (web vectors, encrypted round trip, keyValue routes), `SettingsStoreTest` (save, sealed push, batch refresh, per-profile isolation), `SettingsMappingTest` via the store test, `ResumeTest`. Compose: `SettingsScreensTest`. Roborazzi: `phone-settings-*` and `tablet-settings-*` in `feature/settings/shots`, four looks each (light, dark, font 1.3, font 2.0). Dialogs with a text field cannot be driven in Robolectric (the cursor blink never idles), so the PIN and rule dialogs are covered by pure checks and the add/delete paths.

## Final batch before release (2026-12-11)

`feat-native-app` = integrated M1 to M3, the fixes, deep links, and `feat-native-m4` (merged with `--no-ff`; conflicts only in `libs.versions.toml`, `Watch.kt` and this file: the watch host now takes the link's start time first, else the history position, else 0).

### Settings the player honours
`PlayerEnvironment.prefs` (`PlayerPrefs`) is built in `Watch.kt` from the synced settings and the device-only ones.
- **Default speed**: applied to every video when it attaches (`PlaybackParameters`), so a speed picked in the previous video does not carry over, as on the web.
- **Autoplay next**: at `STATE_ENDED` the controller calls `PlayerEnvironment.onEnded` once; the watch host opens the first related video of the Invidious details that is not the current one (the list the watch page shows), replacing the watch entry.
- **Caption size and background**: the size is this device's own since 0.5.1 (the synced `subtitleSettings.fontSize` is picked for a television and came out 1.5 times too large on a phone); it and the web's `backgroundOpacity` drive the Compose `CaptionOverlay`; the native player draws its own captions, not Media3's subtitle view, so the style is applied there.
- **Background play off**: leaving the app (`ON_STOP`, not into picture in picture, not a rotation) pauses the video. **Picture in picture off**: no auto-enter and no PiP button.
- **SponsorBlock**: the web calls the SponsorBlock server directly from the browser (no proxy through the backend), so the app does too: `GET <sponsorBlockUrl>/api/skipSegments?videoID=&categories=[...]&actionTypes=["skip"]` with a plain client (no session bearer), the server from the synced `sponsorBlockUrl` (default `https://sponsor.ajay.app`). Categories come from the web's `sponsorBlockCategoriesv2` (`automatic` skips, `manual` offers a Skip action, `timeline` is a seek-bar mark on the web and is ignored); when the account never chose any, `sponsor`, `selfpromo` and `interaction` skip automatically so the switch does something. The playhead is checked every 250 ms; a segment is acted on once per visit. A skip with "Show a notice when skipping" on shows a snackbar "Skipped <category>" with Undo (back to the segment start, not skipped again this visit). Note that the web's toast flag is inverted in its player code (it shows the toast when the setting is off); the native app follows the label of the setting.
- **DeArrow**: same rule as the web (`/api/branding`: first title or thumbnail that is locked, has votes, or is not the original; `>` stripped) for card and row titles and thumbnails in every list and for the watch page title; "titles only" skips thumbnails (the web ignores that flag). Thumbnails use `<thumbnail instance>/api/v1/getThumbnail?videoID=&time=`. Direct requests, four at a time, answers cached for the session. Not done: the title inside the player's top bar still shows the player response title.

### Fixes
- **Playlists tab stale**: `PlaylistRepository.changes` counts every change; the library view model reads again when it moves. `ProfileScope.dataServices` returns the same services while their inputs are unchanged, so the screens share one repository.
- **Resume**: reopening a watched video starts at the saved second (merged from M4; the `t=` of a link wins; the setting off means from the start).
- **Share at current time**: the player's settings sheet has the entry; it opens the share sheet with `https://www.youtube.com/watch?v=<id>&t=<s>`.
- **Start tab**: read synchronously from the profile's small preferences file before the first frame, so no empty frame shows first.
- **Tests**: the history shots used the wall clock for the two newest rows ("In 3 hr." after noon), now relative to the real clock.

### Lint
`lintDebug` passes. `UnsafeOptInUsageError` (83 Media3 `@UnstableApi` uses) is disabled in `feature:player` only, which is the one module that uses those classes on purpose. Real findings fixed: `LocalContext` resource lookups in the player screen, `Uri.parse` to `toUri`. Remaining warning: the media session service is exported on purpose (controllers bind to it).

### Gates (2026-12-11)
All unit and Compose tests (`testDebugUnitTest`, `:core:data:test`, `:core:network:test`, `:playback:sabr:test`), `verifyRoborazziDebug` (re-recorded on purpose: the avatar menu with the Settings item, the history list clock), `lintDebug`, `assembleDebug`, `assembleRelease` (unsigned, `app/build/outputs/apk/release/app-release-unsigned.apk`; signing is `bin/sign-release.sh` by the owner).

### Emulator smoke (2026-12-11, debug build, screenshots outside the repo)
Checked on the emulator: password sign-in, every settings page opens, theme switch applies live, caption size and background visible on a replayed video, default speed 1.5x applied (speed chip and settings sheet), history resume (playback started at the saved second), and "Share at current time" opening the share sheet with `https://www.youtube.com/watch?v=<id>&t=150`. Live YouTube loads used: 0 (replay only).
Not verified on the device: autoplay at the end (the replay has no data near the end; covered by `PlayerPrefsTest`), the SponsorBlock snackbar (needs a video with segments; covered by `SponsorBlockTest`), the Playlists tab refresh (covered by the view model test).
The smoke caught a crash: `DeArrowClient` stored a null in a `ConcurrentHashMap` when a video had no branding. The cache now stores an empty `DeArrowBranding`, with a test.
