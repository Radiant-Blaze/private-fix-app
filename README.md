<div align="center">

# Private Fix App

**Phone Monitor — a local-only Android maintenance and diagnostics app.**

No accounts · No ads · No analytics · No tracking · No `INTERNET` permission

[![Android](https://img.shields.io/badge/Android-8.0%2B-3DDC84?style=flat-square&logo=android&logoColor=white)](https://developer.android.com/)
[![Kotlin](https://img.shields.io/badge/Kotlin-2.2.10-7F52FF?style=flat-square&logo=kotlin&logoColor=white)](https://kotlinlang.org/)
[![Compose](https://img.shields.io/badge/Jetpack_Compose-Material_3-4285F4?style=flat-square&logo=jetpackcompose&logoColor=white)](https://developer.android.com/jetpack/compose)
[![License](https://img.shields.io/badge/License-MIT-blue?style=flat-square)](LICENSE)

</div>

---

## About

Private Fix App is a maintenance and diagnostics tool for Android phones. It
combines a review-first storage cleaner, battery and thermal diagnostics, a
read-only system audit, security posture checks, local reports, and an optional
foreground battery monitor.

Everything stays on the device. The app declares **no `INTERNET` permission**,
has no accounts, no telemetry, no ads, and no remote server. Storage uses SAF by
default, deletions require explicit review, and scheduled scans only notify —
they never delete.

- **Package:** `com.privatefix.app`
- **Version:** 1.6.0 (versionCode 10)
- **SDKs:** minSdk 26 / targetSdk 36 / compileSdk 37

## Features

- **Task-first Home** — one `Find removable files` action, one health audit,
  four at-a-glance tiles, top findings, and recent activity.
- **Storage Care** — SAF folder scan, optional all-files scope, protected
  folders, categories, duplicate candidates, dry-run, system trash on API 30+,
  permanent deletion only after review, and `.nomedia` management.
- **Battery Lab** — live charge/current/power/temperature, confidence-gated
  capacity and time estimates, OEM cycle/count capacity when reported, history
  charts, sessions, comparison, thermal/electrical analysis, and exports.
- **Diagnostics** — read-only audit profiles, category posture, findings,
  acknowledge/ignore, partial-audit resume, diffs, and local reports.
- **Reports & history** — searchable report library, detail/export, Paging 3
  archive, encrypted backup/restore, and legacy history.
- **App Insights** — optional Usage Access for per-app storage, cache, Wi-Fi/mobile
  counters, last-used time, standby bucket and unused-app review. Read-only; no
  cache clearing or automatic uninstall.
- **Storage Guardian** — perceptual near-duplicate review, corrupt-media checks,
  verified SAF archive/copy to SD, Photo Picker quick clean, and new-since-scan
  differences. Nothing is selected or deleted automatically.
- **Battery & Thermal Coach** — charging-habit observations, an optional 80%
  reminder, and a monitor-only thermal timeline with correlation caveats.
- **Privacy Watch** — local app-change review (version, installer, signer,
  permissions, special access), a folder-bounded EXIF GPS audit with verified
  GPS-free copies, and a maintenance digest.
- **System tools** — Security, Privacy Watch, Applications, Network, MediaProvider,
  Sensors, Device Monitor, Repair Center, Permissions, and Settings.
- **Platform integration** — storage Quick Settings tile, storage launcher shortcut,
  battery/storage widgets, and deep links.
- **Notifications** — optional event channels and a standard ongoing battery
  monitor notification with Android 16 Live Update promotion where eligible.
- **Accessibility** — scalable type, TalkBack chart stepping, dot+label status,
  48 dp targets, RTL, and light/dark themes.
- **Performance** — Baseline Profile, ProfileInstaller, ABI splits, and
  Macrobenchmark scenarios.

## Tech stack

- **Kotlin 2.4.21** and **Jetpack Compose** with Material 3.
- **Room 2.7.2 + SQLCipher 4.6.1** for encrypted local history.
- **DataStore** for settings, **WorkManager** for audits/scheduled scans,
  **Paging 3** for archived history.
- **Gradle 9.9.2**, **AGP 9.5.3**, JDK 21+ for CI.
- **JVM tests, instrumentation, Compose UI tests, golden charts,
  Macrobenchmark, Baseline Profile**.

## Project structure

```text
.
├── .agents/                     # Project/architecture/testing notes
├── .github/                     # CI, security, contribution, issue templates
├── app/
│   ├── schemas/                 # Room schemas
│   └── src/
│       ├── main/                # App, features, data, domain, UI
│       ├── test/                # JVM tests
│       └── androidTest/         # Device, Compose, golden, migration tests
├── baselineprofile/             # Baseline Profile + Macrobenchmark scenarios
├── docs/                        # Canonical product/design/security/test docs
├── gradle/                      # Version catalog and wrapper config
├── keystore/                    # Local signing key (gitignored)
└── dist/                        # Local release APKs (gitignored)
```

## Getting started

### Prerequisites

- Android Studio with Android SDK 37 and build-tools 36.0.0.
- JDK 21 or newer; the wrapper is Gradle 9.9.2.
- For device runs: an API 26+ phone/emulator.

### Build

```bat
gradlew.bat :app:assembleDebug
```

The debug package installs alongside release as `com.privatefix.app.qa`.

### Install debug

```bat
adb install -r app\build\outputs\apk\debug\app-x86_64-debug.apk
```

Debug builds are ABI-split; use the matching device ABI.

### Release

```bat
gradlew.bat :app:verifyApkSize
```

Release signing requires a private `keystore.properties` and `keystore/`
(gitignored). Outputs:

| Artifact | Size |
|---|---:|
| `app-arm64-v8a-release.apk` | 4,689,333 bytes |
| `app-armeabi-v7a-release.apk` | 3,636,023 bytes |
| `app-universal-release.apk` | 10,366,223 bytes |

## Verification

```bat
gradlew.bat :app:testDebugUnitTest
gradlew.bat :app:lintDebug
gradlew.bat :app:connectedDebugAndroidTest
```

Current evidence:

- JVM: **477 passed**.
- Instrumentation: **163/163 passed** on the API 37 emulator, including the
  unplug notification-refresh regression.
- Lint: **0 errors**, 78 warnings, 5 hints.
- Startup Macrobenchmark median: baseline **2,746 ms**, uncompiled **2,919 ms**,
  full **2,285 ms** (pre-campaign API 37 emulator, directional only).

See `docs/TEST_RESULTS.md` and `.agents/TESTING.md`.

## Local-first privacy

- No `INTERNET`, ads, analytics, accounts, or remote servers.
- No Accessibility, Device Admin, VPN, or root.
- SAF tree by default; all-files access is optional and explicit.
- Room encrypted with SQLCipher; passphrase wrapped by Android Keystore.
- Deletions are manual and reviewed; scheduled work is notify-only.
- Exports/backups remain local unless the user shares them.

Details: `docs/SECURITY.md`.

## Documentation

| Doc | Contents |
|---|---|
| [`docs/PROGRESS.md`](docs/PROGRESS.md) | Current status |
| [`docs/ROADMAP_COMPLETION_MATRIX.md`](docs/ROADMAP_COMPLETION_MATRIX.md) | 108-row backlog ledger |
| [`docs/RELEASE_READINESS.md`](docs/RELEASE_READINESS.md) | Release gates |
| [`docs/TEST_RESULTS.md`](docs/TEST_RESULTS.md) | Test/benchmark evidence |
| [`docs/DESIGN_SYSTEM.md`](docs/DESIGN_SYSTEM.md) | Quiet Instrument system |
| [`docs/SECURITY.md`](docs/SECURITY.md) | Privacy/security model |
| [`docs/COMPATIBILITY.md`](docs/COMPATIBILITY.md) | SDK/API/OEM behavior |
| [`docs/KNOWN_LIMITATIONS.md`](docs/KNOWN_LIMITATIONS.md) | Residual limits |
| [`docs/UX_ROADMAP.md`](docs/UX_ROADMAP.md) | UX/performance workstreams |
| [`docs/CHANGELOG.md`](docs/CHANGELOG.md) | History |

AI/project notes live in [`.agents/`](.agents/README.md).

## License

Source code: **MIT** — see [`LICENSE`](LICENSE).

Third-party dependencies and assets are **not** covered by the project MIT
license. See [`docs/THIRD_PARTY_LICENSES.md`](docs/THIRD_PARTY_LICENSES.md) and
[`docs/CREDITS.md`](docs/CREDITS.md).

## Maintenance

Personal project maintained by **Radiant Blaze**. AI tools are used for
assistance; all changes are reviewed by the maintainer. External pull requests
are not actively solicited.
