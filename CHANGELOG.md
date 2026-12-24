# Changelog

All notable changes to Resona. Versions follow [semantic versioning](https://semver.org/);
the server and the Android app share one version (`resonaVersion` in `gradle.properties`).

## [Unreleased]

## [0.2.14]

### Added
- **Web player: install it on an iPhone, iPad or computer.** Opened from the Home Screen it runs full
  screen with its own icon. On an iPhone, Account → Add to Home Screen shows the steps; Chrome and Edge
  show their own install prompt.
- **Web player on phones:** the Playing page has full controls (seek, previous, shuffle, repeat), and
  album and artist pages have a back button. Music, Video, Lyrics and Queue sit on one line.

### Fixed
- Web player on phones: the page no longer zooms in when you tap a text field, the status and tab bars
  match the page in light mode, albums and artists open on the first tap instead of the second, the
  username keyboard starts in lowercase, and "Remove from queue" is visible without a mouse.

## [0.2.13]

### Added
- **Android: updates without an app store.** Resona looks for new versions on GitHub and installs
  them from inside the app. Settings → App updates has two switches: "Look for new versions" (on)
  and "Update automatically" (off). A download is installed only if its SHA-256 matches the release
  and it is signed with the same key as the installed app.
- **Slow connections.** The server makes a ~96 kbit/s copy of a song the first time it is asked for
  (`variant=low` on `/api/tracks/stream`). The app and the web player switch to it when playback
  stalls or the connection is slow. Android: Settings → Streaming quality (Automatic, Original,
  Data saver).
- **Server: answers the app's network search** (UDP, same port number as HTTP), so it is found at
  once and by name. With Docker, publish `8169:8169/udp` as well.

### Changed
- **You stay signed in.** Sessions last 180 days without use and up to a year (was 7 and 30 days),
  and the app keeps its session between launches instead of signing in again each time.
- **Android: one player at the bottom.** When another device plays, the mini player shows that device
  instead of a second bar on top of it, and the Continue card on Home hides while a player shows.
- **The queue shows what already played**, in the app and the web player: Previous, Now playing and
  Next up. Tap any song to go to it.
- The in-app update through Google Play is gone.

### Fixed
- **Nothing played after the server restarted or the app was open for a while.** Stream links carry a
  token that only lived in the server's memory. Tokens now survive restarts, and the app and the web
  player get a new one and carry on when an old one is refused.
- **Playback stopped away from home.** A dropped connection is retried and playback continues where
  it was; the phone stays awake while it streams; following the network from Wi-Fi to mobile data
  works; the next song is no longer fetched while the current one is still loading.
- **Devices no longer pause each other** when a start hasn't reached the server yet, and a browser that
  finished its queue no longer shows as playing on the other devices.
- **Web: tapping a song in a playlist started the playlist from the top.**
- **Android: servers on the network weren't found** when mobile data was the default connection, or
  when the scan ran out of time.

## [0.2.12]

### Added
- **Server: light streaming copies of videos.** After each scan, upload or link import the server
  uses ffmpeg (at low priority, one at a time) to make two extra copies of every video in
  `<data>/streams/`: its **sound only** (AAC, copied without re-encoding when it already is AAC or
  MP3) and a **720p H.264** copy (~2.5 Mbit/s, starts at once). Ask for them with
  `variant=audio|video` on `/api/tracks/stream`; `/api/streams` lists which are ready and how the
  work is going, and the dashboard's Uploads & imports page shows it. Originals are never touched;
  copies of changed or removed files are deleted. `RESONA_STREAM_OPTIMIZE=false` turns it off.
- **Android: videos stream lighter.** Music mode (the Song view of a video) now streams only the
  sound (a few MB instead of 100+), switching in place at the same position; Video plays the 720p
  copy when the server has one ("Light video streaming" in Settings, on by default). Now Playing
  shows how much has loaded ahead of the playhead, and "Loading…" while it waits.

### Fixed
- **Server: playback stuck loading.** Every stream request read the track's embedded cover art
  (up to a few MB) from the database; under load SQLite reported "Out of memory" and the stream
  failed, so players spun forever. Everyday reads no longer load the cover.
- **Link imports pick H.264 up to 1080p** instead of the site's best (often 4K AV1/VP9, three times
  the size and decoded in software on most phones and TVs).
