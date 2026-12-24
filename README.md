# Resona

Resona is a **self-hosted music & video server** plus players: the server owns your library,
users, sessions, lyrics and artwork, and you listen from any browser or from the Android app.
Think Navidrome/Jellyfin, but one small server you run yourself with no accounts, ads or
telemetry. See [ADR-003](docs/architecture/ADR-003-self-hosted-server.md) and
[`docs/traceability-register.md`](docs/traceability-register.md).

## What you get

- **Library**: scan folders, a WebDAV share, or upload files in the dashboard; tags are read from
  the files, and MusicBrainz/LrcLib/YouTube lookups fill in artwork, metadata and lyrics.
- **Web player** at `/`: albums, artists, songs, recently added and search; audio **and video**
  playback, queue, seek/volume, synced lyrics, OS media-key support. Works in Chrome/Firefox/Safari
  on **Linux, macOS and Windows** with nothing to install.
- **Dashboard** at `/dashboard`: create/delete users, reset passwords, upload audio/video files,
  import media from a link (direct file, YouTube and other sites, magnet), rescan the library, and see **analytics** (plays, time played,
  top songs/artists/listeners, a play log).
- **History**: every user sees what they've listened to and watched, and can delete it.
- **Video thumbnails**: embedded artwork, else the YouTube thumbnail for YouTube downloads, else a
  frame from the video. `RESONA_YOUTUBE_THUMBNAILS=0` turns off YouTube lookups;
  `RESONA_FFMPEG_PATH` points at a custom `ffmpeg`.
- **Android app**: connect with the server URL + any server account (username + password).

## Quick start: Docker (recommended)

```bash
cp .env.example .env          # optionally set RESONA_MEDIA_DIR
mkdir -p media                # your existing music/video folder, or point RESONA_MEDIA_DIR at it
docker compose up -d --build
```

Open <http://localhost:8169> and create your admin account (the first visit asks for it; after
that the page only offers sign-in). <http://localhost:8169/dashboard> is the admin dashboard.
The media folder is mounted **read-only** at `/media`; uploads and the database live in
`./resona-data` (back that up). The container runs as a non-root user.

The port is published on **127.0.0.1 only**, so other devices can't reach it yet. Put a reverse
proxy with HTTPS in front (Caddy, nginx, Traefik), or on a trusted LAN change the port mapping in
`docker-compose.yml` to `"8169:8169"`, and add `"8169:8169/udp"` so the app finds the server at once.

Prebuilt images are published for each release: `ghcr.io/senthiltechspot/resona:<version>`
(Intel and ARM, e.g. Raspberry Pi). It includes ffmpeg, yt-dlp and aria2c; `:<version>-slim`
leaves them out (smaller, no link import or ffmpeg thumbnails).

## Desktop app (macOS, Windows, Linux)

