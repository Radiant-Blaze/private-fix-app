# Project

## Purpose

Private Fix App (display name Phone Monitor) is a local-only Android maintenance
app: storage review, battery diagnostics, system audit, security posture,
reports, and optional monitoring. It runs on a physical Realme RMX3511 (Android
13) and an API 37 emulator.

## Stack

- Kotlin 2.2.10, Jetpack Compose, Material 3.
- minSdk 26, targetSdk 36, compileSdk 37.
- Room 2.7.2 + SQLCipher 4.6.1, DataStore, WorkManager, Paging 3.
- Gradle 9.6.0, AGP 9.5.2, JDK 21+ for CI.
- JVM tests, Android instrumentation, Macrobenchmark, Baseline Profile.

## Product constraints

- Local-first, no Internet permission, no analytics/ads/tracking.
- No root, Accessibility Service, Device Admin, or VPN.
- User-selected SAF trees by default; optional all-files access is explicit.
- Deletions are manual and reviewed; scheduled scans only notify.
- Unsupported readings remain unavailable, never fabricated zero.

## Canonical docs

- `docs/PROGRESS.md`
- `docs/ROADMAP_COMPLETION_MATRIX.md`
- `docs/RELEASE_READINESS.md`
- `docs/TEST_RESULTS.md`
- `docs/DESIGN_SYSTEM.md`
- `docs/SECURITY.md`
- `docs/COMPATIBILITY.md`
- `docs/KNOWN_LIMITATIONS.md`
- `docs/UX_ROADMAP.md`
- `docs/CHANGELOG.md`
