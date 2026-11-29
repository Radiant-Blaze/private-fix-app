# v1.2.0 → v1.6.0 Campaign Report

**Date:** 2026-11-29  
**Baseline:** `9701b2a` (clean before campaign)  
**Final source version:** 1.6.0 / versionCode 10  
**Git operations performed:** none (no commit, push, tag, release publication, or deployment)

## Executive summary

All five feature workstreams were implemented and integrated: App Insights, Storage
Guardian, Battery & Thermal Coach, Privacy Watch, and Platform Polish. The final
source compiles, JVM tests pass, lint passes, and instrumentation was exercised on an
API 37 emulator. Physical RMX3511 validation and full localization remain open.

## Release status

| Release | Status | Evidence / remaining gap |
|---|---|---|
| v1.2.0 App Insights | COMPLETE (code), DEVICE-UNVERIFIED | Optional Usage Access, app storage/network/usage, unused filters, read-only actions; physical grant/revoke not run |
| v1.3.0 Storage Guardian | COMPLETE (code), DEVICE-UNVERIFIED | dHash near-duplicates, media integrity, SAF archive/copy verify, Photo Picker consent, scan delta; physical SD/SAF not run |
| v1.4.0 Battery & Thermal Coach | COMPLETE (code), DEVICE-UNVERIFIED | Habit analysis, 80% reminder, thermal timeline/correlation; physical thermal/monitor not run |
| v1.5.0 Privacy Watch | COMPLETE (code), PARTIAL | App-change diff, GPS audit/strip/journal, digest; optional change notification not added; physical EXIF/SAF not run |
| v1.6.0 Platform Polish | PARTIAL | QS storage tile, launcher shortcut, English locale config, shared design; translations and physical TalkBack not delivered |

## Feature inventory

### App Insights
- `core/usage/UsageAccess`, `AppInsightsPreferences`
- `data/models/AppResourceModels`, `data/repositories/AppResourceRepository`
- `domain/appinsights/AppInsightsPolicy`, `AppResourceAggregation`
- `features/apps/AppInsightsViewModel`, `AppInsightsSection`
- Applications inventory integration; Network per-app traffic panel
- No `QUERY_ALL_PACKAGES`; launcher-visible packages only

### Storage Guardian
- `domain/media/PerceptualHash`, `MediaIntegrity`
- `core/media/MediaPool`, `MediaTreeWalker`, `PerceptualHashReader`, `MediaIntegrityProber`
- `features/storage/StorageArchivePlanner`, `StorageArchiveJournal`, `StorageArchiveManager`
- `StorageCareViewModel`/`StorageCareScreen` near-duplicate, integrity, archive, Photo Picker and scan-diff integration

### Battery & Thermal Coach
- `domain/batterycoach/ChargingHabitAnalyzer`, `ChargeAlertPolicy`, `ThermalCorrelation`
- `core/thermal/ThermalTransition`, `ThermalTimelineStore`, `ThermalTimelineRecorder`
- `features/battery/BatteryCoachPreferences`, `BatteryCoachSection`
- `BatteryLabScreen` integration; foreground monitor 80% alert and thermal recording

### Privacy Watch
- `domain/privacy/AppChangeDetector`, `AppBaselineCodec`, `PrivacyMaintenanceDigest`
- `data/repositories/AppWatchlistRepository`
- `core/privacy/GpsAuditModels`, `GpsExifReader`, `GpsStripEngine`, `GpsStripJournal`, `GpsStripJournalStore`
- `features/privacy/PrivacyWatchViewModel`, `PrivacyWatchScreen`
- `AuditRepository.collectAppInventory()` additive entry point

### Platform Polish
- `core/widgets/StorageTileService`
- Storage Scan shortcut in `res/xml/shortcuts.xml`
- `res/xml/locales_config.xml`; manifest `localeConfig`
- Navigation destination `privacy_watch`; More entry
- Notification power/battery receiver refresh fix

## Architecture and persistence

- No Room version change or destructive migration. Existing `version = 5` and
  migrations 1→5 are untouched.
- Feature-owned DataStore stores: app watchlist, GPS journal, thermal timeline,
  archive journal, battery-coach preference.
- No new network permission, service, or telemetry path.
- Existing foreground service remains the only background service.

## Permission audit

| Access | Purpose | Control |
|---|---|---|
| `ACCESS_NETWORK_STATE` | Connectivity facts | Install-time |
| `POST_NOTIFICATIONS` | Local alerts | Runtime, optional |
| `PACKAGE_USAGE_STATS` | App Insights storage/network/usage | Special access, off by default |
| `MANAGE_EXTERNAL_STORAGE` | Optional whole-volume storage scan | Special access, off by default |
| `FOREGROUND_SERVICE` / `FOREGROUND_SERVICE_SPECIAL_USE` | Optional battery monitor | Service type |
| `POST_PROMOTED_NOTIFICATIONS` | API 36.1+ Live Update chip | Install-time |
| SAF grants | Storage/archive/GPS audit | Per-tree user choice |
| Photo Picker/system MediaStore consent | Quick clean | Per-selection system UI |

No `INTERNET`, root, Shizuku, Accessibility Service, Device Admin,
`QUERY_ALL_PACKAGES`, or VPN permission.

## Verification

- JVM: 477 tests, 0 failures, 0 skipped.
- Lint: 0 errors, 78 warnings, 5 hints.
- Debug build: passed.
- Instrumentation: 163 tests, 0 failures, 0 skipped on API 37 emulator `PMTest`.
- Release: `:app:verifyApkSize` passed; R8/resource shrink/lint-vital passed.
- APK sizes: universal 10,366,223 bytes; arm64 4,689,333; armv7 3,636,023.
- SHA-256: arm64 `f2f0c9727dbedf4735e175879bda17ca7847fa7be33270b1ff2f58750ff9fcf0`;
  universal `a60746f08a73f8501fe573b7a0909e6a92ba0486f9c3683d9b2e8982417a576e`.
- Physical RMX3511: not connected; all hardware/OEM checks are DEVICE-UNVERIFIED.
- Merged manifest adds `PACKAGE_USAGE_STATS` plus WorkManager's `WAKE_LOCK` and
  `RECEIVE_BOOT_COMPLETED` and AndroidX's dynamic-receiver permission. No `INTERNET`.

## Known remaining issues

- No physical Android 13 Realme validation.
- Full translations/per-app language choices are not delivered; English locale only.
- Realme/ColorOS App Quick Freeze can disable the app package in the background. The
  service now refreshes on power broadcasts, but no app API can override an OEM
  package freeze.
- Per-app standby buckets are public only for this app.
- Optional Privacy Watch change notifications are not wired.
- Manual TalkBack traversal of new screens is pending.
- SAF/Photo Picker positive dialogs and GPS rewrite need device verification.

## Git state

- Branch: `main`
- Original commit: `9701b2a`
- No commit, push, tag, release, or deployment performed.
- Worktree contains the campaign changes for review.
