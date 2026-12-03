# AGENTS.md

Guidance for AI agents working in this repository. Linear is the source of truth
for project scope and status; docs in this repo are the implementation detail.

## What Resona is

Resona is a free, open-source, privacy-first Android music player for personal
libraries (Kotlin, Jetpack Compose, Material 3, Media3). v0.1 is a reliable
Navidrome/OpenSubsonic client with a provider-independent library and queue.
There is **no central account, ads, analytics, or telemetry**; provider
credentials stay encrypted on-device.

## Current status (Sep 2026)

- **P0 Foundation: mostly done.** Architecture, provider contracts, error
  taxonomy, schema invariants, Room library (schema v5, migrations 1→2→3→4→5),
  credential store, original design system, navigation shell, CI, and sync
  state machines. See SEN-7/8/9/10/11/35/36/37/38/39/68/71.
- **P1 Navidrome MVP (v0.1): in progress.** Connect→sync→browse/search→play→
  download→airplane-mode journey reported end to end but each slice has open
  acceptance items (SEN-12..19, 41..44, 57, 69/70/74/80). Milestone `SEN-6`
  is the master roadmap; the MVP gate is `SEN-19`.
- **P2–P6: backlog.** ReplayGain/EQ, Android Auto/Cast, extra providers, smart
  library, on-device intelligence, social, etc. are all explicitly deferred
  (see `docs/traceability-register.md` and SEN-68 for deferral reasons). Do not
  treat a backlog issue as in scope for v0.1.

Before starting work read the plan: `SEN-6`, the owning issue
(`SEN-<n>`), and the relevant spec in `docs/`.

## Workflow with Linear

- One issue per change unit; issues live under the `SENTHILTECHSPOT` team.
  Statuses: Backlog, Todo, In Progress, Done (+ Duplicate/Canceled).
- **Start in Backlog; move to In Progress when coding begins; Done only when
  acceptance criteria + evidence exist** (fixture/device/build details). Never
  claim something is implemented from a page item alone.
- When a change advances an issue, in the **same commit** update its row in
  `docs/traceability-register.md` (maintenance rule, SEN-68).
- Dependencies between issues are represented as Linear blocked-by links; do
  not silently ship something a blocking issue foreclosed (e.g. SEN-71 governs
  the download engine; SEN-41 the playback lifecycle).
- Keep `docs/sync-state-machines.md`, `docs/security-and-privacy.md` (SEC-n),
  `docs/screen-states-and-accessibility.md` (UX-n), and
  `docs/performance-budgets.md` (PERF-n) in sync with code that touches those
  requirement IDs.

## Architecture and modules

UI renders immutable state; state holders call repositories; the local Room DB
is the read source; `MediaSessionService` owns playback. Dependency direction:
`app → core:designsystem, core:player, core:provider → core:model`;
`core:sync → core:data + core:provider`. Provider adapters must never depend on
Compose/screens/player UI. See `docs/architecture.md` and
`docs/architecture/ADR-001-foundation.md`.

- `app` — composition root (`ResonaDependencies.kt`, manual constructor DI, no
  Hilt/Koin), feature shell, `AccountManager`, settings, playback wiring.
- `core:model` — pure-JVM provider-independent domain values (`MusicModels.kt`).
- `core:provider` — provider contracts, typed failures, capability negotiation,
  Subsonic/Navidrome client. Pure JVM + kotlinx-serialization.
- `core:designsystem` — `ResonaTheme`/`ResonaTokens`, light + AMOLED-leaning
  dark schemes (original, no dynamic color), reusable components.
- `core:player` — Media3 `ResonaPlaybackService`, download services + mirror
  (`DownloadMirror`, Media3 `DownloadManager` is the single download owner).
- `core:data` — Room DB (schema v5), DAO, `LibraryRepository`
  (`OfflineFirstLibraryRepository`), `KeystoreCredentialStore`.
- `core:sync` — `LibrarySyncEngine`, `FavoriteSyncEngine`, `OutboxProcessor`.

Key architectural rules (do not regress):

1. `ProviderAccountId + remoteId` identifies a source; `RecordingId` (canonical)
   is separate. Stream URLs are transient, never identity.
