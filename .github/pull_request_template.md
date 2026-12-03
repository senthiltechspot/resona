## What and why

<!-- What does this change, and which issue does it fix? e.g. "Fixes #123" -->

## How it was tested

<!-- Commands you ran, devices or browsers you tried, and screenshots for UI changes. -->

## Checklist

- [ ] `./gradlew test lintDebug :app:assembleDebug` passes (for server-only changes: `RESONA_SERVER_ONLY=1 ./gradlew test`)
- [ ] New behaviour has tests; bug fixes include a regression test
- [ ] Docs updated if behaviour, the API or the database schema changed
- [ ] No telemetry, and no secrets in logs or error messages
- [ ] Every commit is signed off (`git commit -s`): I agree to the [DCO](https://developercertificate.org/)
- [ ] I understand that changes inside `server/` are AGPL-3.0 and everything else is Apache 2.0
