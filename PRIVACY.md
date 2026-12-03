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
| Server credentials | AndroidKeyStore (AES/GCM) | Authenticate to your server. |

## What leaves the device

- **Your configured server:** browse, search, stream, lyrics, favorites,
  playlists, and scrobble requests go directly to the server you configure.
  HTTPS is the default; cleartext HTTP requires an explicit per-account opt-in.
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
`FOREGROUND_SERVICE_DATA_SYNC`, `POST_NOTIFICATIONS`, and
`CHANGE_WIFI_MULTICAST_STATE`. There is no access to your contacts, location,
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
memory only and is cleared when the server restarts. To find lyrics and artwork
the server sends a song's title, artist and length to LrcLib, MusicBrainz and
Cover Art Archive. Nothing is sent to the Resona developers.

The Resona apps are licensed under the Apache License 2.0 and Resona Server under the GNU AGPL v3.0. See `NOTICE.md` for the full
list of third-party notices. Source: https://github.com/SenthilTechspot/Resona
