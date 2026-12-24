# Feature traceability and deferral register (SEN-68)

Single source of truth mapping every roadmap issue to its delivery status, the code
or doc that implements it, and — for anything not in v0.1 — an explicit deferral
reason. Updated at commit `630095d` (+ this doc). Linear board reconciled with this
register on 2026-09-08; additional progress recorded 2026-09-08.

Status key: **Done** · **Partial** (in progress, code + tests exist, acceptance
incomplete) · **Spec** (written specification only) · **Deferred** (out of v0.1
scope by decision).

## P0 — Foundation

| Issue | Status | Where | Notes / remaining |
|-------|--------|-------|-------------------|
| SEN-7 Architecture & MVP scope | Done | `docs/architecture/ADR-001-foundation.md` | — |
| SEN-35 Module boundaries & error taxonomy | Done | `docs/architecture.md`, `core:provider` `ProviderFailure` | — |
| SEN-36 Schema invariants & migrations | Done | `docs/data-model.md`, `core/data/schemas/` | — |
| SEN-9 Provider capabilities & source model | Done | `ProviderCapabilities` (tri-state), `RecordingId`, `TrackSourceId` | — |
| SEN-8 Scaffold & CI | Done | 7 modules, `.github/workflows`, Gradle wrapper | SEC-11 CI guard added (credential-bearing URLs in logs); CI runs on every PR |
| SEN-10 Room library & sync persistence | Done | `core:data` schema v5 (v5: `track_sources.addedAtEpochMs`), migrations 1→2→3→4→5, `KeystoreCredentialStore`, `OfflineFirstLibraryRepository` | 13/13 Pixel 9 Pro instrumentation tests; 14/14 `:core:data` instrumentation tests incl. 4→5 and 1→5 migrations on TCL Smart TV (API 30), 2026-10-31; 15k performance measurement remains a separate SEN-40 gate |
| SEN-11 Design tokens & nav shell | Partial | Single token source `design/tokens.json` → generated `ResonaTokens.kt` (app) and `web/tokens.css` (server web player + dashboard), `checkDesignTokens` in CI; original near-black + dusty-rose palette restored (dark and light, all text pairs ≥ 4.5:1), replacing the Spotify-identical green palette; web restyled to the app vocabulary (pill buttons, cardless rows/grids, shared fallback-artwork gradients); bold type throughout; Home tiles/album shelf; Playlists destination; shared detail back bars; scrolling album hero/track list; artist header; high-contrast Search; keyboard-scrollable setup; compact mini-player/rows; grouped Settings; responsive player artwork leaves space for Lyrics/Queue | Full visual/a11y validation remains; `test lintDebug :app:assembleDebug` passes. Exact Figma parity is not claimed. |
| SEN-37 Sync/mutation/retry state machines | Partial | `docs/sync-state-machines.md`, `core:sync` engines (incl. `OutboxProcessor`) | incremental+resumable sync, Sending-row crash recovery sweep, fixture-test matrix (404/timeout-after-write/out-of-order pages/concurrent edits) |
| SEN-38 Credentials/network/privacy | Done | `docs/security-and-privacy.md` (SEC-1..15); cleartext opt-in + redirect auth-strip; **SEC-11 CI guard** | SEC-1..15 regression suite, device-only checks (invalid cert, expired secret, backup inspection, account-removal secret deletion) |
| SEN-39 Screen states & accessibility | Partial | `docs/screen-states-and-accessibility.md` (UX-1..17); `res/values/strings.xml` + `values-ta/` | remaining literals (browse/album/artist/playlist/downloads screens) **done**; `@Preview` matrix (UX-17), a11y device pass, expanded-window layout |
| SEN-40 Performance budgets | Spec | `docs/performance-budgets.md` (PERF-1..13) | reference device, fixture generators, benchmark modules, measured matrix |
| SEN-68 Traceability register | Done (closed in Linear 2026-09-08) | this document | keep updated each change |
| SEN-71 Download execution engine | Partial (Linear: In Progress) | `docs/architecture/ADR-002-download-engine.md`, Media3 `DownloadManager` + `DownloadService`, stable cache-key tests | Android interruption/restart, quota/timeout and scheduler-handoff device tests |

## P1 — Navidrome MVP · v0.1

