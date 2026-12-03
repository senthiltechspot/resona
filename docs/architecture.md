# Resona architecture

Two artifacts, per [ADR-003](architecture/ADR-003-self-hosted-server.md): Resona Server (desktop,
`server:*`) and Resona Player (`app`, Android).

**Player** — the UI renders immutable state; state holders call repositories; repositories use the
local database (Room) as their read source for player state (queue, history, downloads) and call
the Resona Server for library browsing, search, lyrics and stream URLs. Playback is owned by
`MediaSessionService`; UI connects through `MediaController`.

**Server** — a Ktor app: `GET /api/*` for library browse/search, streaming
(`/api/tracks/:id/stream` with Range), lyrics, thumbnails and users; SQLite-backed library,
scanner and metadata/lyrics engines. Stream URLs are transient results and never identity.

## Module dependency direction

- Player: `app → core:designsystem, core:player, core:provider → core:model`
- Design tokens: `design/tokens.json` is the only source of colours, radii, spacing and type. `./gradlew generateDesignTokens` writes `core/designsystem/.../ResonaTokens.kt` (Compose) and `server/server/src/main/resources/web/tokens.css` (web player + dashboard); `checkDesignTokens` fails CI when either is stale.
- Server: `server:server → server:scanner, server:metadata, server:lyrics, server:shared,
  core:provider → core:model`
- `server:shared` holds the server↔client contracts: `LibraryTrack`, `LibraryAlbum`, `LibraryArtist`,
  `LyricsRecord`, `ServerUser`, `ServerSession`, `ScanResult`, scan roots. Pure Kotlin.

## Identity

Server assigns a canonical `TrackId` per scanned file; `RecordingId` is derived from tags
(MusicBrainz) when present, else from the root + path. Stream URLs are transient per connection.

## Server internals

`server:scanner` — walks local + WebDAV roots (`core:provider/filetree`), parses tags
(`Mp3Parser`, `Mp4Parser`, `FlacParser`, `OggParser`, filename fallback) into `ScanResult`.
`server:metadata` — MusicBrainz search + `coverartarchive.org` covers, YouTube auto-match,
thumbnail pipeline (embedded art → MusicBrainz → YouTube video thumbnail). `server:lyrics` —
local sidecar `.lrc`/`.txt`, LrcLib search with YouTube-title cleaning, and online fetch/save/edit
routes used by the web player. `server:server` — routes, auth, SQLite store, streaming.

## Web clients and deployment

`server:server` also serves the browser clients from `classpath:web/`:

- `/` — the player (albums/artists/songs/recent/search, audio + video, queue, synced lyrics with
  online search and an LRC editor, Media Session). This is the Linux/macOS/Windows player; no
  install required.
- `/dashboard` — admin console (users, uploads, YouTube import audio/video/both, rescan).

Static assets are plain HTML/CSS/JS split into small files (`index.html`, `dashboard.html`,
`base.css`, `app.css`, `player.css`, `dashboard.css`, `js/api.js`, `js/library.js`, `js/player.js`,
`js/app.js`, `js/dashboard.js`). They authenticate with the bearer token stored in `localStorage`
and pass `?token=` on media/image URLs. `ServerApi.serveWeb` sets no-referrer/nosniff/DENY/CSP
headers (SEC-23).

Packaging: the Gradle `application` plugin (`installDist`, `distZip`, `distTar`); `RESONA_SERVER_ONLY=1`
drops the Android modules for JVM-only builds; `Dockerfile` + `docker-compose.yml` for container
deploys; `deploy/resona-server.service` for systemd. `ServerConfig` reads `RESONA_*` env vars, so
container/compose configuration needs no flags.

Uploads and YouTube imports scan the new file, upsert it into the library, then run metadata/lyrics
enrichment in the background; startup enrichment is also backgrounded so HTTP is available
immediately.

## Decision log

- 2026-09-08: use a small module set until build or ownership evidence warrants splitting.
- 2026-09-08: use explicit constructor injection at the composition root before selecting a DI code
  generator.
- 2026-09-08: support opaque cursors and tri-state capabilities from the first real provider.
- 2026-09-08: preserve queue/playlist entry identity independently from recording identity.
- 2026-11-21: ADR-003 — self-hosted server + player split (SEN-90).
