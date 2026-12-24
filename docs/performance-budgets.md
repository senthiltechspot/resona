# Performance and resource budgets (SEN-40)

Requirement IDs are `PERF-n`. These are **proposed engineering targets to calibrate on a
physical reference device before release** — not device-independent promises.

## Reference device

To be fixed in P0. Proposed: a mid-range phone released within the last 3 years
(e.g. Pixel 7a / Samsung A54 class — 6–8 GB RAM, mid-tier SoC), Android 14+, on a
controlled LAN for remote-play measurements. All published numbers must record
device / OS / build / network / repetitions / p50 / p95.

## Latency budgets (p95 unless noted)

| ID | Scenario | Target | Measurement harness | Status |
|----|----------|--------|---------------------|--------|
| PERF-1 | Cold launch → usable cached library visible | ≤ 2.0 s | macrobenchmark `StartupTimingMetric`, library pre-synced | Not measured |
| PERF-2 | Indexed local library search, 15k tracks | ≤ 200 ms | Room query benchmark on a 15k fixture DB | Not measured; current search hits the server, not the local index (SEN-14 remaining) |
| PERF-3 | First local (downloaded) play — tap to audio | ≤ 500 ms | instrumented timestamp from click to `Player.STATE_READY` | Not measured |
| PERF-4 | First controlled-LAN remote play — tap to audio | ≤ 2.0 s | same, against a LAN Navidrome | Not measured |
| PERF-5 | Search cancellation prevents stale results overwriting newer input | hard requirement | unit/UI test with delayed responses | Partial — the Search field launches a new coroutine per keystroke but does not cancel the previous; needs `collectLatest` / debounce+cancel |

## Fixture sizes

Sync + browse + search must be exercised against libraries of **0, 1, 15,000 and
100,000 tracks** (`PERF-6`). Generators live under `core:sync` test fixtures
(15k/100k generators: not yet written).

## Resource budgets

| ID | Metric | Target | Status |
|----|--------|--------|--------|
| PERF-7 | No main-thread network or disk I/O; no ANR in a stress run | hard requirement | Provider I/O is on `Dispatchers.IO`; Room is suspend/Flow. `ResonaApplication` enables StrictMode thread + VM policies (penalty-log) in debug builds. A stress run to confirm no violations/ANR: not yet done. |
| PERF-8 | Peak memory during a 100k-track sync | threshold TBD after measurement | Not measured. Sync streams pages (size 200) and does not hold the full list — only a `seen` set of remote IDs (~100k short strings ≈ a few MB). |
| PERF-9 | Artwork cache | bounded on-disk + in-memory quota | Coil is on the classpath but not yet configured with explicit quotas; images are still placeholders. |
| PERF-10 | Sync duration for 15k tracks | threshold TBD; must be bounded and cancellable | Cancellable (cooperative). Not measured. |
| PERF-11 | Jank (frozen frames) during scroll of a 15k list | < 1% frozen, < 5% janky | `JankStats` / macrobenchmark: not measured. Library list uses `LazyColumn` with stable keys. |
| PERF-12 | 1-hour screen-off battery, playback-only vs idle-with-sync baseline | report delta, no fabricated % | Not measured. |
| PERF-13 | Concurrency limits: ≤ 1 library sync, bounded parallel downloads | enforced | Sync serialized (SYNC-2). Downloads currently sequential in `runQueued`; explicit parallelism cap TBD. |

## Release gate

Before v0.1 ships, each `PERF-1..4` target is either met on the reference device
or replaced with a **documented, reasoned revision** (SEN-19 gate). Fabricated or
device-independent battery/latency claims are not acceptable.

## Remaining before SEN-40 can be marked Done

Pick the reference device; build the 15k/100k fixture generators; wire
macrobenchmark + JankStats modules; enable debug StrictMode; run and record the
matrix; convert the four latency targets into CI/release checks.

## SEN-81 implementation update (2026-09-08)

PERF-1/7: credential decryption, preference warm-up and the initial Room read now
run on Dispatchers.IO. A visible startup skeleton replaces an empty composition;
Home receives the initial cached rows, skips its server fetch when those exist,
and converts at most 200 rows to Home models. Device p50/p95 remains unmeasured.
PERF-9: the shared Coil loader uses 25% memory / 256 MiB disk quotas. An interceptor
sets both memory and disk keys from a hashed server path + user + artwork ID +
size reference, excluding rotating authentication. This covers all AsyncImage
call sites, including collages and the player. Subsonic also keeps a bounded,
in-memory URL map to avoid repeated token generation. Artwork updates under an
unchanged ID require cache eviction; these are bounded caches, not offline pins.
PERF-5: Search starts with local matches and uses a cancellable effect for server
refresh. Artist album-song pagination rejects cursor loops.

Slow connections: the player starts after a short buffer and then loads 60 to 180 s ahead; the next song
is prefetched only once the current one is loaded. After a stall the stream switches to the server's
~96 kbit/s copy. Checked on an emulator through a 200 kbit/s proxy with a 320 kbit/s song: one pause of
about 10 s, then playback stayed ahead (47 s loaded at 0:23).