| Issue | Status | Where | Remaining |
|-------|--------|-------|-----------|
| SEN-12 Connect Navidrome | Partial | `core:provider/subsonic/*`, `AccountManager`, account-setup screen incl. cleartext opt-in; 11 tests | unreachable-host + re-auth tests, real-server device check, version/capability matrix |
| SEN-13 Sync into offline repos | Partial | `core:sync` `LibrarySyncEngine`; 4 tests | incremental sync, resumable scan, real-server integration, progress UI |
| SEN-81 User-tested UI/cache follow-up | Partial | tab changes dismiss detail screens; metadata-based player actions for unsynced tracks; IO startup with cached initial library; stable server/account/artwork cache keys; swipeable artist/album Search cards and artist songs/albums with offline results; JVM regressions | device navigation, cold-start timing, thumbnail-network and accessibility validation |
| SEN-14 Home/Library/Album/Artist/Search | Partial | Home/Search/Library/Album detail/Artist detail (`ArtistProvider.artistAlbums`) + offline artist filter; song sort (date added, title, artist, album, year, duration) on All songs, Liked/Downloaded/History and playlists, remembered per list kind (`SongSortTest`) | library filter, sort on Album/Artist/Search lists, UI paging, real artwork on the synced list (schema v4 `coverArtId`) |
| SEN-15 Background playback & persistent queue | Partial | `ResonaPlaybackService`, `LibraryPlayback`, queue restore; Now Playing queue reorder/removal persists back to Room; selected-track index survives unavailable-source filtering | play-next, queue view polish, device verify |
| SEN-16 Mini-player / Now Playing / lyrics | Partial | Now Playing + Lyrics + Up-Next panels | scroll-to-line, synced/plain distinction, buffering state |
| SEN-17 Playlists / favorites / history | Partial | favorites (`FavoriteSyncEngine`), history + screens, redesigned Playlists with pinned Liked Songs/Downloaded destinations, live local counts and playable lists, provider artwork/count metadata with fallback, playlist browse + track removal via `PlaylistEditor`/outbox; `test lintDebug :app:assembleDebug` passes (2026-09-08), including metadata fixture coverage | playlist create/rename/reorder, add-track, recoverable undo (SEN-74), NeedsUserAction surfacing in UI, scrobble qualified-play |
| SEN-18 Downloads & offline resolution | Partial | Media3 download mirror, explicit Offline playback mode, local-only resolver | durable engine (SEN-71), retention rules, storage-full, album/playlist bulk verification |
| SEN-44 Settings / privacy / cleanup | Partial | Settings screen, `AppSettings`, history toggle/clear, privacy statement, **Wi-Fi-only gate, storage usage readout, user-picked JSON export without credentials/media, erase-all clears Room/settings plus Media3 download records and cache resources** | device verification of deletion; import/conflict preview; confirmation UX polish |
| SEN-19 Validate & package v0.1 | Deferred (gate) | — | depends on all P1 Partial → Done + device/release evidence |
| SEN-41 Playback lifecycle / queue races | Partial | `ResonaPlaybackService` — ExoPlayer `handleAudioFocus` + `handleAudioBecomingNoisy` | call-interruption/headset/media-button device tests, queue-race tests, media-failure recovery |
| SEN-42 Download integrity / cache eviction | Backlog | — | follows SEN-71 |
| SEN-43 Release test matrix & fixtures | Backlog | `docs/performance-budgets.md` names harnesses | build the matrix + fixtures |
| SEN-57 Release/licensing/privacy docs | Partial (Linear: In Progress) | `RELEASE.md`, `docs/security-and-privacy.md`, `PRIVACY.md`, `NOTICE.md` | privacy-policy URL, OSS licence notices, reproducible-build notes |
| SEN-69 Interruptible player motion | Partial | keyed player enter/exit, reduced-motion policy, interruptible drag-to-dismiss | shared artwork transition, haptic policy, device frame/a11y validation |
| SEN-70 Live playback / download progress notifications | Partial | Media3 playback notification, grouped download progress, permission-aware enqueue, in-app cancellation/recovery | terminal failure actions, channel-muted behavior, force-stop/restart, pending-intent isolation |
| SEN-80 Usability validation | Deferred | — | needs human participants |

## P1.5 — Resona Server pivot (SEN-90, planning; no Linear tool in this session — file issues as written)

