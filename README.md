# Materialious Native

A native Android client (Kotlin, Jetpack Compose, Material 3) for [Materialious](https://github.com/MicheledG/Materialious), the Invidious front end. It signs in to a Materialious server, shows the subscriptions feed, search, history and playlists, and plays video through its own SABR player (Media3) with SponsorBlock, DeArrow, captions, a mini player and picture in picture.

The server (the SvelteKit app, accounts, synced settings) lives in the fork linked above; this repository holds only the Android app.

## Build

Needs JDK 21 and the Android SDK (`local.properties` with `sdk.dir`).

    ./gradlew :app:assembleDebug
    ./gradlew testDebugUnitTest verifyRoborazziDebug lintDebug
    ./gradlew :app:assembleRelease        # unsigned, R8 on

Screenshots under `design/shots/` are the approved renders; re-record with `./gradlew recordRoborazziDebug` and look at the images before committing.

## Release signing

`bin/sign-release.sh` builds `assembleRelease`, zipaligns (16 KB) and signs with `apksigner`. The key alias and passwords are read from `~/.materialious/android-release.env` and the keystore from `~/.materialious/android-release.jks` (override with `MATERIALIOUS_RELEASE_ENV` and `MATERIALIOUS_RELEASE_KEYSTORE`). Nothing is printed; the signed APK lands in `app/build/outputs/signed/`. CI never signs.

## Docs

`docs/NATIVE-ANDROID.md` is the design and milestone log, `docs/NATIVE-PARITY-*.md` the audits against the YouTube app, `docs/NATIVE-BACKLOG.md` what is left. Launcher icon sources are in `design/icon/`.

## Licence

AGPL-3.0, like Materialious: the app ports its login and key-wrapping logic. See `LICENSE`.
