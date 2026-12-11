# Installing Materialious Native

The app is signed with a long-lived key, so every release installs over the
previous one without losing data. It is distributed only as an APK on GitHub;
there is no store listing.

## Android (Android 12 or later)

1. Download `MaterialiousNative-X.Y.Z.apk` from the
   [latest release](https://github.com/MicheledG/MaterialiousNative/releases/latest),
   on the phone.
2. Open it. The first time, allow your browser to install unknown apps.
3. Open Materialious Native, type the address of your Materialious server and
   sign in. The app contains no server address of its own.

## Updates

When the app opens it looks, at most once a day, for a newer release of this
repository; Settings, About, **Check for updates** looks at once. A newer
version shows a notice with **Download**, which opens the APK in the browser.
Open the downloaded file; Android's installer updates the app in place and
keeps your profiles. **Later** hides that version from the automatic check.

The check is an anonymous request to
`https://api.github.com/repos/MicheledG/MaterialiousNative/releases/latest`.
Nothing is downloaded, installed or run in the background by the app itself.

## Checking a download

Each release carries a `.sha256` file next to the APK:

    sha256sum -c MaterialiousNative-X.Y.Z.apk.sha256

The APK is signed with the certificate whose SHA-256 fingerprint is

    d3:4b:a6:d8:06:9e:6e:b9:ce:46:31:86:df:d7:43:94:47:b8:f2:10:f7:61:2a:50:44:97:d6:fb:d9:ec:ca:d6

`apksigner verify --print-certs MaterialiousNative-X.Y.Z.apk` shows it.
An APK signed by any other key will not install over the app.

## With a computer

    adb install -r MaterialiousNative-X.Y.Z.apk

## What the app asks for

| Permission | Why |
|---|---|
| `INTERNET` | Reach your server, SponsorBlock and DeArrow, and the update check. |
| `ACCESS_NETWORK_STATE` | Notice a switch between Wi-Fi and mobile data and retry on the new network. |
| `POST_NOTIFICATIONS` | The playback notification (asked once; playback works without it). |
| `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_MEDIA_PLAYBACK`, `WAKE_LOCK` | Keep playing with the screen off. |

The app does not ask to install packages: the update is handed to the browser
and to Android's own installer.

## Building from source

See the Build section of the [README](../README.md). A local build is unsigned
(`bin/sign-release.sh` signs it with your own key); it cannot update an APK
signed with the release key.
