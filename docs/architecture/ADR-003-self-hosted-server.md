# ADR-003: Self-hosted media server + Android player (SEN-90)

- Status: **Accepted — implementation plan**, 2026-11-21
- Linear: SEN-90 (planning register row; no Linear tool in the authoring session — file issues from the
  phase plan below)

## Context

Today Resona is an Android **client** for Navidrome/OpenSubsonic, Jellyfin, WebDAV file trees — it
never owns a library. The user asked for the opposite product shape: a **self-hosted** media player
(like Navidrome/Jellyfin), where users put their own files or folder URLs, manage multiple users
like Jellyfin, and get automatic lyrics / YouTube video / thumbnail metadata. "Spotify-like"
features (lyrics, videos, automatic metadata, search) are the target.

The P1 MVP (connect-to-Navidrome) remains the existing Android client path (SEN-12–19) and is
**replaced**, not grown into: Resona becomes a self-hosted server plus an Android player that is a
client of that server.

## Decision

### Two artifacts

1. **Resona Server** — a desktop app (Kotlin/JVM, Ktor): owns the library, users, sessions, lyrics,
   metadata cache, thumbnails, scanning, streaming (Range), and the admin-free CLI (config file).
2. **Resona Player** (the existing `app`) — connects to a Resona Server (`http://host:8169/`,
   username + password, per-user settings), browses/searches the library, streams tracks, shows
   lyrics from the server, and plays videos via Media3. Local player state (queue, history,
   downloads) stays in the existing Room DB.

### Server modules (`server:*`)

| Module | Contents |
|---|---|
| `server:shared` | Shared contracts: `LibraryTrack`, `LibraryAlbum`, `LibraryArtist`, `LyricsRecord`, `ServerUser`, `ServerSession`, `ScanResult`, scan roots. Pure Kotlin, depends on `core:model`. |
| `server:scanner` | Library scanner: `Mp3Id3Parser` (ID3v2.2/v3/v4 + ID3v1), `Mp4Parser` (ilst/udta), `FlacParser` (STREAMINFO + VorbisComment pictures), `OggParser` (VorbisComment), WebDAV + local roots via `core:provider/filetree`. |
| `server:metadata` | MusicBrainz search + `coverartarchive.org` covers; YouTube auto-match (Data API v3 when key present, public-search fallback); thumbnail pipeline: embedded art → MusicBrainz → YouTube video thumbnail. |
| `server:lyrics` | Local `.lrc` beside files + LrcLib API; stores/caches synced + plain lyrics. |
| `server:server` | Ktor app: routes, users/sessions, streaming, scan orchestration. Desktop, pure JVM. |

### Persistence (server, sqlite-jdbc)

`~/.resona/server/server.db` (or `--data-dir`):
- `users` (id, username, bcrypt password hash, created_at)
- `sessions` (token hash, expiry)
- `library` (tracks: id, path, mimeType, durationMs, sizeBytes, codec, year, addedAt, deleted), `albums`, `artists`, `lyrics`, `thumbnails` (blob + mime), `metadata_cache` (musicbrainz fields + youtube videoId)
- First run: a bootstrap admin (`resona-admin`) with a generated password (printed to stdout + written to `server-admin.txt`? — print only, to keep no secrets in files; document manual setup), or `--user`/`--password` for a scripted first admin.

### Multi-user + auth (P-E)

Server-side users like Jellyfin: server admins (first user + later added via admin API) create
accounts; each app user logs in with username + password. Password storage: salted BCrypt
(`org.mindrot:jbcrypt`). Auth: bearer token (random, stored hashed) or `Authorization: Basic` on each
request. Sessions expire (default 7 days, refreshable). No per-user library ACLs in v0 — library is
shared, like Jellyfin with an empty "allowed libraries" set: everyone sees the library; individual
clients pick their own "settings" (theme, downloads) — the "per-user settings" the user meant is
app-side.

### Server API (v0)

