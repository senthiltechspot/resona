# Contributing to Resona

Thanks for helping. Resona is a self-hosted music and video server with players for the web and
Android, and iOS is planned. It is free, open source, and has **no accounts, ads, analytics or
telemetry**. Please keep it that way.

## Ways to help

- **Report a bug.** Open an issue with the *Bug report* template. Include your Resona version,
  your platform (Android version, OS, or Docker), and the steps to reproduce it.
- **Suggest a feature.** Use the *Feature request* template. Explain the problem first and the
  solution second.
- **Translate.** Android strings live in `app/src/main/res/values-*/strings.xml`.
- **Fix something.** Small fixes can go straight to a pull request. For anything larger, open an
  issue first so we can agree on the approach before you spend time on it.

Security problems are the exception: **do not open a public issue.** Follow
[`SECURITY.md`](SECURITY.md).

## Repository layout

| Path | What it is | Licence |
|------|------------|---------|
| `app/` | Android app (Kotlin, Jetpack Compose, Media3) | Apache 2.0 |
| `core/*` | Shared libraries: model, provider, data (Room), sync, player, design system | Apache 2.0 |
| `server/*` | Resona Server: scanner, lyrics, metadata, HTTP API, web player and dashboard | AGPL-3.0 |
| `docs/` | Architecture, data model, security and accessibility requirements | Apache 2.0 |

Architecture rules are in [`docs/architecture.md`](docs/architecture.md) and the ADRs in
[`docs/architecture/`](docs/architecture/). Please read the ADR for the area you are changing.

## Licensing of contributions

Contributions are accepted under the licence of the files they change: **AGPL-3.0 inside
`server/`, Apache 2.0 everywhere else.** Code must not move from `server/` into the apps or
`core/*`, because that would bring AGPL code into Apache-licensed parts.

We use the [Developer Certificate of Origin](https://developercertificate.org/) instead of a
CLA. Sign off every commit to confirm you wrote the change or have the right to submit it:

```bash
git commit -s -m "Fix seek past end of track"
```

This adds a `Signed-off-by: Your Name <you@example.com>` line. Commits without it cannot be
merged. A GitHub `noreply` address is fine.

## Development setup

You need **JDK 17**. The Android parts also need the **Android SDK 36** (set `sdk.dir` in
`local.properties`, or `ANDROID_HOME`).

```bash
./gradlew test lintDebug :app:assembleDebug
```

To work on the server only, with no Android SDK installed:

```bash
RESONA_SERVER_ONLY=1 ./gradlew :server:server:test :server:server:installDist
```

```bash
./server/server/build/install/resona-server/bin/resona-server --scan-root ~/Music
```

The server then listens on `http://127.0.0.1:8169/`.

Device tests (Room migrations, credential store):

```bash
./gradlew :core:data:connectedDebugAndroidTest
```

## Pull request checklist

- [ ] The change is focused: one fix or feature per pull request.
- [ ] `./gradlew test lintDebug :app:assembleDebug` passes. For server-only changes,
      `RESONA_SERVER_ONLY=1 ./gradlew test` passes.
- [ ] New behaviour has tests, and bug fixes have a regression test.
- [ ] Formatting matches the surrounding code (`kotlin.code.style=official`).
- [ ] Docs are updated if behaviour, the API or the database schema changed.
- [ ] Every commit is signed off (`git commit -s`).

## Rules that keep Resona trustworthy

These come up in review, so check them before you open a pull request:

1. **No telemetry.** No analytics, crash reporting or tracking SDKs, not even opt-out ones.
2. **Never log secrets.** Passwords, tokens, salts and URLs that carry credentials must never
   appear in logs, error messages or exceptions.
3. **Database migrations must keep data.** Every Room schema change ships an exported schema, a
   migration, and a migration test. Never drop playlists, history, ratings, the queue,
   downloads or account data.
4. **HTTPS by default.** Plain HTTP is allowed only through an explicit per-server opt-in. Never
   disable certificate validation globally.
5. **Minimal permissions.** Don't add Android permissions without discussing it in an issue
   first.
6. **Original design.** Colours, radii, spacing and type live in
   [`design/tokens.json`](design/tokens.json). Change them there, run
   `./gradlew generateDesignTokens`, and commit the generated files; CI runs
   `checkDesignTokens`. Don't add literal colours to Compose or CSS, and don't copy another
   product's colours, icons or layouts.
7. **Network lookups the user can see.** Every lookup to a third party (MusicBrainz, LrcLib and
   so on) must be documented and possible to turn off.

## Code of conduct

Everyone taking part must follow our [Code of Conduct](CODE_OF_CONDUCT.md).
