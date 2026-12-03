# Security policy

Resona Server holds people's music libraries and passwords, and it often runs on a home
network that is reachable from the internet. Security reports are taken seriously.

## Reporting a vulnerability

**Please do not open a public issue, discussion or pull request for a security problem.**

Report it privately through GitHub instead: open the repository's **Security** tab and choose
**Report a vulnerability**. Only the maintainers can see the report.

Please include:

- the affected component (server, web player, Android app) and version
- the steps to reproduce it, or a proof of concept
- what an attacker could do with it

What to expect:

- We aim to acknowledge reports within **3 days** and to give a first assessment within
  **7 days**.
- We'll keep you updated and agree a disclosure date with you. The default is 90 days, or
  sooner once a fix is released.
- With your permission, we'll credit you in the release notes.

## Supported versions

Resona is pre-1.0. Security fixes go into the **latest release** only. Please update before
you report a problem.

## Scope

In scope:

- authentication, sessions and user management in Resona Server
- the HTTP API, streaming, uploads and imports
- the web player and dashboard (XSS, CSRF, token leaks)
- path traversal or file access outside the configured library and data folders
- credential handling in the Android app (Keystore storage, redaction from logs, cleartext
  handling)

Out of scope:

- servers deliberately exposed over plain HTTP, or with weak admin passwords chosen by the
  operator
- problems in third-party services Resona talks to (MusicBrainz, LrcLib, YouTube)
- denial of service that needs an already-authenticated admin account

## Hardening advice for operators

- Set a strong admin password before the first start (`RESONA_ADMIN_PASSWORD`).
- Keep the server on `127.0.0.1` (the default; the provided `docker-compose.yml` also
  publishes the port on `127.0.0.1` only) and put a reverse proxy with HTTPS in front if you
  expose it.
- Mount your media folder read-only, as the provided `docker-compose.yml` does.
- Leave link import off unless you need it; it runs `yt-dlp` on links your users submit.

## How sessions work

Session tokens are sent only in the `Authorization: Bearer` header. Media URLs (streams,
artwork, subtitles) carry a separate media-only token (`?mt=`) that expires after 12 hours,
works only on media routes, and stops working when its session ends. Sessions extend while in
use, up to 30 days after sign-in; resetting a password signs that user out everywhere.
