# Resona data model and migration rules

The Resona **server** owns the canonical library; the Resona **player** keeps local player state in
its Room DB (queue, history, downloads, ratings). Server-side schema (SQLite, `server:server`):

## Server library

- `tracks`: id, path, artistId, albumId, title, durationMs, sizeBytes, mimeType, codec, year,
  addedAtEpochMs, deleted, coverArtBlob + coverArtMime (embedded art, when found)
- `artists`: id, name
- `albums`: id, title, artistId, year
- `lyrics`: trackId, synced, plain
- `thumbnails`: trackId, blob, mimeType
- `metadata`: trackId, musicBrainzRecordingId, youtubeVideoId, source
- `users`: id, username, bcrypt password hash, role
- `sessions`: tokenHash, expiresEpochMs
- `media_tokens`: hashes of the media-only tokens in stream links, tied to a session

## Invariants

- Server track id = canonical identity of the scanned file (path + size); it survives scans.
- Playback positions/durations use integer milliseconds; timestamps UTC epoch milliseconds.
- Unknown year, codec, duration, external IDs, revisions, sizes, local URIs are null.
- A user's password hash is stored, never the password; session tokens are stored as hashes.
- `track_sources.mimeType` (Room v6) stores the container-level mime of the source file (e.g.
  `video/mp4`); nullable, filled by the next sync. `Track.mimeType` (core:model) is the domain copy
  the player uses to show video.

## Player (Room) invariants — unchanged from v0

- A source is uniquely identified by `(accountId, remoteId)`.
- A canonical recording survives while at least one source references it.
- Playlist and queue entries have independent IDs and positions; repeated recordings are valid.
- Multi-disc order uses nullable `discNumber`, then `trackNumber`, then stable source ID.
