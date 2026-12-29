# Test Results & Evidence

**Date:** 2026-12-29
**Device:** API 37 emulator `sdk_gphone64_x86_64` (Android TV box untouched).

## Final gates

| Gate | Result |
|---|---|
| `:app:compileDebugKotlin` | Passed |
| `:app:assembleDebug` | Passed |
| `:app:assembleRelease` | Passed (R8/resource shrink, lint-vital) |
| JVM tests (`testDebugUnitTest`) | **480 passed, 0 failed, 0 skipped** |
| Instrumentation (`connectedDebugAndroidTest`) | Last full run: **163 passed, 0 failed, 0 skipped** (v1.6.0); v1.7.0 not rerun |
| `:app:lintDebug` | **0 errors** (87 warnings/hints) |
| Release APK | arm64 4,689,465 bytes; universal 10,366,355; armv7 3,636,155 |
| SHA-256 | arm64 `417f08189f09b9f2707c8cad00c776a5a32b4fbad89ba5c26ce59a5b08bcdb7a`; universal `162ff16281ec43ea4378ee1d1940d2dd0a79965203cea8bcc1c20dbf785e2ff0` |

## What the device suite covers

- Storage SAF/trash/restore guards, EXIF/GPS inspection, presets persistence.
- SQLCipher fresh install, plaintext migration with rows/version preserved, wrong-key fallback, interrupted swap.
- WorkManager scheduling policy and test-init enqueue/update/cancel.
- Paging 3 archive boundaries (50/50/20) and filters.
- Battery chart pan/brush/compare, 2× font, adaptive list-detail.
- Settings/Reports/History/Applications/Timeline search, filter, sort, empty states.
- Notification channels, history, promoted/fallback layout, FGS heartbeat/stop/recovery.
- RTL, large-font, light/dark smoke, navigation routes, migration 1→5.
- New campaign coverage: shared-UID App Insights policy, perceptual grouping,
  archive planning/verification, charging-habit boundaries, thermal codec,
  app-change diff, GPS result/journal, storage shortcut, QS storage tile, and
  power-event notification refresh.

## Performance evidence

- `docs/perf/privatefix-ui.perfetto-trace` (24 s; Dashboard/Battery/Storage).
- `docs/perf/gfxinfo.txt`.
- `docs/perf/privatefix-perfetto.cfg`.
- Measured on the pre-final integration APK: 88 frames, 11 janky (12.5%), p50 12 ms / p90 24 ms / p95 32 ms / p99 40 ms; worst Storage frame 28.62 ms; recomposition max 9.13 ms.

## Macrobenchmark (API 37 emulator, emulator warning suppressed)

Startup, `timeToInitialDisplayMs` median of 5 cold runs:

| Mode | Median |
|---|---:|
| Baseline Profile | 2,746 ms |
| Uncompiled | 2,919 ms |
| Full compilation | 2,285 ms |

Scroll/chart, `frameDurationCpuMs`:

| Surface | P50 | P95 | P99 |
|---|---:|---:|---:|
| Dashboard | 10.2 ms | 37.0 ms | 118.6 ms |
| Battery | 14.4 ms | 36.1 ms | 132.6 ms |
| Storage | 13.6 ms | 50.2 ms | 150.3 ms |

Emulator results are directional, not physical-device claims.

## Not proven

- Physical Realme RMX3511 / Android 13 run.
- API 26–36 device matrix and non-Google OEMs.
- Manual TalkBack audible traversal.
- Positive system trash/restore dialogs.
- Post-integration Perfetto re-trace.