- `GET /health` → `{"status":"ok"}` (public)
- `POST /api/auth/login {username, password}` → `{token, user}`; `GET /api/auth/me`
- `GET /api/library/albums`, `GET /api/library/artists`, `GET /api/library/tracks`,
  `GET /api/library/search?q=`
- `GET /api/library/albums/{id}/tracks` (path) plus query variants used by the web player:
  `GET /api/library/album-tracks?albumId=`, `GET /api/library/artist-tracks?artistId=`,
  `GET /api/library/album-cover?albumId=` (first track artwork in the album)
- `GET /api/tracks/stream?id=<trackId>` (Range + `HEAD`)
- `GET /api/tracks/subtitles?id=<trackId>` (subtitle files beside a local video), `GET /api/tracks/subtitle?id=&sub=` (WebVTT; SRT converted)
- `GET /api/thumbnails?trackId=`
- Lyrics: `GET /api/lyrics?trackId=`, `GET /api/lyrics/search?trackId=` (LrcLib candidates),
  `GET /api/lyrics/candidate?candidateId=`, `POST /api/lyrics/fetch?trackId=[&candidateId=]`,
  `PUT /api/lyrics?trackId=` (`{lrc}`; LRC or plain), `DELETE /api/lyrics?trackId=`
- Admin: `GET /api/users`, `POST /api/users`, `DELETE /api/users/{id}`,
  `POST /api/users/{id}/password`, `POST /api/admin/rescan`
- Uploads/imports: `POST /api/tracks/upload?file=<name>` (raw body),
  `POST /api/tracks/import?url=<url>&format=audio|video` (`yt-dlp`; MP3, or one MP4 that also plays as music; legacy `both` = `video`)
- Auth: `Authorization: Bearer <token>`; media endpoints also accept a media-only token `?mt=<token>` (from `GET /api/auth/media-token`, SEC-25) so
  `<audio>`, `<video>` and `<img>` can fetch them.

### Production deployment + web clients

- `installDist` → `build/install/resona-server/bin/resona-server` (POSIX) / `resona-server.bat`
  (Windows); runs on Linux, macOS, Windows (JVM 17). `--scan-root`, `--host`, `--port`,
  `--data-dir`, `--webdav-*`, `--admin-user/--admin-password`, plus `RESONA_*` env equivalents.
- `Dockerfile` + `docker-compose.yml` (media read-only at `/media`, data at `/data`, `yt-dlp` +
  `ffmpeg` bundled); `deploy/resona-server.service` for systemd.
- Web player at `/` (assets in `server/server/src/main/resources/web/`): library views, audio +
  video playback, queue, synced lyrics, Media Session; the Linux/macOS/Windows client.
- Dashboard at `/dashboard`: sign in, manage users (create/delete/reset password), browse the
  library, upload files, import from YouTube, rescan.

### Trust model (new SEC-16+)

- HTTPS default for server URLs; cleartext HTTP opt-in per account (mirrors SEC-2).
- Server passwords/tokens: never logged, never in messages, never persisted client-side (Android
  credential store; desktop: no disk storage — memory + session table).
- No telemetry anywhere (unchanged).
- **Auto lookups (documented, user-visible, can be disabled per user):** MusicBrainz (public API),
  LrcLib (public API), YouTube (Data API / public search). No third-party accounts needed; lyrics
  from a `.lrc` beside the file require no network at all.

### Replace list

`SubsonicMusicProvider` / `Navidrome` clients, `JellyfinMusicProvider`, `FileTreeLibraryProvider`
(WebDAV/SMB provider path), `AppSettings` Navidrome connect flow — replaced by
`ResonaServerProvider` + new connect flow. Existing sources remain usable on the *server* side via
`core:provider/filetree` (WebDavFileSource) for roots.

### Consequences

- The fake Subsonic provider is retired; v0.1 "connect to Navidrome" gates (SEN-12/19) are
  superseded by SEN-90.