2. Capabilities are tri-state (`Supported | Unsupported | Unknown`) and surface
   via capability values, never by branching on provider class.
3. Typed failures: `AuthenticationRequired, Forbidden, Unavailable, RateLimited,
   Unsupported, NotFound, MalformedData, StorageFull, Cancelled`. **Never put
   tokens, salts, passwords, or credential-bearing URLs in messages or logs.**
4. Queue/playlist entries carry their own ID; duplicate tracks are valid.
5. Durations in integer ms; timestamps UTC epoch ms; unknown year/codec/language
   are null. Credential handle persisted, credentials never.
6. Full-scan sync deletes only after a successful terminal page; interrupted
   syncs must not delete unseen rows.
7. Room migrations are exported (`core/data/schemas/`) and **non-destructive**;
   every version change needs a migration test. Never discard playlists,
   history, ratings, queue, download ownership, or account metadata.

## Build and verification

- Requires Android SDK 36 + JDK 17 (`local.properties` with `sdk.dir` or
  `ANDROID_HOME`). Pinned: Gradle 8.13, AGP 8.13.2, Kotlin 2.2.21, compile/
  target SDK 36, min SDK 24, Compose BOM 2026.03.01, Media3 1.10.1, Room 2.8.4,
  coroutines 1.10.2 (see `gradle/libs.versions.toml`).
- Standard verification (matches CI, `.github/workflows/android.yml`):
  `./gradlew test lintDebug :app:assembleDebug`. Add targeted module tests
  (`:core:model:test`, `:core:provider:test`, `:core:sync:test`, etc.) when
  your change is scoped to one module.
- Instrumented (device) tests: `./gradlew :core:data:connectedDebugAndroidTest`
  etc.; release gate also runs `:app:lintVitalRelease` (see `RELEASE.md`).
- No ktlint/spotless/detekt configured; `kotlin.code.style=official`, no
  `.editorconfig`. Formatting should match surrounding code.

## Testing conventions

- Unit tests in `src/test` (JVM): `kotlin.test` + `kotlinx-coroutines-test`;
  provider tests use OkHttp `MockWebServer`.
- Instrumented tests in `src/androidTest`: `androidx.test`, Room `room-testing`
  (schemas wired via `sourceSets["androidTest"].assets`).
- Sensitive areas must be tested: credential redaction, migration preservation,
  sync idempotency (duplicate/out-of-order pages, cursor loops, retry/backoff),
  queue invariants, download verification, interrupted/offline recovery. New
  bugs get regression tests.

## Security and privacy (SEC-n, `docs/security-and-privacy.md`)

- HTTPS by default; cleartext only via explicit per-account opt-in; never a
  global `usesCleartextTraffic`. Never override certificate validation.
- Strips auth params/headers across cross-origin redirects.
- Passwords only via `KeystoreCredentialStore` (AES/GCM in AndroidKeyStore);
  backup disabled; sign-out deletes secrets.
- v0.1 permission set is minimal: INTERNET, network state, WAKE_LOCK, FGS media
  playback, POST_NOTIFICATIONS. No storage/location/contacts.

## Out of scope conventions

- Never add analytics, crash reporting (without opt-in preview), or non-v0.1
  features (casting, extra providers, DSP, AI/social) behind a backlog issue.
- Build artifacts and research (`.fig`, `output/`, `tmp/`, `Untitled`) are not
  application inputs. Don't commit secrets, keystores, or signing material.
- Signing material: `resona-upload.jks` and `keystore.properties` are
  git-ignored local files; release signing via env vars
  `RESONA_KEYSTORE_FILE/_PASSWORD/_KEY_ALIAS/_KEY_PASSWORD`.

## Useful entry points

- `README.md` — overview + build. `RELEASE.md` — Play Store flow.
- `docs/architecture.md`, `docs/data-model.md` — contracts and schema rules.
- `docs/sync-state-machines.md` — sync/outbox/favorites/download states.
- `docs/traceability-register.md` — what is delivered vs deferred per issue.
- `docs/security-and-privacy.md`, `docs/screen-states-and-accessibility.md`,
  `docs/performance-budgets.md` — the per-area requirement status tables.