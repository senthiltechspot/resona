# Screen states, navigation and accessibility acceptance (SEN-39)

Requirement IDs are `UX-n`. "Built" reflects commit `b5baff2`.

## Navigation model

- Primary destinations: **Home / Search / Library / Settings** (bottom bar).
  "Radio" is added only when it is usable (SEN-30), never as a dead tab (`UX-1`).
- Now Playing is a full-screen surface pushed above the tab scaffold; the
  mini-player is persistent across all tabs and opens Now Playing on tap (`UX-2`).
- Onboarding: when no account exists, the account-setup screen fully replaces the
  tab scaffold; on success the app swaps to the scaffold (`UX-3`).
- Predictive back / system back closes Now Playing first, then exits (`UX-4`,
  built for Now Playing; per-tab back stack is single-level in v0.1).

## Screen inventory and required states

Each screen must define: **loading / empty / partial / offline / error /
auth-required**, plus retry and back behavior. `✓` = built, `~` = partial,
`·` = not built.

| Screen | loading | empty | partial | offline | error | auth-required |
|--------|:--:|:--:|:--:|:--:|:--:|:--:|
| Account setup | ✓ (spinner in button) | n/a | n/a | ~ (generic connect error) | ✓ (actionable message) | n/a |
| Home (server browse) | · | ~ ("0 tracks") | · | · | · | · (should route to setup) |
| Search | ✓ (implicit) | ~ | · | · | · | · |
| Library | · | ✓ ("run a sync") | ✓ (shows synced count) | ✓ (reads from Room) | · | n/a |
| Now Playing | ~ (no buffering state) | n/a | n/a | ✓ (plays local file) | · | n/a |
| Settings | n/a | n/a | n/a | ✓ | ~ (sync error text) | n/a |
| Album detail | · | · | · | · | · | · — **not built** |
| Artist detail | · | · | · | · | · | · — **not built** |
| Playlist detail | · | · | · | · | · | · — **not built** |
| Queue view | · | · | · | · | · | · — **not built** |
| Lyrics | · | · | · | · | · | · — **not built** (provider `lyrics()` exists) |
| Downloads | · | · | · | · | · | · — indicator only, no management screen |

## State persistence

- `UX-5` Scroll / filter / query preserved across tab switches: **not implemented**
  — tab content is recomposed on each switch. Needs `rememberSaveable` / hoisted
  state per destination.
- `UX-6` Stale async responses must not overwrite newer input (Search): **not
  implemented** — see PERF-5.
- `UX-7` Duplicate navigation taps are no-ops: partially — re-selecting the
  current tab does nothing; no double-push possible with the flat model.

## Accessibility acceptance (all currently **unverified** — no device pass run)

| ID | Requirement | Status |
|----|-------------|--------|
| UX-8 | Every gesture action also has a visible button. | Built — playback, favorite, download, seek are all buttons/slider; no gesture-only actions exist. |
| UX-9 | All transport controls have content descriptions and a sensible focus order. | Built — `contentDescription` set on every `Icon`/`IconButton`. Focus order not audited. |
| UX-10 | Touch targets ≥ 48 dp. | `IconButton` is 48 dp by default; custom rows use ≥ 52 dp artwork + padding. Not measured. |
| UX-11 | Text scale 200% keeps all controls reachable. | Not tested. |
| UX-12 | TalkBack linear traversal reads a coherent screen. | Not tested. |
| UX-13 | Dark / AMOLED and light both pass contrast (incl. artwork-derived accents). | Two hand-authored schemes exist; no contrast measurement; artwork accent not implemented. |
| UX-14 | Reduced-animation setting disables the crossfade + Now Playing motion. | Not implemented — `AnimatedContent` is unconditional. Needs an `AccessibilityManager.isReduceMotionEnabled` / `Settings.Global.ANIMATOR_DURATION_SCALE` check. |
| UX-15 | RTL layout and Tamil + Latin strings render correctly. | `supportsRtl="true"` set. `res/values/strings.xml` + `res/values-ta/` cover account setup, navigation, library, Now Playing panels and settings (lint MissingTranslation clean). Remaining literals: browse/album/artist/playlist/downloads screens. No on-device RTL/Tamil render test yet. |
| UX-16 | Expanded (tablet / foldable) windows use list-detail layouts. | Not implemented — single-pane only. |

## Compose previews

`UX-17` requires a committed screen-state matrix as `@Preview`s. **None exist yet.**

## Remaining before SEN-39 can be marked Done

Build the missing screens (album / artist / playlist / queue / lyrics / downloads),
add the six-state treatments to each, extract strings for localization, implement
reduced-motion, add the `@Preview` matrix, and run the accessibility device pass
(TalkBack, 200% text, contrast analyzer, RTL, foldable).

## Playlist redesign update — 2026-09-08 (SEN-17)

The Playlists tab pins Liked Songs and Downloaded above server playlists. Each
shortcut opens a local-library track list with live membership, playback,
add-to-playlist button/swipe, a specific empty-state message, and a back button.
Server playlist rows show artwork when supplied (generated fallback otherwise)
and optional track counts. Counts use English/Tamil plurals. Rows have 56 dp
artwork plus 12 dp vertical padding (UX-10); long shortcut names ellipsize.
The create dialog and selected shortcut use saveable state. Full per-tab scroll
restoration (UX-5) remains outstanding. JVM tests, debug lint and debug assembly
pass; no connected device was available for TalkBack, large-text, RTL or visual
validation (UX-11/12/13/15).

## SEN-81 user-tested fixes (2026-09-08)

Tab selection clears every detail overlay, including saved-track collections,
so the chosen tab becomes visible (UX-4/7). Now Playing resolves actions from
account-scoped provider metadata even before sync. Its actions use a dedicated
row to preserve title space. Search provides horizontal artist/album shelves,
type filters, cancellable remote refresh and local results. Artist details offer
Albums/Songs and keep the artist beneath an opened album. Startup and fetch
failures have visible states with retry; no measured latency claim is made.

## One player, whole queue, updates (2026-12-24)

- One bottom player on phones: this device's, or, while another device plays, that device's with its
  controls and "Play here". Home's Continue card hides while either shows. Android TV keeps its bar.
- The queue has Previous, Now playing and Next up sections, opens at the current song, and every row
  can be tapped (app and web player).
- Web player on phones: fields use 16 px text (iPhone zooms in below that), bars respect the safe areas,
  the Playing page has 44 px controls, and pages below a tab have a back button.
- Setup looks for servers by itself; the scan ends after 20 seconds and can be repeated.
- Settings → App updates: checking, download progress, ready, installing and each failure have their own
  text and a way to try again.