- **Import progress no longer flickers or jumps back.** A video download counts its picture and
  sound parts as one bar; the dashboard updates rows in place, and the app keeps each row's bar.

## [0.2.11]

### Changed
- **Android TV: a remote-first redesign.** Tabs (Home, Search, Library, Settings) now run across the
  top with the sound-bars mark and a Now Playing pill; Up from any page lands on the current tab and
  Down returns to the page. Focus is always a white, lifted highlight and the current choice is mint,
  so the two never look alike; text and controls are sized for the sofa.
  - **Home** opens on a Continue listening card (Resume, Shuffle, Open album) with Resume focused.
  - **Library** and **Settings** use a side list with coloured icons; moving over a Settings
    category shows it. **Exit Resona** sits at the end of Settings, and Back on Home asks before
    leaving.
  - **Search** has one wide field ("Press OK, then speak or type") and filters with icons.
  - **Now Playing** has a Song · Video · Lyrics switch, a large transport with play/pause focused,
    and every action (Like, Add to list, Up next, Full screen, Sleep, Speed, Equalizer, More) as a
    labelled button across the full width.
  - **Album, playlist, artist and song-list pages** get a round back button, a larger title, a
    wide Play button with Shuffle beside it, sort, select and filter controls as large buttons, and
    song rows that turn white when focused.
  - **Sleep timer and playback speed** open as a centred panel with large buttons (no drag handle to
    land on first); Back closes it.
- **Phone: a consistent refresh.** Home opens on a Continue listening card (Resume, Shuffle, Open
  album). Now Playing gets the same Song · Video · Lyrics switch, a full-width transport and a bottom
  row for output, Add, Sleep and Up next. Settings and Library use grouped lists with coloured icon
  tiles; Search filters have icons. The mini player is inset from the edges with its progress line
  inside the card.

### Fixed
- **Equalizer colours** now match the rest of the app (the app's dark green-black and mint, not a
  separate blue-grey).

## [0.2.10]

### Added
- **Live playback across your devices.** Signed in as the same user on the web player, phones and
  Android TV, each device now shows what the others play as it happens: "Playing on <device>"
  (or "Paused on") with the song, progress that moves, and remote controls for play/pause,
  previous/next and seek, plus **Play here** to move playback over. Starting playback on one device
  still pauses the other, now within a moment instead of seconds. The server pushes every change
  over one live connection per device (`/api/playback/events`, authenticated like every other call,
  never with a token in the URL) that reconnects by itself; with a server or network that can't hold
  it open, devices fall back to checking now and then. "Continue from <device>" stays for a device
  that went away.

### Changed
- **Web player: no more loading-bar flicker.** Playback sync no longer polls the server, and
  background requests (sync, play history, media-token refresh) never show the top loading bar.
- **Android app: no polling for playback sync.** The app keeps the live connection only while it is
  on screen or playing, and saves its position less often (every 30 s, plus at once on play, pause,
  seek and song change), so it does less in the background than before.

### Fixed
- **Android TV: smooth video.** On TVs and low-memory devices the app no longer copies video frames
  for the ambient glow or blurs the background behind Now Playing, and no device decodes a video's
  picture while nothing on screen shows it (the sound plays on; the picture comes back as soon as a
  video view does). Moving around the app while a video plays no longer stutters.
- **Android TV: full-screen video controls.** Full screen now takes the remote: play/pause, skip,
  seek and settings appear on screen, and Back returns to Now Playing. The small picture behind it
  is no longer kept running at the same time.

## [0.2.9]