| Issue | Status | Where | Notes |
|-------|--------|-------|-------|
| SEN-90 Architecture & ADR | Spec | `docs/architecture/ADR-003-self-hosted-server.md`, this doc | Self-hosted server + Android player split; replaces connect-to-Navidrome path (SEN-12/19 superseded) |
| SEN-91 Server modules + scan | Done | `server:shared`, `server:scanner`, `server:server` (P-B), `server:metadata`, `server:lyrics` | `server:shared` contracts; `server:scanner` (Mp3/Mp4/Flac/Ogg + filename fallback, WebDAV roots via `core:provider/filetree`); 6 JVM modules in `settings.gradle.kts`; scanner+store tests |
| SEN-92 Server streaming + library routes | Done | `server:server` `/api/tracks/stream?id=` (Range), `/api/library/*` | sqlite-jdbc store; SEC-16..21; `GET /api/auth/login` first, bearer auth + `?token=` for image fetches |
| SEN-93 Lyrics engine | Done | `server:lyrics` (`LocalLrcFinder`, `LrcLibClient`, `TitleCleaner`, `LyricsEngine`) | local `.lrc`/`.txt` beside files + LrcLib search with YouTube-title cleaning, duration-aware ranking and plain fallback; canonical LRC timestamps; online candidates + fetch/save/remove routes; editor in the web player; wired in `ServerApp.start` |
| SEN-94 Metadata engine | Done | `server:metadata` (`MusicBrainzClient`, `YouTubeClient`, `ThumbnailSelector`, `MetadataEngine`) | MusicBrainz search + `coverartarchive.org`; YouTube Data API auto-match; thumbnails embedded → MBZ → YouTube; wired in `ServerApp.start` |
| SEN-95 Multi-user + auth | Done | `users`, `sessions` tables; `server:server` admin routes | BCrypt; first admin created in the browser (no generated credentials) + one-time recovery codes; Jellyfin-style user management; `ResonaServerProviderFactory` registered (only catalog entry) |
| SEN-96 Client rewire | Done | `app`: `ResonaServerClient`, `ResonaServerProvider`, `ResonaServerProviderFactory`, `NowPlaying.mimeType`, video views | connect URL + username + password; browse/search/play/lyrics/thumbnails via server API; video via Media3 `PlayerView`; Room v5→v6 + `Track.mimeType` + migration test |
| SEN-99 History, analytics, video thumbnails (server + web) | Done | `play_events` table (`ServerStore.insertPlay/updatePlay/playHistory/playsSince/deleteHistory`), `routes/HistoryRoutes.kt` (`/api/history`, `/api/admin/history`, `/api/admin/analytics`), `PUT /api/thumbnails`, `metadata/VideoThumbnails.kt`, `web/js/history.js`, dashboard Analytics | Plays reported after 5 s, updated every 30 s and on stop/end/tab close; counted as a play at 30 s or half the track. History per user with delete; admin analytics + play log. Video thumbnails: id in file name → YouTube search for download-like titles with a title match → ffmpeg frame → browser frame capture uploaded by the player. Tests: `ServerApiIntegrationTest` (history, analytics, thumbnail uploads), `VideoThumbnailsTest`. Android app does not report plays yet. |
| SEN-99 Link import, tools, web performance, All songs (server + web) | Done | `routes/LinkImports.kt`, `tools/ToolManager.kt`, `metadata/ToolPaths.kt`, `media/ArtworkSizes.kt`, `ServerStore.settings/trackListing`, `HttpUtils.respondJsonCached`, `web/js/{api,library,player,video,lyrics-editor,dashboard}.js`, `Dockerfile` (`WITH_TOOLS`), `install.sh` | Imports from direct links, yt-dlp sites and magnets (aria2c) as background jobs with progress/cancel; admin switch in Settings; tool status + checksum-verified install of yt-dlp/ffmpeg. Library lists without cover blobs, ETag/304, resized cached artwork, IndexedDB snapshot with background refresh, persisted media token. All songs page with sort/filters; Music/Video/Lyrics switch for paired songs keeping position; Shift all by any decimal; track detail edits surviving rescans; manual artwork search. Tests: `LinkImportsTest`, `ServerApiIntegrationTest`; verified in a browser against a local server. Not yet: Android app uses none of these. |
| SEN-99 Desktop tray, playback sync, per-device history, image placeholders | Done | `desktop/DesktopTray.kt` (menu bar/tray, `desktop.properties`, LaunchAgent/autostart), `packaging/resona-icon.*` + `jpackageInstaller --icon`, `routes/PlaybackSyncRoutes.kt` + `playback_state` table, `play_events.device_id/device_name`, `/api/history/devices`, `/api/admin/history/devices`, `web/js/sync.js`, `history.js`, `dashboard.js` Devices card, `api.js` blur-up artwork | Tray shows status + to-do (first sign-in, music folder, tools, LAN), folders, rescan, start at login, log, reset admin password; single instance opens the browser. Web player saves state every 10 s while playing; other devices offer Continue / Play here; takeover pauses the previous device (409 on stale saves). Tests: `ServerApiIntegrationTest` (device history + sync). Verified in a browser and by launching the macOS app image locally. Not yet: Android app does not sync playback or report its device; tray not checked visually on Windows/Linux. |
| SEN-97 YouTube video play (stretch) | Spec | — | Media3 video view done (SEN-96); dedicated Invidious/YouTube Data API video play is P-G stretch |
| SEN-99 Android parity: playback sync, device history, live cards, album/artist sort, video as music | Done | `core/provider` `PlaybackSyncProvider`/`SyncedPlayback`/`PlaybackDevice`, `ScrobbleProvider.reportPlayback(…, playedMs, durationMs)`, `playbackSync` capability; `server/ResonaServerClient.kt` (`reportPlay`, `playback`, `savePlayback`, `size=720` artwork); `provider/ResonaServerProvider.kt`; `playback/PlaybackSyncSession.kt`; `AppSettings.playbackDevice`; `ui/LivePlaying.kt`; `MainActivity.kt` (`PlaybackSyncBar`, `CollectionGridScreen`, `VideoMusicSwitch`, `LiveArtwork`) | Same server contract as the web player (`PUT/GET /api/playback` with since/takeover, `POST /api/history` with deviceId/deviceName). Random per-install device id (not in backups), model name. Tests: `PlaybackSyncSessionTest` (MockWebServer: takeover, 409 → pause + Play here, Continue/dismiss, resume position), `ArtworkCacheKeyTest` (size in key). Not yet: sync only runs while the app's UI process is alive (no background service saves); offline-folder songs are not synced. |
| Live playback across devices (push channel, remote control) — no Linear issue yet | Done | Server: `routes/PlaybackHub.kt`, `routes/PlaybackSyncRoutes.kt` (`/api/playback/events` SSE, `/api/playback/command`), gzip off for `text/event-stream`, logout closes streams. Web: `web/js/sync.js` (fetch-read stream, backoff, fallback polling, live bar with progress and controls), `api.js` `RESONA.quiet`, `app.css`. Android: `core/provider` `PlaybackPushProvider`/`PlaybackEvent`/`RemotePlaybackAction`, `ResonaServerClient.playbackEvents/playbackCommand`, `ResonaServerProvider`, `playback/PlaybackPushChannel.kt`, `PlaybackSyncSession.kt`, `LivePlaybackSync.kt` (`RemotePlaybackBar`), `MainActivity.kt` wiring | SYNC-23..30, SEC-32. Tests: `PlaybackPushTest` (server: auth header only, per-user isolation, commands to one device, reconnect gets latest state, offline after close, sign-out/revocation end the stream), `PlaybackPushChannelTest` (Android: header auth, backoff, retry, live bar + commands, takeover pauses, 404 → polling). Verified: two browsers live (progress, pause/play/next/seek, Play here pauses the other, no loader flicker). Not yet: sync stops if Android destroys the activity while the service keeps playing; no device picker to send playback to an idle device. |
| Playback reliability, longer sign-in, discovery, updates without an app store — no Linear issue yet | Released in 0.2.13 | Server: `auth/{MediaTokens,SessionManager}.kt`, `streaming/StreamVariants.kt` (`low`), `net/LanDiscovery.kt`. App: `server/MediaTokenInterceptor.kt`, `account/ServerSessions.kt`, `playback/{OkHttpStreamDataSource,StreamChoice,RemoteMiniPlayer}.kt`, `discovery/AndroidServerDiscovery.kt`, `update/*`; `core/player` `PlaybackRecovery`/`StreamFallback`/`PlaybackKeeper`. Web: `js/{player,sync,api,library}.js` | Unit tests plus emulator and browser checks: restart, lost sessions, airplane mode, 200 kbit/s. Not yet: a physical phone on mobile data |
| Web player installs on iPhone/iPad and desktop — no Linear issue yet | Released in 0.2.14 | `web/manifest.webmanifest`, `web/js/install.js`, icons, phone styles in `web/{app,base,player}.css`; test in `ServerApiIntegrationTest` | Checked in the iOS 27.3 simulator. Not yet: a real iPhone (lock-screen controls, background play) |
| SEN-99 Web player polish: live playing state, sorting, single-file link import | Done | `web/js/library.js` (`markPlaying` for cards/tiles/top result, `GRID_SORTS`/`sortSelect`), `web/js/video.js`, `web/js/player.js` (mini player opens now playing), `web/js/api.js` (decode before reveal), `web/index.html` `#libSort`, `app.css`, `routes/LinkImports.kt` (`both` → one MP4), `dashboard.js` | The playing song/album/artist shows a live badge and pause on every card; videos show Playing instead of Resume; albums/artists/videos/sidebar sortable (saved per browser); top result no longer overlaps; covers revealed only after full decode. Verified in a browser (desktop + 375 px phone); server tests pass. Not yet: Android app unchanged. |
| SEN-98 Production deployment + dashboard + upload + YouTube import | Done | `install.sh` (Jellyfin-style systemd installer), `Dockerfile`, `docker-compose.yml`, `.env.example`, `deploy/resona-server.service`, `deploy/resona.env.example`, `RESONA_SERVER_ONLY=1` build, `installDist`/`distZip` + `bin/resona-server`, `/dashboard`, `POST /api/tracks/upload`, `POST /api/tracks/import` | Installer creates the `resona` user, `/opt/resona`, `/var/lib/resona`, `/etc/resona/resona.env`, `/srv/music`, installs ffmpeg + yt-dlp and the systemd unit, prompts for/generates the first admin password, and upgrades idempotently (`--uninstall`/`--purge-data` supported); auto-scans uploads + youtube dirs; audio (MP3), video (MP4) or both; embedded thumbnail/metadata; background metadata/lyrics enrichment after upload/import; `yt-dlp` bundled in Docker (required natively); smoke-tested login/users/upload/import/health and real YouTube import |
| SEN-99 Web player at `/` (Linux/macOS/Windows) | Done | `server/server/src/main/resources/web/` (`index.html`, `app.css`, `player.css`, `js/*`), `GET /`, `GET /web/{path...}`, `/api/library/album-tracks`, `/api/library/artist-tracks`, `/api/library/album-cover` | Albums/artists/songs/recent/search; audio + video playback, queue, seek/volume, synced LRC lyrics with online search + editor (timestamp insert, save, remove), Media Session; server-only build has no Android SDK dependency |
| SEN-99 Web redesign (player, lyrics editor, admin dashboard) | Done | Design: Claude Design canvas “Resona Server Redesign” (7 artboards). Code: `web/index.html`, `app.css`, `player.css`, `dashboard.*`, `js/{api,library,player,lyrics-editor,app,dashboard}.js`; `routes/AdminRoutes.kt`, `admin/{ActivityLog,JobRegistry}.kt` | Green-gradient tokens shared with the app (`design/tokens.json`, all text pairs ≥ 4.5:1). Player: hash routing, home/album/artist/songs/videos/search/library, queue with shuffle/repeat, synced lyrics with click-to-seek, phone layout with tab bar. Lyrics editor: stamp & next, nudge ±0.1/±1s, align all to playhead, shift all, add/delete/paste, clear timings, LrcLib search with editable title/artist + preview, undo, live preview, keyboard shortcuts. Dashboard: overview, library health + bulk lyric/artwork jobs, uploads with progress + link import, users (roles, reset, sign out everywhere, delete), sessions & devices, activity, settings, own password. Verified in a browser against a local server; `test lintDebug :app:assembleDebug` passes. Not yet: embedding lyrics into file tags (media is mounted read-only), persistent activity log. |
| SEN-97 Video player (web) | Done | Design: “Video · Player” and “Video · Videos page” artboards. Code: `web/js/video.js`, `web/video.css`, `media/Subtitles.kt`, `GET /api/tracks/subtitles`, `GET /api/tracks/subtitle`; scanner `Mp4Parser.parseFile` | `#/video/<id>` page: on-video controls that auto-hide, seek bar with buffered range and hover time, ±10 s, next, volume, full screen, picture-in-picture, theatre mode, speed, subtitles from `.srt`/`.vtt` beside the file (SRT converted to WebVTT, language from `Name.en.srt`), keyboard shortcuts (K/Space, J/L, arrows, F, T, M, C, I, N, 0–9), resume position and autoplay (per browser), Up next. Videos page: 16:9 thumbnails with duration/CC/progress, Keep watching, sort. Scanner now finds MP4 metadata stored after the media data (was: first 6 MB only). Tests: `SubtitlesTest`, `Mp4ParserTest`; verified in a browser with sample videos. Not yet: server-side transcoding for formats a browser can't play (e.g. some MKV), Android video controls. |

