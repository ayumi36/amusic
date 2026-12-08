# AMusic

Offline-first Android music player built with Kotlin, Jetpack Compose and Media3.

- Scans songs on the device via MediaStore
- Background playback with notification / lock-screen controls
- Home, Songs, Now Playing, Queue and Favourites
- Online YouTube Music search with in-app audio playback through NewPipeExtractor
- Spotify share links provide public metadata and open in Spotify; they do not unlock Spotify audio

## Licensing

AMusic is licensed under **GNU GPL-3.0-or-later**. NewPipeExtractor is also
GPL-3.0-or-later; see [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md).

## Builds

CI builds the APK on pushes to `claude/**` (artifact: `amusic-apk`).