### Added
- **Android TV: sign in with your phone.** A TV that isn't signed in now opens on a QR code. Scan
  it with Resona on a phone that's already signed in (Settings → **Sign in a TV**, which also finds
  the TV on the Wi-Fi by itself, or takes the address shown on the TV), check the TV's name or type
  the 6-digit code it shows, and tap **Sign in**: the TV signs in without typing anything with the
  remote. Works for Resona Server, Navidrome, Jellyfin and WebDAV. The sign-in goes only over your
  own network, encrypted end to end; signing out on the TV removes it. **Sign in with the remote
  instead** keeps the usual setup.
- **Ambient light.** The Now Playing screen in the app, and the web player's video page, glow with
  the colours of what's playing: the video's current picture, or the cover for songs. On the web it
  can be switched off in the video's settings menu.
- **Android app: full-screen and expanded video.** The video's controls gain a full-screen button
  (landscape, edge to edge, system bars hidden; Back returns), and a new expand button in the top
  bar runs the video across the whole width.
- **Android app: library tools for server admins.** Signed in to a Resona Server as an admin,
  Settings → **Manage library** uploads songs and videos from the phone, imports from a link
  (direct file, video/music site or magnet, as music or video) with live progress, and rescans the
  library. Now Playing's ⋮ menu gains **Edit details** (title, artist, album, year), the same edits
  as the dashboard: kept on the server, applied everywhere, and never written into the file.