## P2 — Enhancements (post-v0.1; implementation status varies)

| Issue | Deferral reason |
|-------|-----------------|
| SEN-20 ReplayGain / EQ / output | Partial: gain/output preference policy and unit coverage landed; player audio-effect wiring, per-route persistence, safe unsupported-EQ handling and device evidence remain |
| SEN-21 Crossfade / advanced queue | Partial: bounded transition calculation and unit coverage landed; no dual-player pipeline, seek/pause/route safety or device measurements yet |
| SEN-22 Android Auto / Cast reachability | Needs car head-unit + Cast device testing |
| SEN-46 Smart cache / managed offline collections | Partial implementation: deterministic prefetch and multi-owner-safe release calculation; persistence, download scheduling and UI controls remain |
| SEN-49 Codec support / transcoding matrix | Partial: provider-agnostic negotiation policy and unit coverage landed; runtime codec-capability detection, stream resolver integration and representative fixture/device verification remain |
| SEN-56 Portable settings/library backup | Partial: user-picked versioned JSON export/import restores portable preferences without credentials or media; download re-queue and conflict preview remain unwired |
| SEN-72 Offline trip packs | Builds on SEN-46 |
| SEN-73 Cache retention reasons | Partial implementation in `core:player` (`CacheRetentionPolicy`) with unit coverage; runtime Media3 eviction wiring and storage-full handling remain |
| SEN-74 Bulk playlist editing / undo | Partial: bulk deletion preserves duplicate entries and updates optimistically; outbox-backed bounded undo plus playlist edit primitives landed; revision preview/conflict resolution, process-safe persistence and device/audio transition validation remain |

