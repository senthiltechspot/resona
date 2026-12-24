# Releasing Resona

## Releasing a version (server, installers, Docker, Android)

1. Set `resonaVersion` and raise `resonaVersionCode` in `gradle.properties`.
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
release build still runs but produces an **unsigned** APK.

## 3. Build the APK

```bash
./gradlew :app:assembleRelease
```

Output: `app/build/outputs/apk/release/`. Check the signature with `apksigner verify --print-certs`.

The app is not on Google Play. People install the APK from the website or the GitHub release, and the
app updates itself from the latest GitHub release. For that to work every release needs:

- a higher `resonaVersionCode` than the one before (Android refuses anything else);
- the same signing key, always. Losing it means everyone has to uninstall and install again;
- the asset name `resona-android-X.Y.Z.apk`, with the SHA-256 digest GitHub adds to uploaded files;
- to be published as a normal release, not a draft or pre-release.

## Checklist before a release

- [ ] `./gradlew test` green
- [ ] `./gradlew :core:data:connectedDebugAndroidTest` green (migration + credential tests)
- [ ] `./gradlew :app:lintVitalRelease` clean
- [ ] Manual pass: add a Navidrome account, browse, play, background playback, airplane mode
- [ ] Update an installed older version from inside the app after publishing
