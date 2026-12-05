# TuneSphere

Personal Android music player. Stable application ID: `com.personalmusic.player`. Branding is configurable.

## Roadmap
1. Local playback, playlists, favourites, search, background playback, queue, themes.
2. Google Drive account and folder selection, streaming and offline downloads.
3. Optional Google Drive uploads and additional providers.

## Architecture
Kotlin, Jetpack Compose, Media3, Room; separate UI, playback, persistence and music-source interfaces. No mandatory login or backend for local music.

## Google Drive
User-authorized OAuth, initially read-only. Account and folder IDs configurable on device. Namespace cloud tracks by account and provider. Never commit tokens, signing keys or credentials. Uploads require separate consent and write permissions later.

## Status
Project planning; implementation and APK verification pending.
