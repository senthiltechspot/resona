# Credentials, network trust and privacy boundaries (SEN-38)

Requirement IDs are `SEC-n`. "Implemented" reflects the state at commit `b5baff2`.

## Network trust

| ID | Requirement | Status |
|----|-------------|--------|
| SEC-1 | HTTPS is the default and only transport offered in account setup. | Implemented (`AccountManager` trims to the entered scheme; UI keyboard is `Uri`). |
| SEC-2 | Cleartext HTTP is allowed only by an explicit, per-account opt-in toggle; it is never enabled globally and never via `usesCleartextTraffic=true`. | **Implemented + tested** — `SubsonicCredentials.allowCleartext` (per account, default false); an `http://` server is refused before any request is sent. The setup screen shows the opt-in with a warning only for `http://` URLs and persists it. No global flag; no manifest `usesCleartextTraffic`. |
| SEC-3 | Certificate validation is never globally disabled. No `HostnameVerifier` or `TrustManager` override ships in any build. | Implemented (no overrides exist; `OkHttpClient` defaults). |
| SEC-4 | Self-signed / private-CA trust, if offered, is explicit and pinned to the one host it was accepted for. | Deferred — not offered in v0.1. Documented as unsupported. |
| SEC-5 | Credentials (`u`, `t`, `s`, `p`) are never forwarded across a cross-origin redirect. | **Implemented + tested** — an OkHttp *network* interceptor strips `u`/`t`/`s`/`p` and any `Authorization` header from every hop whose host differs from the credentialed host, so internally-followed redirects are covered too. |
| SEC-6 | Private hostnames (LAN IPs, `*.ts.net` Tailscale, `.local`) are valid server URLs. | Implemented (no host allowlist; `HttpUrl` parsing only). |

## Secret storage

| ID | Requirement | Status |
|----|-------------|--------|
| SEC-7 | Provider passwords are stored only through platform-backed encryption. | Implemented — `KeystoreCredentialStore`: AES/GCM key in `AndroidKeyStore`, ciphertext in a private `SharedPreferences` file. |
| SEC-8 | The library database stores only an opaque credential handle, never secret material. | Implemented — `provider_accounts.credentialHandle` is `subsonic:<accountId>`; the password lives only in the credential store. |
| SEC-9 | Secrets are excluded from Android backup. | Implemented — `android:allowBackup="false"`, `fullBackupContent="false"`, and `data_extraction_rules.xml`. |
| SEC-10 | Account removal deletes the local secret and (where the provider supports it) revokes server-side. | Partially implemented — `AccountManager.signOut()` deletes the local secret and clears prefs. Subsonic has no token-revoke endpoint, so server revoke is N/A and documented. |

## Diagnostics redaction

| ID | Requirement | Status |
|----|-------------|--------|
| SEC-11 | Auth headers, URL query tokens, and provider URLs containing credentials never appear in logs, crash reports, or user-visible error text. | Implemented in the provider layer — `SubsonicClient` maps every failure to a typed `ProviderFailure` and never puts the request URL, token, or salt in a message. App-level logging is minimal and does not log URLs. A lint/CI check to forbid `Log.*(url)` is a remaining hardening item. |
| SEC-12 | Sensitive media metadata is not sent anywhere off-device. | Implemented by absence — there is no analytics, crash reporter, or telemetry dependency in the build. |

## Telemetry and crash reporting

| ID | Requirement | Status |
|----|-------------|--------|
| SEC-13 | No telemetry, analytics, or advertising by default or otherwise in v0.1. | Implemented — verified by dependency inspection; ADR-001 records the decision. |
| SEC-14 | Any future crash reporting is opt-in with a pre-send preview. | Deferred — no crash reporting in v0.1. |

## OAuth (future providers)

| ID | Requirement | Status |
|----|-------------|--------|
| SEC-15 | OAuth adapters use an external browser (Custom Tab), PKCE, a `state` check, and a validated redirect. | Deferred — no OAuth providers in v0.1 (Subsonic is password auth). Contract noted for SEN-26 adapters. |

## Threat model (v0.1 surface)

- **Exported components:** only `MainActivity` (`LAUNCHER`) and `ResonaPlaybackService` (`exported="false"`, Media3 action filter). No content providers, no exported receivers (`UpdateResultReceiver` is private to the app). The media session is reachable only by the system media stack.
- **Imported files / share links:** v0.1 has no file import and registers no `VIEW`/`SEND` intent filters, so the app cannot be handed hostile URIs or media.
- **Media parsers:** all decoding is delegated to Media3/platform codecs on remote or verified-local content; Resona does no custom container parsing.
- **Permissions:** `INTERNET`, `ACCESS_NETWORK_STATE`, `WAKE_LOCK`, `FOREGROUND_SERVICE(_MEDIA_PLAYBACK)`, `POST_NOTIFICATIONS`, and `REQUEST_INSTALL_PACKAGES` + `UPDATE_PACKAGES_WITHOUT_USER_ACTION` for Resona's own updates (SEC-29). No storage, location, contacts, or "all files" access. Downloads write only to app-private `filesDir`.

