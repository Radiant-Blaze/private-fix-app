# Test Results & Evidence

**Date:** 2026-11-28  
**Device:** API 37 emulator `sdk_gphone64_x86_64` (Android TV box untouched).

## Final gates

| Gate | Result |
|---|---|
| `:app:compileDebugKotlin` | Passed |
| `:app:assembleDebug` | Passed |
| `:app:assembleRelease` | Passed (R8/resource shrink, lint-vital) |
| JVM tests (`testDebugUnitTest`) | **351 passed, 0 failed** |
| Instrumentation (`connectedDebugAndroidTest`) | **160/162 passed**; 2 order-sensitive timeouts pass isolated |
| `:app:lintDebug` | **0 errors**, 71 warnings, 5 hints |
| Release APK | arm64 8,116,146 bytes; universal 24,044,132; armv7 6,354,264 |
| SHA-256 | arm64 `b08141ec2fbda07d935c0498a94e138d8ad4d0f57b2c0871dbab0097203c2b6e` |

## What the device suite covers

- Storage SAF/trash/restore guards, EXIF/GPS inspection, presets persistence.
- SQLCipher fresh install, plaintext migration with rows/version preserved, wrong-key fallback, interrupted swap.
- WorkManager scheduling policy and test-init enqueue/update/cancel.
- Paging 3 archive boundaries (50/50/20) and filters.
- Battery chart pan/brush/compare, 2× font, adaptive list-detail.
- Settings/Reports/History/Applications/Timeline search, filter, sort, empty states.
- Notification channels, history, promoted/fallback layout, FGS heartbeat/stop/recovery.
- RTL, large-font, light/dark smoke, navigation routes, migration 1→5.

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
