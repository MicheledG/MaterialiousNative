# Materialious Native

An **unofficial** native Android client (Kotlin, Jetpack Compose, Material 3)
for a self-hosted [Materialious](https://github.com/Materialious/Materialious)
server, the Invidious front end. It signs in to your server, shows the
subscriptions feed, search, history and playlists, and plays video through its
own SABR player (Media3) with SponsorBlock, DeArrow, captions, a mini player and
picture in picture.

Free and open source (AGPL-3.0). Not affiliated with Google, YouTube or the
Materialious project.

<p align="center">
  <img src="design/shots/m1/feed-phone-light.png" alt="The subscriptions feed, light theme" width="240">
  &nbsp;
  <img src="design/shots/m1/feed-phone-dark.png" alt="The subscriptions feed, dark theme" width="240">
</p>

> **You need your own server.** The app does nothing without a Materialious
> server you can sign in to: it asks for its address the first time and ships
> with none. It is built and tested against the
> [MicheledG/Materialious](https://github.com/MicheledG/Materialious) fork
> of the server; it has not been verified against every upstream release.

## Install

**Android 12 or later**: download `MaterialiousNative-X.Y.Z.apk` from the
[latest release](https://github.com/MicheledG/MaterialiousNative/releases/latest)
on the phone and open it. Android asks once to allow your browser to install
unknown apps.

There is no store listing. The app checks the GitHub releases of this
repository once a day when you open it, and from Settings, About, Check for
updates; when a newer version exists it offers to download the APK in your
browser, and Android's installer updates the app in place. Nothing is
installed without you tapping through.

Step-by-step instructions, checking the download and building from source:
[docs/install.md](docs/install.md).

## Privacy

No telemetry, no analytics, no crash reporting service. Everything the app
keeps stays on the device, and what it syncs goes to your own server. The only
other connections are SponsorBlock and DeArrow lookups when those features are
on, and the update check above, which sends nothing but an anonymous request
for the latest release.

## Build

Needs JDK 21 and the Android SDK (`local.properties` with `sdk.dir`).

    ./gradlew :app:assembleDebug
    ./gradlew testDebugUnitTest verifyRoborazziDebug lintDebug
    ./gradlew :app:assembleRelease        # unsigned, R8 on

Screenshots under `design/shots/` are the approved renders; re-record with
`./gradlew recordRoborazziDebug` and look at the images before committing.

## Releases

Pushing a tag `android-vX.Y.Z` runs `.github/workflows/android-release.yml`: it
runs the tests and the R8 check, builds the release APK, signs it with the
release key held in repository secrets, verifies the signer and the version,
scans the APK for secrets and publishes it with its SHA-256. The version code is
`major * 10000 + minor * 100 + patch`. `bin/sign-release.sh` does the same
signing on the maintainer's machine.

## Docs

`docs/NATIVE-ANDROID.md` is the design and milestone log, `docs/NATIVE-PARITY-*.md`
the audits against the official YouTube app, `docs/NATIVE-BACKLOG.md` what is
left. Launcher icon sources are in `design/icon/`.

## Disclaimer

Materialious Native is an independent project. It is not affiliated with,
endorsed by or sponsored by Google LLC, YouTube or the Materialious project.
"YouTube" and "Google" are trademarks of Google LLC and are used only to
describe what the app works with; no YouTube or Google logo is part of the app
or this repository. You are responsible for complying with the terms of
service of every service you reach through the app, and for the content you
watch. The software comes with no warranty (see the licence).

## Acknowledgements

[Materialious](https://github.com/Materialious/Materialious) (AGPL-3.0,
Copyright Ward Pearce and contributors) is the server this app talks to and the
source of its login and key-wrapping logic and of its logo.
[googlevideo](https://github.com/LuanRT/googlevideo) and
[YouTube.js](https://github.com/LuanRT/YouTube.js) (MIT, LuanRT) are the
reference for the SABR client. See [NOTICE](NOTICE) for the full list.

## Licence

[AGPL-3.0](LICENSE), like Materialious.
