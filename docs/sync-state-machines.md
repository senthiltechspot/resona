# Sync, mutation and retry state machines (SEN-37)

Requirement IDs are `SYNC-n`. "Implemented" reflects commit `b5baff2`.

## Library sync

State: `Idle → Running → Succeeded | Failed | Cancelled` (`SyncState`, `core:sync`).

| ID | Requirement | Status |
|----|-------------|--------|
| SYNC-1 | One checkpoint per `(accountId, resource)`; `resource = "library"` for the track scan. | Implemented (`sync_checkpoints`). |
| SYNC-2 | Overlapping runs for one engine are serialized; a second call returns `AlreadyRunning` and does nothing. | Implemented (`Mutex.tryLock`). Tested. |
| SYNC-3 | Full-scan deletions are staged: unseen sources are marked unavailable only after the terminal page commits. | Implemented (`markUnseenSourcesUnavailable` called once, post-loop). Tested. |
| SYNC-4 | A scan that fails or is cancelled partway deletes nothing. | Implemented — failure/`CancellationException` returns before the deletion call. Tested (401, 5xx, cursor loop). |
| SYNC-5 | A repeated page cursor is treated as a malformed provider response and aborts the scan. | Implemented (`visited` set → `MalformedData`). Tested. |
| SYNC-6 | Each page commits recordings + sources (+ artist/album parents) in one transaction. | Implemented (`upsertLibraryGraph`). |
| SYNC-7 | Cancellation records a `cancelled` checkpoint and rethrows (cooperative). | Implemented. |
| SYNC-8 | Incremental sync (changed-since) when the provider negotiates it. | Not implemented — always a full scan today. Subsonic `getAlbumList2` has no delta; would need `getNowPlaying`/change-feed or per-album `changed` diffing. |
| SYNC-9 | Resume a partially-completed scan from its checkpoint cursor. | Implemented — `LibrarySyncEngine` resumes from the last checkpointed cursor and run ID. Tested. |

## Favorites mutation

State per row: `pendingSync=true → (push) → pendingSync=false` (`FavoriteSyncEngine`).

| ID | Requirement | Status |
|----|-------------|--------|
| SYNC-10 | A toggle is persisted locally before any network call; the UI never shows a lost choice. | Implemented. Tested. |
| SYNC-11 | The pending flag clears only on a confirmed server success. | Implemented (`clearPending` gated on `ProviderResult.Success`). Tested. |
| SYNC-12 | `star`/`unstar` are idempotent, so a blind retry of a pending favorite is safe. | Implemented — relies on Subsonic `star`/`unstar` idempotency; `pushPending()` retries. Tested (offline then retry). |
| SYNC-13 | Stale-write guard: `clearPending` matches on `(recordingId, starredAtEpochMs)` so a newer toggle isn't cleared by an older push. | Implemented. |

## Download mutation

State per row: `Queued → Running → Completed | Failed` (`DownloadEngine`).

| ID | Requirement | Status |
|----|-------------|--------|
| SYNC-14 | A row reaches `Completed` only after written bytes are verified against Content-Length. | Implemented. Tested. |
| SYNC-15 | Any mismatch or transport error → `Failed` and the partial file is deleted. | Implemented. Tested. |
| SYNC-16 | `enqueue` is idempotent per `(accountId, remoteId, contentRevision)`. | Implemented. Tested. |
| SYNC-17 | Cancellation re-queues the row (no half-state). | Implemented. |
| SYNC-18 | Durable execution across process death / Doze. | Not implemented — see SEN-71. |

## Outbox (generic non-idempotent writes, e.g. playlist edits)

`OutboxProcessor` (`core:sync`) drains ready `outbox` rows through per-kind handlers.
State: `Pending → Sending → Applied | Retryable | NeedsUserAction`.

| ID | Requirement | Status |
|----|-------------|--------|
| SYNC-19 | Non-idempotent writes carry an idempotency key or do read-reconcile before retry. | Implemented for playlist edits — `operationId` is stable per edit; `PlaylistReplaceHandler` sends the full desired list with `expectedRemoteRevision`, so a retry re-applies the same end state rather than compounding. Generic idempotency-key support for other kinds: not yet. |
| SYNC-20 | Bounded retry with full jitter; honor `Retry-After`; never loop on `401`/`403`. | Implemented + tested — exponential back-off `base << (attempt-1)` with full jitter, capped at `maxAttempts` (→ NeedsUserAction), `Retry(retryAfterMs)` overrides the delay, auth/permission/409 never retried. |
| SYNC-21 | Playlist conflict policy: preserve local pending edits, surface server changes, no silent last-writer-wins on destructive edits. | Implemented at the engine level — a stale `expectedRevision` → provider 409 → `NeedsUserAction` (the queued edit is kept, not discarded, and not force-applied). UI surfacing of NeedsUserAction rows is still pending. |
| SYNC-22 | A `Sending` row orphaned by a process crash is recovered. | Implemented — `OutboxProcessor.recoverAndRun()` re-queues stale `Sending` rows on startup. Tested. |

