# Resona privacy policy

Resona is a free, open-source, privacy-first Android music player. This document
describes what data Resona handles, where it lives, and what it never does.

## Summary

- **No central account.** Resona has no central account, no sign-up flow, and no
  developer-operated backend. You connect directly to your own music server
  (Navidrome / OpenSubsonic, Jellyfin / Emby, WebDAV, a self-hosted Resona
  Server) or a folder on your device.
- **No ads, analytics, or telemetry.** There is no analytics, crash-reporting, or
  advertising dependency anywhere in the build.
- **Credentials stay on your device.** Your server password is encrypted with
  AES/GCM inside AndroidKeyStore and never leaves the keystore. The database
  stores only an opaque credential handle.

## What data Resona stores locally

| Data | Where | Why |
|------|-------|-----|
| Library metadata (titles, artists, albums, artwork ids) | Room DB, app-private storage | Browse and play your synced library offline. |
| Playback position and queue | Room DB + SharedPreferences | Resume where you left off. |
| Listening history | Room DB (opt-in, togglable in Settings) | Show recent tracks and on-device stats. Disabled by toggling "Record listening history". |
| Downloads | Media3 cache, app-private `filesDir` | Play completed downloads with no network. |
| Server credentials and the current sign-in session | AndroidKeyStore (AES/GCM) | Authenticate to your server and stay signed in. |

## What leaves the device

- **Your configured server:** browse, search, stream, lyrics, favorites,
  playlists, and scrobble requests go directly to the server you configure.
  HTTPS is the default; cleartext HTTP requires an explicit per-account opt-in.
  With a Resona Server the app also reports each play (song, listened time) and,
  while playing, where you are (song, position, queue) so your other devices can
  continue — tagged with a random id made by the app on first launch and the
  phone's model name (e.g. "Google Pixel 8"). No hardware or advertising id is used.
- **GitHub, for app updates:** when "Look for new versions" is on (Settings → App updates), the app
  asks `api.github.com` for the latest Resona release, at most every few hours when it opens. If you
  update, or turned on automatic updates, it downloads the file from GitHub. The request holds nothing
  about you or your library; as with any connection, GitHub sees your IP address.
- **Local network discovery:** mDNS/DNS-SD, UDP broadcast, and local subnet port
  sweeps run on your Wi-Fi/LAN only when you open server discovery on the setup
  screen.
- **Optional third-party enrichment (togglable in Settings):**
  - **LRCLIB (`lrclib.net`)** — when your server has no lyrics and "Online lyrics"
    is enabled, sends track title, artist, album, and duration as a search query.
  - **Deezer public search** — when "Artist photos" is enabled, sends an artist
    name as a search query.
  Neither sends account information or persistent device identifiers, and both
  can be disabled with a single tap in Settings.

## Permissions

Resona requests only the permissions required for playback, downloads, and LAN
server discovery: `INTERNET`, `ACCESS_NETWORK_STATE`, `WAKE_LOCK`,
`FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_MEDIA_PLAYBACK`,
`FOREGROUND_SERVICE_DATA_SYNC`, `POST_NOTIFICATIONS`,
`CHANGE_WIFI_MULTICAST_STATE`, and `REQUEST_INSTALL_PACKAGES` with
`UPDATE_PACKAGES_WITHOUT_USER_ACTION` (only to install Resona's own updates; Android asks you first). There is no access to your contacts, location,
photos, or arbitrary external storage.

## Deleting your data

- **Sign out** (Settings) removes your encrypted credentials and account row.
- **Erase all local data** (Settings) deletes the synced library, queue, history,
  favorites, outbox, and downloads. Your server account is untouched.

## Open source

## Resona Server

If you run Resona Server, it keeps its data on your machine only: your library
index, lyrics, artwork, user accounts (passwords as salted BCrypt hashes) and
sign-in sessions. For each session it records the device's user agent and IP
address so admins can see and sign out devices under *Sessions & devices*.
Recent admin activity (sign-ins, user changes, lyric edits, uploads) is kept in
memory only and is cleared when the server restarts.

**Play history.** When you play a song or video in the web player, the server
records what you played, when, for how long, and from which app. You can see and
delete it under *History* in the player (one entry or everything). The server's
admins can see everyone's plays in *Analytics* on the dashboard. Deleting a user
deletes their history. It never leaves the server.

**Devices and playback sync.** Each browser and each Android app install keeps a
random device id (and a name like "Chrome on macOS" or "Google Pixel 8") so your history can show which device a play came from,
and so another of your devices can continue what you were playing. The server
keeps one "now playing" record per user (song, position, queue, device). Only
you and the server's admins can see your history; only you can read your
playback state. Deleting a user deletes both.

**Online lookups.** To find lyrics and artwork the server sends a song's title,
artist and length to LrcLib, MusicBrainz and Cover Art Archive. For a video with
no thumbnail whose name looks like a YouTube download, it searches YouTube for
the title and downloads that video's thumbnail; set `RESONA_YOUTUBE_THUMBNAILS=0`
to turn this off. Nothing is sent to the Resona developers.

**Link imports and tools.** Link import is off until an admin turns it on. When
used, the server downloads from the link you paste (directly, through yt-dlp, or
through BitTorrent for magnet links, which shares pieces with other peers while
downloading). Installing or updating yt-dlp or ffmpeg from the dashboard
downloads them from GitHub (yt-dlp releases and yt-dlp/FFmpeg-Builds) and checks
them against the published SHA-256 sums.

The Resona apps are licensed under the Apache License 2.0 and Resona Server under the GNU AGPL v3.0. See `NOTICE.md` for the full
list of third-party notices. Source: https://github.com/SenthilTechspot/Resona
