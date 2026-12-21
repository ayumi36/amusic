# AMusic

A modern, offline-first music player for Android, built with Kotlin, Jetpack Compose and Media3.

## Features

- **Local library**: plays the music stored on your device, discovered through MediaStore
- **Online search**: YouTube Music catalogue search and in-app streaming, powered by NewPipeExtractor
- **Background playback**: notification and lock screen controls
- **Library tools**: queue, favourites and playlists
- **Discovery**: personalised picks, mood mixes and followed artists
- **Lyrics**: displayed in the player, with line highlighting when timed lyrics are available
- **Accounts**: optional sign-in that syncs followed artists and listening preferences

Spotify share links are used for public metadata only and open in Spotify. AMusic does not unlock or stream Spotify audio.

## Requirements

- Android 10 (API 29) or later
- To build from source: JDK 17 and Gradle 8.9

## Builds

GitHub Actions builds a release APK for changes pushed to `claude/**` branches and publishes it as the `amusic-apk` artifact. Signing requires the `SIGNING_KEY` repository secret.

If you fork this project, use your own signing key, certificate and Firebase configuration.

## License

AMusic is licensed under the [GNU General Public License v3.0 or later](LICENSE). Dependency details are listed in [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md).

## Disclaimer

AMusic is an independent project. It is not affiliated with or endorsed by YouTube, Google, Spotify or TeamNewPipe.
