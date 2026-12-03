# ADR-002 — One download execution engine (SEN-71)

Status: **Accepted**, 2026-09-08. Supersedes the in-process `core:sync` `DownloadEngine`
shipped in `b5baff2`, which was a placeholder.

## Context

SEN-71 requires exactly one durable owner per transfer: two managers writing the same
resource is the failure this decision exists to prevent. Resona downloads are
*user-started, long-running media transfers* that must survive process death, continue
with the screen off, and never leave a half-written file that "Ready offline" would lie
about.

Three candidate owners were considered.

| Option | Fit | Why not chosen |
|---|---|---|
| **Media3 `DownloadManager` + `DownloadService`** | Purpose-built for media: durable `DownloadIndex`, its own foreground service, resumption, progress, and — critically — the *same* `SimpleCache` the player reads through | **Chosen** |
| API 34+ user-initiated data transfer (UIDT) job | Correct OS category for user-started transfers, exempt from the standard job quota | Needs a hand-written transfer, index, resume and verification layer, and only exists on API 34+; Resona ships `minSdk 24` |
| WorkManager long-running worker | Good for *deferrable* work | Foreground-service timeouts and Android 16 job quotas apply; it would duplicate an index and a resume protocol Media3 already has |

WorkManager is still the right owner for deferrable **refresh** (periodic library sync),
which is a different resource, so there is no overlap.

## Decision

1. `DownloadManager` (in `core:player`) owns every byte of every download. Nothing else
   writes to the download cache.
2. Downloaded content lives in a `SimpleCache` with a **`NoOpCacheEvictor`**: an explicitly
   kept download is never evicted to make room. A separate LRU-evicting cache for ordinary
   stream caching is deliberately *not* created in v0.1 (SEN-46).
3. Playback reads through a `CacheDataSource.Factory` over that same cache, so an offline
   track plays from cache with **no network upstream** in strict-offline mode, and a partially
   cached track transparently continues from the network when online.
4. **Cache key = `accountId|remoteId|revision`**, set as the `DownloadRequest` custom cache
   key. Subsonic stream URLs carry rotating credentials (`u`/`t`/`s`), so the URL cannot be
   the identity. The key keeps a rotated URL pointing at the same cached bytes, while a
   different revision or transcode gets a different key and can never collide with it.
5. Room's `downloads` table is a **mirror**, not the source of truth: `DownloadMirror`
   projects `DownloadManager` state into it so the UI keeps one query. On any disagreement,
   `DownloadIndex` wins.
6. Verification is Media3's: a download reaches `STATE_COMPLETED` only when every requested
   byte is present in the cache. `STATE_FAILED` leaves partial spans that the manager itself
   reclaims when the download is removed.

## Consequences

* The `core:sync` `DownloadEngine`, `FileDownloader` and `OkHttpFileDownloader` are deleted.
  Keeping them would have left exactly the two-owner situation SEN-71 forbids.
* `localUri` in the mirror is now null for Media3-owned downloads; "is this offline" is
  answered by download **state**, not by a file path. Playback no longer builds a `file://`
  URI — it plays the normal stream URI and the cache serves it.
* `ResonaDownloadService` needs a `dataSync` foreground service type and a notification
  channel; grouped progress notifications are handled there (SEN-70).

## Not settled by this ADR — device work

Doze and background-limit behaviour, the Android 16 job-quota interaction, interrupt /
cancel / restart under real network loss, and storage-full behaviour are **untested**: they
need a physical device and are tracked as the remaining acceptance work on SEN-71 and
SEN-42. This ADR chooses the engine; it does not claim the engine has been validated.
