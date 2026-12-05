# TuneSphere

TuneSphere is a personal Android music player for Android 8.0 and later. Import local audio through Android’s file picker, or connect Google Drive to stream music and keep offline copies. Local playback requires no account. The app has no ads.

## Build and test

Use JDK 17 and Android SDK Platform 35 with Build Tools 35.0.0. The wrapper downloads and verifies Gradle 8.9.

```sh
./gradlew :app:lintDebug :app:testDebugUnitTest :app:assembleDebug
./gradlew :app:connectedDebugAndroidTest
```

GitHub Actions builds the debug APK, runs emulator tests, and verifies release signing with a temporary test key. The downloadable APK names include the app version, such as `TuneSphere-0.2.1-debug.apk` and `TuneSphere-0.2.1-release.apk`. Install the extracted debug APK with `adb install -r TuneSphere-0.2.1-debug.apk`, substituting the filename you downloaded. Android requires matching signing certificates for updates, so a debug build and a release build of the same application ID cannot replace each other.

## Google Drive

1. Enable the Google Drive API and configure the OAuth consent screen in a Google Cloud project. Add the Google accounts used for testing if the consent screen is in testing mode.
2. Create an **Android** OAuth client for application ID `com.personalmusic.player` and the SHA-1 certificate fingerprint of the APK you install. Register a separate Android client for each signing certificate used with Drive. Run `./gradlew :app:signingReport` for local build fingerprints or use the certificate shown by `apksigner verify --print-certs TuneSphere-0.2.1-release.apk`.
3. On a device with Google Play services, open **Settings → Connect account** in TuneSphere and grant read-only Drive access. Add folder links or folder IDs, one per line, and choose **Save folders**. The app scans nested folders and remembers the folder selection independently for each account.
4. Open a Drive track to stream it, or choose **More → Download for offline playback**. The **Offline** section shows saved audio, pending work, and failures. Saved tracks stay on this device and can be played after switching accounts or disconnecting. Use **Remove offline copy** to delete a copy.

The Android OAuth registration associates the package and signing certificate with the Google Cloud project. The app obtains access through Google Play services and keeps access tokens out of files, builds, and GitHub. This integration uses `drive.readonly`, a restricted scope. Public distribution can require Google verification. Drive shortcuts and links requiring a resource key are outside the current integration. Google Drive uploads are deferred.

## Branding

Change the title inside the app in **Settings → Appearance**. Set `-PtunesphereLabel="Your Name"` or the GitHub Actions variable `TUNESPHERE_LABEL` to change the installed app’s launcher label at build time. Replace `app/src/main/res/drawable/ic_tunesphere.xml` to change the launcher icon. Keep `com.personalmusic.player` stable for APK updates and OAuth registration.

## Signed release

Configure these GitHub Actions repository secrets with the durable release keystore you keep for app updates.

| Secret | Value |
| --- | --- |
| `TUNESPHERE_KEYSTORE_BASE64` | Base64 representation of the binary keystore |
| `TUNESPHERE_STORE_PASSWORD` | Keystore password |
| `TUNESPHERE_KEY_ALIAS` | Release key alias |
| `TUNESPHERE_KEY_PASSWORD` | Release key password |

After the acceptance checks pass, tag the tested commit with its matching version, such as `v0.2.0`. The release workflow packages and verifies the release-signed APK, saves its SHA-256 checksum, and attaches both files to a **draft** GitHub Release. Keep the same release key for future versions. To sign locally, set `TUNESPHERE_KEYSTORE_FILE` to the absolute keystore path and supply the three password/alias environment variables above.

## Architecture and acceptance checks

- `library` owns Room entities, document imports and one-time migration of existing local tracks, playlists, and favourites.
- `drive` owns OAuth, the paginated folder scan, streaming request details and durable WorkManager downloads.
- `playback` owns the media session, background audio, source resolution, notification and lock-screen integration, and history capture.
- `ui` owns Compose screens and view state. Track IDs are stable across scans, and Drive IDs are namespaced by account.

| Check | Coverage |
| --- | --- |
| Legacy library migration and ordered playlist membership | Android instrumentation |
| Local Media3 playback, history capture, and playback of an existing offline copy with no account | Android instrumentation |
| Folder link normalization, invalid links and binary audio filtering | JVM tests |
| Local file picking, search, favourites, playlist editing, queue, themes and branding | Interactive Android smoke test |
| Background playback and system play/pause commands with the screen off | Android instrumentation |
| Lock-screen media card and skip controls | Interactive Android device smoke test |
| Live Google account switching, folder scan, streaming/seek and offline playback in airplane mode | Google-authorized Android device smoke test |
| Upgrade and signature verification for a release build | Release APK and Android device smoke test |