## Remaining before SEN-38 can be marked Done

1. ~~SEC-2 per-account cleartext opt-in.~~ **Done** (commit `4b066c5`).
2. ~~SEC-5 redirect auth-stripping interceptor + test.~~ **Done** (commit `4b066c5`).
3. Device-only checks: invalid-certificate rejection against a real bad-cert host, expired-secret
   re-auth prompt, backup-inspection (`adb backup` shows no secret), and an account-removal
   secret-deletion assertion run on a device.
4. CI guard against logging URLs / headers (a lint rule or a `grep` check in the workflow).

## Server-side (SEN-90, `server:*` modules)

New requirements applying to the self-hosted server (client rules SEC-1..15 unchanged):

| ID | Requirement | Status |
|----|-------------|--------|
| SEC-16 | Server binds to a user-chosen host/port (default `127.0.0.1:8169`); HTTP is refused unless the user opts in per account, like SEN-2's `allowCleartext`. | Implemented (`ServerApp`, `--allow-cleartext`) |
| SEC-17 | User passwords stored only as salted BCrypt hashes; session tokens are random, stored as SHA-256 hashes with expiry. No password or raw token persists to disk or logs. | Implemented (`UserStore`, `SessionManager`) |
| SEC-18 | Server redaction: never log URLs (incl. stream URLs with tokens), request bodies, or credential material. Auto lookups (MusicBrainz / LrcLib / YouTube) are user-opt-outable per user. | Implemented (server logger allowlist; `MetadataEngine`, `LyricsEngine`) |
| SEC-19 | Threat model: `/api/auth/login` is the only unauthenticated endpoint besides `/health`; all library/stream/lyrics routes require a valid session or bearer token. | Implemented (`AuthRoutes`, auth interceptor) |
| SEC-20 | Exported surface: the server binds only what the user asked (`--host`); no default LAN exposure. | Implemented (default `127.0.0.1`) |
| SEC-21 | Server data directory (`~/.resona/server`) is private to the user account (0600), as are sqlite files. | Implemented (`ServerApp`, `Files.setPosixFilePermissions`) |
| SEC-22 | Dashboard + upload + YouTube import: signed-in (bearer) users manage users, browse the library, upload files, and import YouTube media; no anonymous write access. | Implemented (`webRoutes`, `/api/tracks/upload`, `/api/tracks/import`) |
| SEC-23 | Web clients (`/`, `/dashboard`) are self-only: same-origin scripts/styles/media, no third-party loads; `Referrer-Policy: no-referrer` (media URLs carry a media-only `?mt=` token), `X-Frame-Options: DENY`, `X-Content-Type-Options: nosniff`, CSP `default-src 'self'`; HTML is `no-store`. | Implemented (`ServerApi.serveWeb`) |
| SEC-24 | Admin dashboard API (`/api/admin/*`, `/api/users/{id}/role`, `/api/users/{id}/signout`) is admin-only; the last admin can't be demoted. Sessions record user agent and IP address (shown only to admins under Sessions & devices); the dashboard identifies a session by a 16-hex-char prefix of its token hash, never the token. The activity log is in memory only (300 entries), never includes passwords, tokens or credential-bearing URLs, and is lost on restart. Self-service password change needs the current password, enforces 8+ characters and signs out the user's other sessions. | Implemented (`AdminRoutes`, `ActivityLog`, `ServerStore.sessionDetails`; `ServerApiIntegrationTest`) |
| SEC-26 | Play history stays on the server: a user reads and deletes only their own plays; analytics and the play log are admin-only; deleting a user deletes their plays. Reported played time is capped at the track length + 60 s. Thumbnail uploads accept only JPEG/PNG up to 2 MB; listeners may only fill a missing thumbnail, admins may replace one. YouTube thumbnail lookups send only a video title and can be turned off (`RESONA_YOUTUBE_THUMBNAILS=0`). | Implemented (`HistoryRoutes`, `ServerApi` `PUT /api/thumbnails`, `VideoThumbnails`; `ServerApiIntegrationTest`, `VideoThumbnailsTest`) |
| SEC-25 | Session tokens are accepted only in the `Authorization` header, never as a URL parameter. Media routes (stream, thumbnails, album cover, subtitles) also accept a media-only token (`?mt=`, 12 h, stored as a SHA-256 hash so it survives a restart, tied to its session so logout/reset/revocation ends it). Sessions slide (180 days idle) up to 365 days after sign-in. The Android app keeps its session token encrypted with the Keystore (`ServerSessions`), bound to the server and user it was made for, and removes it on sign-out; a refused media token is replaced in the request (`MediaTokenInterceptor`), only for the server it belongs to. A configured admin password must be 8+ characters and not a placeholder or common password, or the server refuses to start. Docker publishes on `127.0.0.1`, runs as a non-root user, and bundles checksum-verified yt-dlp plus distro ffmpeg/aria2 unless built with `WITH_TOOLS=false` (`-slim`); link import is off unless `--enable-link-import` or an admin enables it (`settings.link_import`). | Implemented (`MediaTokens`, `ServerApi.authenticatedForMedia`, `ServerConfig.adminPasswordProblem`, `Dockerfile`; `MediaTokensTest`, `ServerApiIntegrationTest`, `AllConnectorsTest`) |
| SEC-27 | Link import and tool installs: import is admin-enabled only, admin-only to start. URLs must be http(s) (or `magnet:` with a btih/btmh hash); hosts resolving to loopback, private, link-local, CGNAT, ULA or multicast addresses are refused, re-checked on every redirect hop of direct downloads (redirects followed manually). Arguments to yt-dlp/aria2c are passed as an argv list after `--`, never through a shell; leading `-` is refused. Downloaded file names are sanitized and must be media. Tool installs (yt-dlp, ffmpeg) download from GitHub over HTTPS and must match the published SHA-256 sums before being made executable in `<data>/tools`. | Implemented (`routes/LinkImports.kt`, `tools/ToolManager.kt`; `LinkImportsTest`) |
| SEC-28 | Playback sync and device history are per user: `/api/playback` reads and writes only the caller's own state; device ids must be 8–64 `[A-Za-z0-9_-]` (anything else is dropped or refused); routine saves can't overwrite another device's newer state (409). The Android app's device id is random per install (`AppSettings.playbackDevice`), never a hardware/advertising id, and not included in settings backups. Desktop tray: binds 127.0.0.1 unless the user turns on "Allow other devices" (or `--host`); the generated first password is shown in the menu, never written to the log file. | Implemented (`PlaybackSyncRoutes`, `HistoryRoutes`, `desktop/DesktopTray.kt`; `ServerApiIntegrationTest`) |
| SEC-29 | Android updates come from this project's GitHub releases (`api.github.com`, then `github.com/senthiltechspot/resona/…` only). An APK is handed to Android only when its SHA-256 matches the release's published digest and it has the same package name, a higher version code and the same signing certificate as the installed app. Automatic install is off by default; checking can be turned off. The request carries no id, account or device data. Off in debug builds. | Implemented + tested (`update/Releases.kt`, `update/AppUpdater.kt`; `ReleasesTest`) |
| SEC-30 | No default or generated credentials: with no accounts, the first admin is created in the browser (`POST /api/auth/setup`), once, and only from loopback/private/CGNAT addresses (the proxy-reported client too) unless `RESONA_ALLOW_REMOTE_SETUP=1`. Forgotten usernames/passwords use a one-time recovery code made on the server machine (`--recovery-code`, tray, `resona-reset-password`): stored as a SHA-256 hash in the data dir (owner-only), 30 min, 5 wrong tries, single use; a reset signs that account out everywhere. | Implemented (`AccountSetupRoutes`, `RecoveryCodes`; `AccountSetupTest`) |
| SEC-31 | "Sign in with your phone" hands an account (server address, username, password) from a signed-in phone to a TV only on the local network, only to a private IPv4 address, end-to-end encrypted, and only when the phone has proof it reached the TV on screen. | Implemented + tested — `app/pairing`: ECDH P-256 per pairing, HKDF-SHA256, AES-256-GCM; the phone checks the TV's key against the QR fingerprint or the person types the 6-digit code derived from both keys (stops a device in the middle); the TV accepts an account only with that code or the QR's one-time secret, one phone at a time, and stops after 10 bad tries. A `resona://pair` link from another app never counts as proof (the code is still typed). Nothing is logged; `PairedAccount.toString()` omits the password. `PairingTest`. |
| SEC-32 | Live playback stream (`GET /api/playback/events`, SSE) and remote control (`POST /api/playback/command`): the session token is accepted only in the Authorization header (clients read the stream with fetch/OkHttp, never `EventSource`, so no token goes in a URL; the query carries only the device id and name). Frames and commands are delivered only to the caller's own user's streams; commands only to the named device of that user (another user's device id gets 409). At most 16 streams per user (the oldest is closed). Signing out closes that session's streams at once; a session revoked or expired otherwise (password change, admin, expiry, deleted user) ends at the next 20 s ping. The stream is never gzipped or cached (`Cache-Control: no-cache, no-transform`, `X-Accel-Buffering: no`). State lives in memory only; nothing new is stored or logged. | Implemented + tested (`PlaybackHub`, `PlaybackSyncRoutes`; `PlaybackPushTest`: header-only auth, `?token=` refused, isolation, command routing, sign-out and revocation end the stream; Android `PlaybackPushChannelTest`: header only, no token in URL) |
| SEC-33 | Network discovery: the server answers the app's UDP question only when it is not bound to loopback, only to private addresses, and says only the machine's name and HTTP port. | Implemented + tested (`net/LanDiscovery.kt`; `LanDiscoveryTest`) |
