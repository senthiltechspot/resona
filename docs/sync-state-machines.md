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

## Remaining before SEN-37 can be marked Done

Incremental sync (SYNC-8), generic idempotency-key support for non-playlist outbox kinds (SYNC-19 partial), and fixture tests for `404 / 429 / timeout-after-successful-write / duplicate & out-of-order pages / concurrent device edits`.