## Live playback across devices (push)

Resona Server keeps one playback state per user (`PUT/GET /api/playback`, last device to start
wins). Since the live push channel, every save is pushed at once to the user's other signed-in
devices over `GET /api/playback/events` (Server-Sent Events), which also carries the list of
devices online and remote-control commands (`POST /api/playback/command`). Server: `PlaybackHub`
+ `PlaybackSyncRoutes`; web: `web/js/sync.js`; Android: `PlaybackPushChannel`,
`PlaybackSyncSession`, `LivePlaybackSync.kt`.

Client stream state: `Connecting → Live → Dropped → (backoff) → Connecting`, or `→ Polling` for
good when the server has no stream (404). Device state: `Idle | Playing here | Yielded` (another
device took over while this one played; routine saves stop until playback starts here again).

| ID | Requirement | Status |
|----|-------------|--------|
| SYNC-23 | Every accepted save is pushed to all of the user's open streams (and only theirs); the first frame of every connection is the current state, so no client depends on frames missed while disconnected. | Implemented + tested (`PlaybackPushTest`: per-user isolation, reconnect gets latest state). |
| SYNC-24 | Reconnect with exponential backoff (1 s doubling to 30 s, ±25 % jitter), reset once a connection stayed up 30 s; reconnect at once when the network or the page comes back. A stream silent for 3 heartbeats (server pings every 20 s) is treated as dead. | Implemented (web `sync.js`; Android `PlaybackPushChannel`, read timeout 70 s). Tested on Android (`PlaybackPushChannelTest`: backoff sequence, retry after 503, reconnect after the stream ends). |
| SYNC-25 | Fallback when the stream can't be opened: after the second failed attempt, and for good on a server without the stream, the state is read with `GET /api/playback` (web: every 15 s while visible; Android: 8 s playing / 20 s idle). | Implemented. Tested on Android (404 → polling, one stream attempt only). |
| SYNC-26 | Takeover: a device playing when another device's newer playing state arrives pauses at once and shows "Playing on <device>" with "Play here". Routine saves stay refused with 409 after a takeover. | Implemented + tested (server 409; Android `PlaybackPushChannelTest`, `PlaybackSyncSessionTest`; verified in two browsers). |
| SYNC-27 | Remote control (play, pause, next, previous, seek) goes only to the target device's streams; an offline target gets 409. The target applies it and its own save publishes the result; senders show it at once and are corrected by that save. | Implemented + tested (`PlaybackPushTest`; verified browser ↔ browser). |
| SYNC-28 | Progress between saves is extrapolated from the save's position and server time (clock offset from the stream's frames). Saves: at once on play, pause, seek and song change; routine saves every 10 s (web) / 30 s (Android) while playing. | Implemented. |
| SYNC-29 | Battery: the Android app holds the stream only while it is in the foreground or playing; nothing runs in the background beyond Media3's own playback. Web: a hidden tab that isn't playing closes its stream after 2 minutes. | Implemented. Not yet: sync stops if Android destroys the activity while the playback service keeps playing. |
| SYNC-30 | Background sync never shows the web page's loading bar (`RESONA.quiet` requests: sync, history, media-token refresh). | Implemented; verified in a browser. |
| SYNC-31 | A start that the server hasn't accepted yet (slow or dropped connection) is repeated with every save, and other devices' routine saves don't pause this device meanwhile. | Implemented + tested (`PlaybackSyncSessionTest`; web `sync.js` `claimPending`). |
| SYNC-32 | A device whose queue runs out saves `playing: false`, so the others stop showing it as playing. | Implemented; web verified in a browser. |

## Remaining before SEN-37 can be marked Done

Incremental sync (SYNC-8), generic idempotency-key support for non-playlist outbox kinds (SYNC-19 partial), and fixture tests for `404 / 429 / timeout-after-successful-write / duplicate & out-of-order pages / concurrent device edits`.
