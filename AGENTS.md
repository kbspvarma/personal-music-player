# TuneSphere

- Raise both `versionName` and `versionCode` in `app/build.gradle.kts` for every user-facing addition, feature change, or fix. Use a patch increase for fixes and a minor increase for compatible additions unless the user specifies a version.
- Keep the application ID `com.personalmusic.player` and reuse the owner's release signing key for every installable update. Use the versioned signed release APK for distribution.
- Preserve existing app data on upgrade. Add and test Room migrations when changing the database schema, and preserve existing settings, playlists, favourites, history, and offline files.
