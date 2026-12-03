# ADR-001: Android foundation and v0.1 boundary

- Status: Accepted
- Date: 2026-09-08
- Linear: SEN-7

## Context

Resona starts as an Android client for Navidrome/OpenSubsonic and must later support other providers without coupling playback, UI, or canonical library identity to one server. The initial repository needs fast local builds while preserving boundaries that prevent a future rewrite.

## Decision

Use Kotlin, Jetpack Compose, Material 3 and Media3 with a service-owned player. Use unidirectional state in the UI and constructor-injected dependencies. Persist canonical library and queue state locally when the database slice is introduced. Provider adapters expose typed capabilities and failures and resolve transient stream URLs only when playback needs them.

Initial modules:

- `app`: composition root and feature shell
- `core:model`: provider-independent domain values and queue invariants
- `core:provider`: provider contracts and capability negotiation
- `core:designsystem`: Resona-owned theme and reusable UI primitives
- `core:player`: Media3 session/service integration

Pinned foundation: JDK 17, Gradle 8.13, AGP 8.13.2, Kotlin 2.2.21, compile/target SDK 36, min SDK 24, Compose BOM 2026.03.01, and Media3 1.10.1. Upgrade these as one compatibility change with compile, lint, unit, and device evidence.

## Privacy and account defaults

Resona has no central account, analytics, advertising, or telemetry. Provider credentials will use Android secure storage and remain local. Backup is disabled until encrypted, schema-aware export is designed. Listening history and recommendation signals remain local and erasable.

## v0.1 scope

Included: one Navidrome/OpenSubsonic account, sync, browse, search, playlists, favorites, lyrics, background playback, persistent queue, downloads, airplane-mode use, dark/AMOLED presentation and accessibility validation.

Excluded: additional providers, casting, social features, AI, embeddings, collaborative sessions, advanced DSP and catalog-wide claims. These remain later milestones and do not block v0.1.

## Consequences

The fake provider validates wiring before server integration. Provider capability differences remain visible in the contract. UI must never infer support from provider type. Queue entries have their own identity so duplicate tracks are valid. Modules may split further only when a tested dependency or build-time need appears.