## P3 — Additional providers (all Deferred)

SEN-23 (local + mixed-provider), SEN-24/58/59 (WebDAV, SMB), SEN-25 (Jellyfin),
SEN-26/60–64 (Google Drive, OneDrive, Dropbox, Box, pCloud), SEN-27/65–67 (Plex,
Emby, Kodi), SEN-62, SEN-75, SEN-79.

**Deferral reason (all):** each is a distinct adapter needing its own live server
or cloud account, auth flow (several OAuth), and capability testing. ADR-001
explicitly scopes v0.1 to one Navidrome/OpenSubsonic account. The provider
contract (`core:provider`) is already adapter-agnostic, so these are additive.

## P4 — Recommendations & metadata (all Deferred)

SEN-28 (identity reconciliation + advanced search), SEN-29 (smart playlists),
SEN-30/53 (explainable local recommendations), SEN-45 (metadata browsing /
ratings / filters), SEN-47 (advanced lyrics / waveform), SEN-76 (editable taste
profile), SEN-77 (listening recap).

**Deferral reason:** recommendation quality needs a populated local history corpus
and an evaluation harness; none are release-blocking and ADR-001 excludes them.

## P5 — On-device intelligence (all Deferred)

SEN-31 (on-device features / embeddings), SEN-32/54 (daily mixes,
natural-language playlists), SEN-78 (transition preview).

**Deferral reason:** requires on-device model infrastructure and a product
decision on scope; explicitly a later milestone.

## P6 — Advanced audio, devices, platform, social (all Deferred)

SEN-33/52 (social / sharing / collaboration), SEN-34 (advanced audio + provider
SDK), SEN-48 (parametric DSP / AutoEQ), SEN-50 (DLNA / UPnP / Sonos), SEN-51
(Wear OS / Android TV / widgets), SEN-55 (AI DJ / AI search).

**Deferral reason:** each needs dedicated hardware, external services, or a
significant product/architecture decision. Out of scope for a personal-library
music client's first release.

## Maintenance rule

Any change that advances an issue updates its row here in the same commit that
updates the Linear issue.