### Changed
- **Resona Server: create your own admin account.** A new server no longer makes up an admin
  password: the first visit to the player or dashboard asks you to create the admin account
  (only from the server's own computer or local network), and after that the page offers sign-in
  only. The desktop app opens that page on first start; `install.sh` asks for a password or leaves
  it to the browser. `RESONA_ADMIN_PASSWORD` still creates the account for scripted installs.
- **Desktop app on Windows: no console window.** Resona Server lives in the system tray; a
  separate `resona-server-cli` is installed for the command line. Start at login now works on
  Windows too.
- **Desktop app on Linux:** desktops without a system tray get a small Resona Server window
  instead; servers without a display run without either, as before.
- **One look everywhere.** The Android app's icon, splash screen, TV banner and playback
  notification now use the same green sound-bars mark as Resona Server and the web player (with a
  themed icon on Android 13+). The web player and dashboard gain a matching browser and home-screen
  icon.

### Added
- **Forgot a username or password?** The sign-in page explains how to get a one-time recovery
  code on the server's computer: the desktop menu's **Forgot a username or password…**,
  `sudo resona-reset-password` (install.sh), `docker exec resona /app/bin/resona-server
  --recovery-code`, or `resona-server --recovery-code`. The code shows the account names and sets a
  new password; it works once, for 30 minutes.

### Fixed
- **Android TV: the remote no longer gets stuck in text fields.** The keyboard opens only when you
  press OK on a field (it used to open as soon as a field was reached, trapping the remote there and
  typing a stray "q"); the arrows move between fields, and closing the keyboard hands Left and Right
  back to the remote.
- **Android TV: full-screen video.** Now Playing gains **Full screen** and a **Music / Video**
  switch for videos, next to Lyrics and Up next. The output reads "This TV" instead of "Phone".
- **Android app: a song after a video** shows its cover again instead of an empty video box.
- **Web player: the address follows what plays.** Going back to an earlier video page no longer
  starts that old video and its list, and switching to a song (or continuing one from another
  device) moves the address to Now Playing, so the title and the sound always match.

## [0.2.7]

### Fixed
- **Web player: videos keep playing in the background.** Mobile browsers pause a video when you
  switch apps or lock the phone, so the player now hands its sound to an audio stream at the same
  position, then switches back to the picture when you return to the Video tab. Songs were not
  affected.

## [0.2.6]

### Added
- **Android app: in-app updates.** Copies installed from Google Play download new versions in the
  background and offer "Restart" when ready; a release marked urgent in Play installs before the app
  continues. Copies from GitHub are unaffected.

### Changed
- **Android app: a cleaner Now Playing.** For videos, a Music / Video switch sits in the top bar
  instead of over the picture, and videos fill the width at their own shape. A bottom bar holds
  where it plays (output and cast), a labelled **Lyrics** button and **Up next**; the heart and
  download sit beside the title, and Add to playlist moved into the ⋮ menu. Cover and lyrics still
  swap with a sideways swipe.

## [0.2.5]

### Added
- **Android app: play on any device.** The app saves what you're playing to your Resona Server
  and offers "Continue from <device>" for what you left on another phone or browser. Starting
  playback on one device pauses the other ("Playing on …" with "Play here").
- **Android app: history per device.** Plays are reported to the Resona Server with the phone's
  name and how long you listened, so they appear in your history and the admin play log by device.
- **Android app: Albums and Artists** pages in Library, with a remembered sort (recently added,
  A–Z, artist, year, most songs).
- **Android app: listen to a video as music.** Now Playing has a Video / Music switch for video
  files; Music turns the picture off and shows the cover, with lyrics a swipe away.

### Changed
- Android app: album, artist and quick-access cards show a live "Playing / Paused" badge for what
  is playing, as song rows already did.
- Android app: artwork is requested at 720 px instead of the full-size original (often 1–3 MB),
  so covers load much faster on mobile data.

## [0.2.4]

### Changed
- Link import: "Both" is replaced by **Video + music (one MP4)**. It saves a single file that plays
  as a video, as music, or as music with lyrics, instead of a separate MP3 and MP4. Older clients
  that still send `format=both` get the single MP4 too.
- Web player: whatever is playing is marked live everywhere it appears: album, artist and song
  cards, home tiles, videos, the top search result and "Keep watching". These show "Playing" or
  "Paused", and their play button pauses instead of starting over.
- Web player: albums, artists, videos and the desktop library sidebar can be sorted (recently
  added, A–Z, artist, year, most songs). The choice is remembered.
- Phone layout: tapping or swiping up anywhere on the mini player opens the full player.

### Fixed
- Album art could show only a strip of the cover on slow connections. Covers now appear only
  after they have fully loaded.
- The search "Top result" button overlapped long titles and artist/label names.
- The Linux `.deb` failed to install on servers without a desktop (it tried to add a menu entry).
- After an upgrade, browsers could keep running the old player and dashboard scripts for hours
  behind proxies that rewrite cache headers (e.g. Cloudflare). Script and style URLs now carry a
  version stamp, so each upgrade loads fresh files.

## [0.2.3]

### Added
- **Menu bar app on macOS** (system tray on Windows and Linux desktops): shows whether the server
  is running, opens the player and dashboard, and lists what's left to set up — the first sign-in
  (with the generated password), adding a music folder, installing ffmpeg / yt-dlp, and allowing
  phones on your network. Also: music folders, rescan, start at login, open data folder / log,
  reset the admin password, quit. No Dock icon. Logs go to `<data>/logs/server.log` (the first
  password is never written there).
- **Play on any device**: the web player saves what you're playing; open Resona on another
  browser and "Continue" from the same song, position and queue. Starting playback on one device
  pauses it on the other ("Playing on …", with "Play here" to take it back).
- **History per device**: plays record which device they came from. Your History page filters by
  device; admins see a Devices card and a device column in the play log, for everyone or one person.
- Artwork shows a shimmer, then a blurred preview, while it loads.

### Changed
- New Resona Server app icon for the macOS, Windows and Linux installers.

## [0.2.2]

### Added
- **History** in the web player: everything you've listened to and watched, grouped by day, with
  how much you played. Play again, remove one entry, or clear it all.
- **Analytics** on the admin dashboard: plays and time played, plays per day, time of day, top
  songs, artists and listeners, and a play log for everyone or one person. Built from the
  server's own history; nothing is sent anywhere.
- **Video thumbnails** for videos without embedded artwork: the YouTube thumbnail when the file
  looks like a YouTube download (the title must match), otherwise a frame from the video
  (ffmpeg on the server, or captured by the web player and saved on the server).
- **Import from links**: paste a direct file link, a YouTube / Dailymotion / Vimeo / SoundCloud
  link (any site yt-dlp supports) or a magnet link (aria2c). Imports run in the background with
  progress and can be cancelled. Admins can turn link import on from Settings; links to private
  network addresses are refused, on every redirect.
- **Tools installer**: Settings shows yt-dlp, ffmpeg and aria2c and can install or update yt-dlp
  and ffmpeg into the data folder, checked against the published SHA-256 sums.
- **All songs** page in the sidebar, with sort (title, artist, album, date added, length, year)
  and filters (music, videos, synced lyrics, no lyrics, no artwork).
- **Music / Video / Lyrics** switch when a song has a matching video: changes view and keeps
  your place.
- **Edit track details** (title, artist, album, year, track number) from the dashboard; edits
  survive rescans and can be restored.
- **Search artwork manually** for a song or album and pick a cover.
- Loading skeletons, page transitions and progress feedback across the player and dashboard.

### Changed
- The default Docker image now includes ffmpeg, yt-dlp and aria2c, so link import and video
  thumbnails work out of the box. `:<version>-slim` is the image without them;
  `:<version>-link-import` is kept as an alias of the default. `install.sh` installs the tools
  unless `--no-deps`.
- The player loads much faster: the library is cached in the browser and refreshed in the
  background, unchanged lists aren't re-sent, artwork is served resized and cached, and the
  sign-in for media survives page reloads.
- Lyrics editor "Shift all" takes any amount (e.g. `0.3`, `-1.25`, `250ms`), with quick buttons.

### Fixed
- The search field showed a second outline inside the rounded box when focused.
- The arrow in dropdowns overlapped the text.
- Saving edited file details in the library did nothing.

## [0.2.1]

### Added
- macOS installers (`.dmg`) for Apple silicon and Intel. They are not notarized yet; the README
  explains how to open them the first time.
- Signed Android APK and AAB attached to the release.

### Fixed
- The `-link-import` Docker image builds again (yt-dlp renamed its checksum file).

## [0.2.0]

The first release as a self-hosted server with its own players.

### Added
- **Resona Server**: scans local folders and WebDAV shares (MP3, MP4/M4A, FLAC, Ogg/Opus and
  more), multiple users with admin and listener roles, streaming with seeking, uploads, synced
  lyrics (local `.lrc`, LrcLib), artwork (embedded, MusicBrainz / Cover Art Archive).
- **Web player** at `/`: home, albums, artists, songs, videos, search, queue with shuffle and
  repeat, synced lyrics with click-to-seek, and a phone layout.
- **Lyrics editor**: stamp lines at the playhead, nudge, align or shift all timings, paste,
  online search with preview, undo and keyboard shortcuts.
- **Video player**: on-video controls, full screen, picture-in-picture, theatre mode, speed,
  subtitles from `.srt`/`.vtt` files beside the video, resume and autoplay.
- **Admin dashboard** at `/dashboard`: overview, library health with bulk lyric and artwork
  lookups, uploads, users and roles, sessions and devices, activity, settings, own password.
- **Android**: Resona Server connection, video playback, shared design tokens with the web.
- **Packaging**: Docker image (non-root, health check), Linux/macOS/Windows installers,
  `install.sh` for systemd.

### Security
- Session tokens are only accepted in the `Authorization` header; media URLs use short-lived,
  media-only tokens (`?mt=`) tied to the session.
- Sessions extend while in use, up to 30 days after sign-in.
- The server refuses to start with a weak or placeholder admin password.
- Docker publishes the port on `127.0.0.1` only by default.
- Importing media from links (yt-dlp) is off by default (`--enable-link-import`).

### Fixed
- MP4 files whose metadata comes after the media data now get their title, artist and length.

## [0.1.2]

- Android client for Navidrome/OpenSubsonic, Jellyfin and WebDAV.
