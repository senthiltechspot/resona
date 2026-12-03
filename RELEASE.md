# Resona release & Play Store submission

## Releasing a version (server, installers, Docker, Android)

1. Set `resonaVersion` (and bump `resonaVersionCode` for the Play Store) in `gradle.properties`.
2. Move the `[Unreleased]` notes in `CHANGELOG.md` under a `## [x.y.z]` heading.
3. Commit, then tag and push: `git tag vX.Y.Z && git push origin vX.Y.Z`.
4. `.github/workflows/release.yml` builds and publishes a GitHub release with: the Android APK
   and AAB, the server `.zip`/`.tar`, installers (`.deb`, `.rpm`, macOS `.dmg` for Apple silicon
   and Intel, Windows `.msi`), `SHA256SUMS`, and Docker images
   `ghcr.io/<owner>/resona:X.Y.Z`, `:latest` and `:X.Y.Z-link-import` (amd64 + arm64).
5. For a signed Android build, add these repository secrets: `RESONA_KEYSTORE_BASE64`
   (`base64 -i resona-upload.jks`), `RESONA_KEYSTORE_PASSWORD`, `RESONA_KEY_ALIAS`,
   `RESONA_KEY_PASSWORD`. Without them the APK/AAB are unsigned.

Run the workflow by hand ("Run workflow") to build everything without publishing.


## 1. One-time: create an upload keystore

Run this yourself (never share the passwords, never commit the file):

```bash
keytool -genkeypair -v \
  -keystore resona-upload.jks \
  -alias resona-upload \
  -keyalg RSA -keysize 4096 -validity 10000
```

Move `resona-upload.jks` somewhere outside the repo (e.g. `~/keys/`).

## 2. One-time: point the build at it

Create `keystore.properties` in the repo root (git-ignored):

```properties
storeFile=/Users/you/keys/resona-upload.jks
storePassword=****
keyAlias=resona-upload
keyPassword=****
```

CI alternative — set `RESONA_KEYSTORE_FILE`, `RESONA_KEYSTORE_PASSWORD`,
`RESONA_KEY_ALIAS`, `RESONA_KEY_PASSWORD` instead. If neither is present the
release build still runs but produces an **unsigned** AAB.

## 3. Build the release bundle

```bash
./gradlew :app:bundleRelease
```

Output: `app/build/outputs/bundle/release/app-release.aab`

Verify the signature:

```bash
jarsigner -verify -verbose -certs app/build/outputs/bundle/release/app-release.aab
```

### Reproducibility notes

- The build is pinned in `gradle/libs.versions.toml` (Gradle 8.13, AGP 8.13.2,
  Kotlin 2.2.21, compile/target SDK 36, min SDK 24). Run `./gradlew
  :app:dependencies` to regenerate the full transitive tree.
- Release signing uses only the upload keystore; Play App Signing re-signs with
  the app signing key, so the published APK is not byte-identical to the local
  bundle. Deterministic *source* builds are not a v0.1 goal.
- The AAB is deterministic given a fixed toolchain; record the toolchain
  (`java -version`, `sdkmanager --version`) with every release.

## 4. Submit to Play Console

1. Create the app at <https://play.google.com/console> (package `app.resona`).
2. Enroll in **Play App Signing** (recommended) — upload the AAB; Google
   re-signs with the app signing key and your `.jks` stays the upload key.
3. Complete the required declarations before the first release:
   - Privacy policy URL
   - Data safety form — Resona collects no analytics/ads/telemetry; provider
     credentials are stored encrypted on-device only.
   - Content rating questionnaire
   - Target audience
4. Upload `app-release.aab` to a **Closed testing** track first, then promote
   to Production after review.

## Version bumps

Edit `versionCode` (integer, must increase every upload) and `versionName`
in `app/build.gradle.kts`.

## Pre-submission checklist

- [ ] `./gradlew test` green
- [ ] `./gradlew :core:data:connectedDebugAndroidTest` green (migration + credential tests)
- [ ] `./gradlew :app:lintVitalRelease` clean
- [ ] Manual pass: add a Navidrome account, browse, play, background playback, airplane mode
- [ ] Screenshots + feature graphic prepared for the listing