The installers on the [releases page](https://github.com/senthiltechspot/resona/releases) run
Resona Server as a desktop app with an icon in the **menu bar** (macOS) or **system tray**
(Windows/Linux). On first start it opens your browser to create the admin account. Its menu
shows whether the server is running and a **To do** list: creating that account, adding a music
folder, installing ffmpeg / yt-dlp, and **Allow other devices on my network** so phones can
connect. It also has music folders, rescan, start at login, open data folder / log,
**Forgot a username or password…** and quit. Data lives in `~/.resona/server`; the log in
`~/.resona/server/logs/server.log`.

- **Windows** opens no console window; the icon sits in the system tray (it may be under the ^
  arrow). For the command line, use `resona-server-cli.exe` in the install folder.
- **Linux desktops** without a tray (e.g. GNOME without the AppIndicator extension) get a small
  Resona Server window instead. On a server without a display (SSH, systemd, Docker) there is no
  tray or window at all: it simply runs as a server.
- Run with `--no-tray` for a plain console server anywhere.

## Quick start: Linux installer (Jellyfin-style)

On a systemd host, `install.sh` sets up the server end to end: it creates a `resona` system user,
installs the distribution to `/opt/resona`, puts data in `/var/lib/resona`, config in
`/etc/resona/resona.env`, scans `/srv/music` and installs the systemd unit, and installs
`ffmpeg`, `aria2` and `yt-dlp` (skip with `--no-deps`). Add `--with-link-import` to also turn on
link imports. It is
idempotent — re-run it to upgrade.

From a source checkout (needs JDK 17):

```bash
./install.sh                         # builds with RESONA_SERVER_ONLY=1, then installs
```

From a prebuilt `installDist` directory or release archive (no source checkout needed):

```bash
curl -fsSL https://raw.githubusercontent.com/senthiltechspot/resona/main/install.sh -o install.sh
chmod +x install.sh
./install.sh --dist-dir /path/to/resona-server
```

The first run asks for an admin password; leave it empty (or run without a terminal) to create
the admin account in your browser instead. The server binds `127.0.0.1:8169` by
default. For LAN access set `RESONA_HOST=0.0.0.0` in `/etc/resona/resona.env` and put a TLS
reverse proxy in front — do not expose plain HTTP.

Useful flags: `--prefix`, `--data-dir`, `--config-dir`, `--media-dir`, `--host`, `--port`,
`--user`, `--admin-user`, `--with-link-import`, `--no-service`, `--dry-run` (with `--dist-dir`).
To remove the service and binaries while keeping your library:

```bash
sudo ./install.sh --uninstall        # add --purge-data to delete data + config too
```

## Quick start: native (Linux, macOS, Windows)

Requires **JDK 17** (no Android SDK needed for the server).

```bash
./gradlew :server:server:installDist
server/server/build/install/resona-server/bin/resona-server --scan-root /path/to/music
```

On Windows use `server\server\build\install\resona-server\bin\resona-server.bat`. Release
archives: `./gradlew :server:server:distZip` (or `distTar`).

| Option | Env var | Default |
| --- | --- | --- |
| `--host` | `RESONA_HOST` | `127.0.0.1` |
| `--port` | `RESONA_PORT` | `8169` |
| `--data-dir` | `RESONA_DATA_DIR` | `~/.resona/server` |
| `--scan-root` (repeatable) | `RESONA_SCAN_ROOTS` (path-separated) | none |
| `--webdav-url/user/pass` | `RESONA_WEBDAV_URL/USER/PASS` | none |
| `--admin-user` | `RESONA_ADMIN_USER` | `admin` |
| `--admin-password` | `RESONA_ADMIN_PASSWORD` | none: create the account in the browser |
| `--reset-admin-password` | `RESONA_RESET_ADMIN_PASSWORD=1` | off |
| `--enable-link-import` | `RESONA_ENABLE_LINK_IMPORT=1` | off |

A configured admin password must be at least 8 characters; placeholders such as `change-me` and
commonly guessed passwords are refused (the server exits with an explanation).

`resona-server --help` prints the same list.

### First run

No account is made up for you. Open Resona in a browser and the first visit asks you to **create
the admin account** (username and password). For safety this works only from the server's own
computer or local network (an SSH tunnel counts); set `RESONA_ALLOW_REMOTE_SETUP=1` for one start
if you really must create it from elsewhere. Once an account exists the page only offers sign-in.

For scripted installs, `--admin-user/--admin-password` (or the env vars) create the first admin
at startup instead.

Then create accounts for everyone else in the dashboard (**Users**), and hand out the server URL.

### Forgot a username or password

Passwords are stored as BCrypt hashes, so they cannot be read back. Make a **one-time recovery
code** on the server's computer; the code shows every account name and lets you set a new
password (other sessions of that account are signed out). It works once, for 30 minutes.

| How Resona runs | Make a code |
| --- | --- |
| Desktop app (macOS, Windows, Linux) | Resona menu → **Forgot a username or password…** (opens the browser) |
| `install.sh` (systemd) | `sudo resona-reset-password` |
| Docker | `docker exec resona /app/bin/resona-server --recovery-code` |
| Anything else | `resona-server --recovery-code --data-dir <data dir>` (Windows: `resona-server-cli`) |

Open the printed link, or choose **Forgot username or password?** on the sign-in page and type the
code. Another admin can also set a new password from Dashboard → Users.

The older startup reset still works:

```bash
resona-server --data-dir <same data dir> --admin-user <name> --admin-password <new> --reset-admin-password
```

Or with Docker Compose, add to `.env` and restart:

```
RESONA_ADMIN_USER=admin
RESONA_ADMIN_PASSWORD=a-new-strong-password
RESONA_RESET_ADMIN_PASSWORD=1
```

Existing signed-in sessions are invalidated by the reset. Run without the reset flag afterwards so
the password is not reapplied on every start.

## Installers

Each release on [GitHub](https://github.com/senthiltechspot/resona/releases) includes installers
that bundle their own Java runtime: `.deb` and `.rpm` for Linux, `.msi` for Windows, `.dmg` for macOS
(Apple silicon and Intel), plus a plain `.zip`/`.tar` for any OS with Java 17, and a `SHA256SUMS`
file to check downloads.

- **Windows**: the installer is not code-signed yet, so SmartScreen may say "Windows protected your
  PC". Choose **More info → Run anyway** after checking the file against `SHA256SUMS`.
- **macOS**: the app is not notarized yet, so macOS says it "can't be opened". Drag resona-server
  to Applications, try to open it once, then go to **System Settings → Privacy & Security** and
  choose **Open Anyway**. Or run `xattr -dr com.apple.quarantine /Applications/resona-server.app`.

Build an installer yourself with
`RESONA_SERVER_ONLY=1 ./gradlew :server:server:jpackageInstaller -PinstallerType=dmg` (use the
type for your OS: `deb`, `rpm`, `dmg`, `msi`).

## Playing music

- **Browser (Linux/macOS/Windows)**: open `http://<server>:8169/`, sign in, click any track.
  Video files open in a player overlay; audio keeps playing while you browse.
- **iPhone and iPad**: open the server's address in Safari, then Share → **Add to Home Screen**. The
  player opens full screen from its own icon; sign in there once.
- **Android**: build with `./gradlew :app:assembleDebug`, then connect with the server URL,
  username and password. Cleartext HTTP is allowed only if you opt in per account (LAN use).

## Importing from links (optional, off by default)

The dashboard (Uploads) can download media from:

- a **direct link** to a media file (`.mp3`, `.flac`, `.mp4`, …) — no extra tools needed;
- a **site link** — YouTube, Dailymotion, Vimeo, SoundCloud, Bandcamp and the other sites
  [yt-dlp](https://github.com/yt-dlp/yt-dlp) supports (needs `yt-dlp`, and `ffmpeg` for MP3/merging);
- a **magnet link** (needs `aria2c`).

It is **off by default**. An admin turns it on in *Dashboard → Settings → Imports and tools*, or
start the server with `--enable-link-import` / `RESONA_ENABLE_LINK_IMPORT=1`. The same card shows
which tools were found and can **install or update yt-dlp and ffmpeg** into `<data>/tools`
(downloaded from GitHub and checked against the published SHA-256 sums; ffmpeg has no macOS build,
use `brew install ffmpeg`). Tools are looked up in `RESONA_YTDLP_PATH` / `RESONA_FFMPEG_PATH` /
`RESONA_ARIA2C_PATH`, then `<data>/tools`, then `PATH`. The default Docker image already has all three.

Choose **Audio (MP3)**, **Video (MP4)** or **Both** for site links. Imports run in the background
(two at a time) with progress and cancel. Limits: `RESONA_YTDLP_TIMEOUT_SECONDS` (default `1800`),
`RESONA_TORRENT_TIMEOUT_SECONDS`, `RESONA_IMPORT_MAX_MB` for direct links (default `8192`). Links to
loopback or private network addresses are refused. Only download content you have the right to
use on your server.

## Streaming videos

Music videos are large (100–200 MB, sometimes 4K AV1 that phones decode in software). With ffmpeg
available, the server makes two lighter copies of every video in `<data>/streams/` after each scan,
upload or import, one at a time at low priority:

- **sound only** (`/api/tracks/stream?id=…&variant=audio`): AAC in MP4, a few MB. The Android app
  uses it when a video plays as a song (Music mode); made on demand if not ready yet.
- **720p H.264** (`variant=video`): about 2.5 Mbit/s with the index first, so it starts at once on
  any phone or TV. Served only once it is ready; until then the original is sent.

`GET /api/streams` lists the ready ids and the progress (also shown under *Dashboard → Uploads &
imports*). Copies are plain files served with byte ranges, so seeking and caching work as usual;
originals are never changed. Expect roughly half the videos' size on disk. Turn it off with
`RESONA_STREAM_OPTIMIZE=false`.

## Lyrics

Lyrics load automatically: a sidecar `.lrc`/`.txt` next to the media file wins, otherwise the
server queries LrcLib in the background (YouTube titles are cleaned first, so
"Song (Official Video) | Label" still matches). In the web player open **Aa** to:

- **Find online** — browse LrcLib matches (synced/plain + duration) and apply one.
- **Edit** — paste or fix LRC, insert a timestamp at the current playback position, save, or
  remove lyrics. Saved lyrics are stored on the server and shared by all clients.

`GET /api/lyrics`, `GET /api/lyrics/search`, `GET /api/lyrics/candidate`,
`POST /api/lyrics/fetch`, `PUT /api/lyrics` and `DELETE /api/lyrics` (all `?trackId=`).

## HTTPS and remote access

Keep the server on `127.0.0.1` and put a TLS reverse proxy in front of it (Caddy example):

```
music.example.com {
    reverse_proxy 127.0.0.1:8169
}
```

nginx: proxy `/` to `http://127.0.0.1:8169` with `proxy_set_header Host $host;` and
`proxy_buffering off;` (streaming). Then open `https://music.example.com`.

## Running as a service

`install.sh` installs the hardened `deploy/resona-server.service` unit (read-only media, writable
data dir) and starts it for you. For a manual install, copy the unit to
`/etc/systemd/system/`, adjust the paths if needed, then:

```bash
sudo systemctl daemon-reload
sudo systemctl enable --now resona-server
```

## Verify / build

```bash
./gradlew test lintDebug :app:assembleDebug        # Android + all modules
RESONA_SERVER_ONLY=1 ./gradlew :server:server:installDist   # server without an Android SDK
```

## Docs

- [ADR-003](docs/architecture/ADR-003-self-hosted-server.md) — server architecture and API.
- [`docs/architecture.md`](docs/architecture.md), [`docs/data-model.md`](docs/data-model.md)
- [`docs/security-and-privacy.md`](docs/security-and-privacy.md) — SEC-16..23.
- [`docs/traceability-register.md`](docs/traceability-register.md) — delivered vs deferred.

## Contributing

Bug reports, fixes and translations are welcome. Read [`CONTRIBUTING.md`](CONTRIBUTING.md)
first; every commit needs a DCO sign-off (`git commit -s`). Report security problems privately
as described in [`SECURITY.md`](SECURITY.md), not in public issues.

## License

Resona is free and open source, under two licences:

- **Resona Server** (everything in [`server/`](server/)) is licensed under the
  [GNU AGPL v3.0](server/LICENSE). If you run a modified server for other people, you must
  offer them its source code.
- **The apps and shared libraries** (everything else, including the Android app) are licensed
  under the [Apache License 2.0](LICENSE).

Third-party notices are in [`NOTICE.md`](NOTICE.md).