- Player-side sync engine (`core:sync`) still syncs *client* state (queue, history, ratings) from
  the server? — No: v0 keeps client-side Room sync of queue/history; the server stores canonical
  library. `LibrarySyncEngine` remains for client queue persistence.
- Streaming URLs are transient per connection; cache key = path + size + revision (server-assigned
  `trackId`).

### Not settled in this ADR (accepted as known unknowns)

- Offline mode after server shutdown (v0: Airplane-mode story drops; note in README).
- Video: Media3 video view for video tracks; YouTube video play out of scope until P-G (needs
  Invidious extractor or Data API).

## Roadmap (phase plan; see `docs/traceability-register.md` new rows)

- **P-A** This ADR + docs (SEN-90).
- **P-B** Server core: Gradle scaffolding + `server:shared` + `server:scanner` + streaming
  endpoint + sqlite store.
- **P-C** `server:lyrics` (local `.lrc` + LrcLib) + lyrics endpoint.
- **P-D** `server:metadata` (MusicBrainz + YouTube auto-match + thumbnails).
- **P-E** Users/sessions/auth + admin API.
- **P-F** Client rewire: `ResonaServerProvider`, new connect flow, browse/search/play, lyrics UI.
- **P-G** Stretch: YouTube video play, SMB/other remote roots.

## Deployment and web clients (P-H)

Production packaging and the browser clients are part of the deliverable, not an afterthought:

- **Packaging**: the `application` plugin produces `installDist`/`distZip`/`distTar`; the same
  artifact runs on Linux, macOS and Windows (JVM 17). `RESONA_SERVER_ONLY=1` excludes the Android
  modules so the server builds in a plain JVM container (no Android SDK). `install.sh` is the
  Jellyfin-style Linux installer: it builds/installs from a checkout or a prebuilt `installDist`
  directory, creates the service user, directories, env file and systemd unit, installs the native
  YouTube-import dependencies, and starts a loopback-bound server.
- **Docker**: multi-stage `Dockerfile` (JDK build → JRE runtime with `yt-dlp` + `ffmpeg`) and
  `docker-compose.yml` mounting media read-only at `/media` and data at `/data`.
- **Service**: `deploy/resona-server.service` (systemd, hardened) plus env-file configuration
  (`RESONA_HOST/PORT/DATA_DIR/SCAN_ROOTS/ADMIN_USER/ADMIN_PASSWORD/WEBDAV_*`).
- **Web player at `/`**: the cross-platform client for Linux/macOS/Windows — no install. Library
  views (albums/artists/songs/recent/search), audio + video playback (Media3-equivalent `<audio>` /
  `<video>` elements), queue, seek/volume, synced lyrics (LRC highlighting), a lyrics desk
  (online search, preview/apply, LRC editor with timestamp stamping, remove) and Media Session
  integration. Static assets live in `server/server/src/main/resources/web/`.
- **Dashboard at `/dashboard`**: users, uploads, YouTube import, rescan. Both pages are same-origin,
  authenticated with the bearer token; media URLs carry a media-only `?mt=` token so `<audio>`/`<img>` can fetch
  them. Responses set `Referrer-Policy: no-referrer`, `X-Frame-Options: DENY`,
  `X-Content-Type-Options: nosniff` and a self-only CSP (SEC-23).
- **Uploads** (`POST /api/tracks/upload?file=<name>`, raw body) and **YouTube imports**
  (`POST /api/tracks/import?url=<url>&format=audio|video|both`, via `yt-dlp`) scan the new file(s),
  upsert them, then enrich metadata/lyrics in the background (`ServerApi.enrich`). Audio imports
  extract MP3 (default); video imports merge one MP4 (legacy `both` maps to it); all embed thumbnail + metadata.
- **Startup** scans all roots (configured roots + `<data>/uploads`) and starts enrichment in the
  background so the HTTP server is reachable immediately.
