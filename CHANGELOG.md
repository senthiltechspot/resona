# Changelog

All notable changes to Resona. Versions follow [semantic versioning](https://semver.org/);
the server and the Android app share one version (`resonaVersion` in `gradle.properties`).

## [Unreleased]

## [0.2.1]

### Added
- macOS installers (`.dmg`) for Apple silicon and Intel. They are not notarized yet; the README
  explains how to open them the first time.
- Signed Android APK and AAB attached to the release.

### Fixed
- The `-link-import` Docker image builds again (yt-dlp renamed its checksum file).

## [0.2.0]

The first release as a self-hosted server with its own players.

### Added
- **Resona Server**: scans local folders and WebDAV shares (MP3, MP4/M4A, FLAC, Ogg/Opus and
  more), multiple users with admin and listener roles, streaming with seeking, uploads, synced
  lyrics (local `.lrc`, LrcLib), artwork (embedded, MusicBrainz / Cover Art Archive).
- **Web player** at `/`: home, albums, artists, songs, videos, search, queue with shuffle and
  repeat, synced lyrics with click-to-seek, and a phone layout.
- **Lyrics editor**: stamp lines at the playhead, nudge, align or shift all timings, paste,
  online search with preview, undo and keyboard shortcuts.
- **Video player**: on-video controls, full screen, picture-in-picture, theatre mode, speed,
  subtitles from `.srt`/`.vtt` files beside the video, resume and autoplay.
- **Admin dashboard** at `/dashboard`: overview, library health with bulk lyric and artwork
  lookups, uploads, users and roles, sessions and devices, activity, settings, own password.
- **Android**: Resona Server connection, video playback, shared design tokens with the web.
- **Packaging**: Docker image (non-root, health check), Linux/macOS/Windows installers,
  `install.sh` for systemd.

### Security
- Session tokens are only accepted in the `Authorization` header; media URLs use short-lived,
  media-only tokens (`?mt=`) tied to the session.
- Sessions extend while in use, up to 30 days after sign-in.
- The server refuses to start with a weak or placeholder admin password.
- Docker publishes the port on `127.0.0.1` only by default.
- Importing media from links (yt-dlp) is off by default (`--enable-link-import`).

### Fixed
- MP4 files whose metadata comes after the media data now get their title, artist and length.

## [0.1.2]

- Android client for Navidrome/OpenSubsonic, Jellyfin and WebDAV.
