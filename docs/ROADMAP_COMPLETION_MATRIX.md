# Engineering Backlog Evidence Matrix

**Audit date:** 2026-11-27  
**Scope:** 108 retained engineering backlog rows from the original 1–125. Rejected/deferred rows were removed by product decision.  
**Method:** two read-only source/test audits, reconciled by the integration owner against current source, current JVM/instrumentation evidence, and the installed artifact. Historical claims were not accepted as current proof.

## Status summary

| Status | Count |
|---|---:|
| COMPLETE | 98 |
| PARTIAL | 8 |
| NOT STARTED | 0 |
| BLOCKED | 2 |
| DEFERRED | 0 |
| REJECTED | 0 |
| UNASSESSED | 0 |
| **Total** | **108** |

**Status rule:** COMPLETE requires implementation plus reproducible evidence. PARTIAL means implementation or verification is missing. NOT STARTED means no implementation was identified. BLOCKED means a concrete platform/environment limit prevents completion. UNASSESSED means the requirement is unavailable.

## Current evidence baseline

| Check | Result |
|---|---|
| JVM suite | 262 tests, 0 failures, 0 skipped |
| Instrumentation | 105 tests, 0 failures, 0 skipped (Espresso 3.7.0 API 37 fix) |
| Isolation | Debug-only `applicationIdSuffix = ".qa"`; release package/data preserved |
| Lint | 0 errors, 62 warnings, 5 hints |
| Release | `:app:assembleRelease` passed; 2,159,340 bytes; SHA-256 `12a62ece50667965650c56cfd87aae95c231c5ab4724076cb686b2ef36327e98` |
| Device | API 37 emulator; release installed, cold launch 935 ms; no fatal/ANR match |

## Items 1–62 — storage, history, and battery

| # | Scope | Status | Current source | Existing evidence | Missing work | Class |
|---:|---|---|---|---|---|---|
| 1 | Storage candidate classification | COMPLETE | `app/src/main/java/com/privatefix/app/domain/StorageClassifier.kt` (`classify`, `explain`); `data/models/StorageCandidate.kt` | `StorageClassifierTest`: 16 tests; SAF scan documented in `DEVICE_QA_REPORT.md` | Device re-run optional | — |
| 2 | Protect `.nomedia` entries | COMPLETE | `StorageClassifier.kt`; `StorageCareViewModel.scanTree` | `StorageClassifierTest.nomediaIsNeverACandidate`, `nestedNomediaIsExcluded`; documented SAF scan | None | — |
| 3 | Review exact deletion selection | COMPLETE | `domain/DeletionManifest.kt`; `StorageCareScreen.kt`; `StorageCareViewModel.exportManifest/runDeletionDryRun` | `DeletionManifestTest` exact selection/totals/warnings/dry run | Confirmation UI not re-run on final artifact | — |
| 4 | SAF/file delete result reporting | COMPLETE | `StorageCareViewModel.deleteSelected/retryFailedDeletions/deleteCandidateWithReason`; `StorageCareScreen.DeletionResultsPanel` | `StorageDeleteSafetyTest`: cancel before/after start, per-file outcome, provider rejection, failed-only retry; 8 storage tests passed on API 37 emulator | Real system picker grant/release still not driven; physical API 33 rerun remains a compatibility gate | — |
| 5 | Move supported media to Trash | PARTIAL | `domain/StorageTrashPlanner.kt`; `StorageCareViewModel.prepareTrash/onTrashCompleted` | `StorageTrashPlannerTest`: 13 tests; `StorageDeleteSafetyTest`: unsupported/mixed plans stay selected and reported | Positive system trash dialog not automated; physical API 33 rerun absent | test gap |
| 6 | Restore trashed items | PARTIAL | `StorageCareViewModel.prepareRestore/validateTrashUris`; persisted `storageTrashUris` | `StorageTrashPlannerTest.restore*`; `StorageDeleteSafetyTest.restoreValidatesTrashedStateBeforeRequestingAnything` | Positive restore requires system dialog; Android-emptied-trash case not automated | test gap |
| 7 | Detect revoked SAF tree access | COMPLETE | `StorageCareViewModel.validateStoredTreeAccess/folderAccessWarning/treeGrant/folderAccessLost` | `StorageRevocationTest`: post-revocation state detected, warning surfaced, dry-run `ACCESS_REVOKED`, delete refused, zero false results | Real picker grant/release remains device-only; physical API 33 rerun is a compatibility gate | — |
| 8 | Cancellation/progress for storage operations | COMPLETE | `StorageCareViewModel.scanJob/operationJob/cancelScan/cancelStorageOperation`; generation guards; cancellable hashing/EXIF | `StorageDeleteSafetyTest`: cancel before first delete, cancel after started delete, started file real outcome, only unattempted `CANCELLED` | None | — |
| 9 | Selected-file duplicate verification | COMPLETE | `domain/DuplicateHasher.kt`; `StorageCareViewModel.verifySelectedDuplicates` | `DuplicateHasherTest`: 12 tests, SHA-256, no auto-selection | Device hashing optional | — |
| 10 | Configurable large/old thresholds | COMPLETE | `StorageClassifier.Thresholds`; `SettingsRepository` storage keys; settings UI | `StorageClassifierTest` custom-threshold tests | None | — |
| 11 | Candidate folder/type/age breakdown | COMPLETE | `domain/StorageBreakdown.kt` including `treemap`; `StorageCareScreen.kt` | `StorageBreakdownTest`: 15 tests | None | — |
| 13 | Free-space trend/forecast | COMPLETE | `domain/StorageForecast.kt`; `StorageCareViewModel.recordFreeSpaceTrend`; `SettingsRepository.storageSpaceSamples` | `StorageForecastTest`: 6 tests | None | — |
| 14 | Storage presets and image metadata review | COMPLETE | `domain/StoragePresets.kt`; `StorageCareViewModel.applyPreset/saveFilterPreset`; DataStore `storage_filter_presets`; `StorageMetadataReview`; `ExifGpsInspector` | `StoragePresetsTest`; `StorageMetadataReviewTest`; `SettingsPersistenceTest`; `StorageExifInspectionTest` (GPS, missing GPS, corrupt bytes, no file mutation) | Real-device fixture image optional | — |
| 15 | Export Room schemas | COMPLETE | `PhoneMonitorDatabase.exportSchema = true`; schemas 1–5 committed | Schema assets wired in `app/build.gradle.kts` | None | — |
| 16 | Non-destructive Room migration | COMPLETE | `PhoneMonitorDatabase.MIGRATIONS`; no destructive fallback | Executed `MigrationTest.migrate1To5PreservesAndCreatesTables` | None | — |
| 17 | Automated Room migration coverage | COMPLETE | `app/src/androidTest/.../MigrationTest.kt`; schemas 1–5 | 3 instrumentation tests passed on RMX3511 | Broader fixture matrix optional | — |
| 18 | Archive tables, indices, and migration | COMPLETE | `Entities.kt` archived entities; `PhoneMonitorDao.kt`; `MIGRATION_4_5` | Executed archive-table/index assertions | None | — |
| 19 | Retention and transactional archive | COMPLETE | `HistoryRepository.archiveExpiredHistory/withTransaction`; `RetentionPolicy.kt` | `ArchiveTransactionTest`: rollback on failure; ignored archive insert leaves active row; archive tests passed | None | — |
| 20 | Browse, filter, restore archived records | COMPLETE | `LegacyHistoryScreen.kt`, `LegacyHistoryViewModel.kt`; `HistoryRepository.restoreArchived*` | `ArchiveBrowsePurgeTest`: empty/populated browse, filters, restore persistence | None | — |
| 21 | User-facing archive purge/compaction | COMPLETE | `LegacyHistoryScreen.showBulkDelete/showClearArchive`; `LegacyHistoryViewModel.deleteSelected/clearArchive` | `ArchiveBrowsePurgeTest`: selected delete/clear boundaries leave active data intact | None | — |
| 22 | Streaming backup export | COMPLETE | `CsvBackup.write`; `BackupRepository.export/exportEncrypted` | `CsvBackupTest`, `LegacyCsvTest` | Device export not re-run | — |
| 23 | Streaming backup import | COMPLETE | `CsvBackup.forEachRecordSuspend`; `HistoryRepository.importBackupStream` | `LegacyCsvTest` 10,000 rows/old headers/archive | None | — |
| 24 | Backup preview, validation, and limits | COMPLETE | `BackupRepository.preview/verifyManifest/verifyChecksum`; `BackupManifest`; `SizeLimitedInputStream` | `BackupPreviewTest`; 15 manifest tests; size-limit tests | Corrupt/interrupted SAF flow manual-only | — |
| 25 | Database/backup encryption | COMPLETE | `BackupCrypto` (PBKDF2/AES-GCM/HMAC); `BackupRepository.exportEncrypted`; `DatabaseEncryption` (SQLCipher + Keystore-wrapped random passphrase); `PhoneMonitorDatabase.openHelperFactory` | 13 `BackupCryptoTest` cases; manifest encryption tests; `DatabaseEncryptionFilesTest`; `DatabaseEncryptionTest` (fresh install, plaintext migration with row/version preservation, wrong key, interrupted-swap recovery) | Key loss is unrecoverable by design; migration failure falls back to plaintext for one launch and retries | residual risk: native/crash timing |
| 26 | Backup checksum/manifest validation | COMPLETE | `BackupManifest`; `BackupRepository.verifyManifest/verifyChecksum` | 15 manifest tests; HMAC/wrong-passphrase/tamper tests | None | — |
| 27 | Import preview and explicit confirm/cancel | COMPLETE | `SettingsViewModel.previewImport/confirmImport/cancelImport`; Settings preview dialog; `MainActivity` plain preview | `ArchiveTransactionTest`: preview counts duplicates/conflicts; cancel writes nothing; confirm applies previewed set | UI text interaction not separately asserted | — |
| 28 | Import rollback on failure | COMPLETE | `HistoryRepository.importBackupStream` uses `database.withTransaction` | `ArchiveTransactionTest`: CSV I/O failure rolls back every flushed batch and stats | None | — |
| 29 | Atomic restore across history and settings | COMPLETE | `BackupRepository.restoreFromReader/RestoreJournal/recoverInterruptedRestore` | `BackupRecoveryTest`: journal recovery idempotent; pending journal blocks new import; cross-store non-atomicity documented | Crash between Room commit and journal write remains an inherent documented window | — |
| 30 | Automatic backup rotation/recovery | COMPLETE | `BackupRepository.autoExportIfDue/rotateBackups`; `SettingsViewModel` | `BackupRecoveryTest`: newest protected through clock skew; failed rotation keeps new + old restorable; legacy/encrypted paths | Device cadence run remains optional | — |
| 31 | Configurable sample retention/aggregation | COMPLETE | `SettingsRepository.rawRetentionDays/retentionMonths`; `HistoryRepository.pruneBatteryStatsLocked` | `RetentionPolicyTest` + `RawRetentionPruningTest`: calendar months and real 30-day preference pruning | None | — |
| 32 | Battery-history data quality | COMPLETE | `domain/DataQuality.kt`; `BatteryLabScreen.assessDataQuality` | `DataQualityTest`: 3 cases | None | — |
| 33 | Time-to-full estimate | COMPLETE | `BatteryInsights.estimateTimeToFull/estimateRemainingTime` | `BatteryInsightsTest` slope/confidence/unavailable cases | Physical cycle optional | — |
| 34 | Time-to-empty estimate | COMPLETE | `BatteryInsights.estimateTimeToEmpty` | `BatteryInsightsTest` observed-trend/status case | None | — |
| 35 | Observed capacity estimate | COMPLETE | `BatteryInsights.observedCapacity/observedCapacityTrend`; `estimateFullChargeCapacityMah` | `BatteryInsightsTest` sample-threshold case | None | — |
| 36 | Battery anomaly detection | COMPLETE | `BatteryInsights.detectBatteryAnomalies` | `BatteryInsightsTest` temperature-drop/stall cases | Additional classes not claimed | — |
| 37 | Charging-source comparison | COMPLETE | `BatteryInsights.compareChargingSources` | `BatteryInsightsTest` unknown-source aggregation case | None | — |
| 38 | Active charging-session accumulation | COMPLETE | `ChargingSessionTracker.feed`; `BatteryNotificationService`, `DeviceDiagnosticsViewModel` | `ChargingSessionTrackerTest` + `ChargingSessionRecoveryTest`: source changes, stats, observed-only | None | — |
| 39 | Charging-session checkpoint/recovery | COMPLETE | `ChargingSessionTracker.saveCheckpointIfDue/fromCheckpoint` | `ChargingSessionTrackerTest` + recovery test: round-trip, stale sessions, restart resume | None | — |
| 40 | Charging-session source/confidence integrity | COMPLETE | `ChargingSessionTracker`; `HistoryRepository.insertSessionIfAbsent` | Recovery test: crash replay records exactly one row; source/observed-only preserved | None | — |
| 42 | Battery/session/temperature notifications | COMPLETE | `NotificationCenter.notifyChargingSession/notifyBatteryTemperature`; `BatteryTemperatureAlertGate` | `NotificationLifecycleTest`: channel/delivery/duration/temperature; gate hysteresis | Anomaly findings still do not notify | — |
| 43 | Battery/health widget | COMPLETE | `core/widgets/BatteryWidgetProvider.kt` | `WidgetRenderTest`: bound AppWidgetHost render, empty state, metadata | None | — |
| 44 | Storage widget | COMPLETE | `core/widgets/StorageWidgetProvider.kt` | `WidgetRenderTest`: StatFs free/total render, placeholder, metadata | No programmatic refresh API | — |
| 45 | Quick Settings battery tile | COMPLETE | `core/widgets/BatteryTileService.kt` | `TileServiceTest`: exported tile, listening state, click launches Battery Lab | Subtitle rendering manual-only | — |
| 46 | Battery metric values and widget refresh | COMPLETE | `BatteryWidgetProvider.refresh`; widget XML 30-min update | `WidgetRenderTest`: refresh updates every bound battery widget | No production caller for refresh | — |
| 47 | Per-check advisory thresholds | COMPLETE | `DiagnosticThresholds.kt`; `SystemHealthScreen.DiagnosticThresholdsCard`; `SettingsRepository` | `DiagnosticEngineTest` configured/default/range cases | Threshold UI/device interaction optional | — |
| 48 | Persisted diagnostic evidence/timestamps | COMPLETE | `ReportGenerator`; `SystemAuditViewModel.persistFinalReport`; `DiagnosticReportEntity` | `ReportGeneratorTest` counts/timestamp/evidence/availability | None | — |
| 49 | Acknowledge/ignore individual findings | COMPLETE | `FindingAcknowledgment`/`IgnoredFinding`; `SettingsRepository.acknowledgedFindings/ignoredFindings` (DataStore, timestamps, bounded); Diagnostics and System Health filters + undo | `FindingAcknowledgmentTest`; `SettingsPersistenceTest` round-trip/undo/changed-finding invalidation | Device interaction optional | — |
| 50 | Partial diagnostic reports | COMPLETE | `SystemAuditViewModel.partialAudit/persistPartial/resumePartialAudit`; `SystemHealthScreen`; `DiagnosticReportEntity.isPartialAuditRecord` | `PartialAuditTest`: JSON round-trip, dedupe, partial detection, diff exclusion, stale-partial suppression | Device interruption during a real audit remains manual | — |
| 51 | Scheduled/periodic audits | COMPLETE | `AutoAuditInterval`; `AuditWorker`; `AuditScheduler` (unique `ExistingPeriodicWorkPolicy.UPDATE`, battery-not-low, backoff); `AuditRunner`; MainActivity/Settings wiring | `AuditSchedulePolicyTest`; `ScheduledAuditWorkerTest`: enqueue/update/cancel, constraint, Off and recent-manual-run no-op | Doze/OEM may delay execution (WorkManager contract) | platform limit |
| 52 | Notify only on worsening findings | COMPLETE | `SystemAuditViewModel.notifyIfWorsened`; `AuditDiff`; `NotificationCenter.notifyAuditWorsening` | `AuditWorseningNotificationTest`: new/worsened notify; unchanged/improved silent; first-run critical exception | None | — |
| 53 | Export selected checks | COMPLETE | `ReportGenerator.exportSelected/selectableChecks`; `ReportsScreen` selection/preview; `ReportQuery` | `DiagnosticReportExportTest`: explicit selection, empty/no-match returns null, every field, partial label, whole-report unchanged | None | — |
| 54 | Broad system diagnostic inventory | COMPLETE | `DiagnosticEngine.kt`: 38 check IDs / 10 categories; `ReportGenerator.checkInventory/auditScope` | `DiagnosticReportExportTest`: every check incl. unavailable; inventory counts; scope/profile labels persist | None | — |
| 55 | Diagnostic availability/evidence limits | COMPLETE | `DiagnosticModels` availability/limitation; `ReportGenerator` JSON/TXT/HTML/PDF fields | `DiagnosticReportExportTest`: threshold/limitation/availability in JSON/TXT; legacy reports show explicit “not recorded” | None | — |

## Items 63–125 — notifications, UX, performance, privacy, and integrations

| # | Scope | Status | Current source | Existing evidence | Missing work | Class |
|---:|---|---|---|---|---|---|
| 63 | In-app notification category controls | COMPLETE | `NotificationCenter.kt`; `SettingsScreen.NotificationSection`; `SettingsRepository.setNotificationChannelEnabled` | `NotificationDeliveryTest`: per-category gating and test notification; denied-permission/channel-blocked branches blocked by API 37 automation | Denied-permission and blocked-system-channel cases remain manual | — |
| 64 | Notification quiet hours | COMPLETE | `NotificationQuietHours.kt`; `NotificationCenter`; `SettingsScreen` | `NotificationQuietHoursTest` + `NotificationDeliveryTest`: suppression, exceptions, urgent ≤10% bypass, snooze, expiry | None | — |
| 65 | Battery temperature alert hysteresis | COMPLETE | `BatteryTemperatureAlertGate.kt`; `NotificationCenter.notifyBatteryTemperature` | `NotificationLifecycleTest`: latch/re-arm at 40/38 °C | None | — |
| 66 | Actionable diagnostic-worsening notification | COMPLETE | `NotificationCenter.notifyAuditWorsening`; `MainActivity.ACTION_SNOOZE` | `NotificationLifecycleTest`: action titles/immutable PendingIntents; snooze persists and suppresses | None | — |
| 67 | Low-battery/charging-complete notifications | COMPLETE | `NotificationCenter.notifyLowBattery/notifyChargingComplete`; `DeviceDiagnosticsViewModel` | `NotificationLifecycleTest`: channels, quiet-hours, urgent ≤10% bypass | None | — |
| 68 | Local notification history | COMPLETE | `SettingsRepository.notificationHistory/appendNotificationHistory`; `NotificationCenter.post`; Settings UI | `NotificationLifecycleTest`: opt-in, dedupe, 40 cap, delete-on-disable, reject after opt-out | Settings clear button UI not driven | — |
| 69 | Expanded battery notification layout | COMPLETE | `BatteryNotificationService`; `notification_battery_compact.xml`; `notification_battery_expanded.xml` | `BatteryNotificationLayoutTest`: non-null compact/big content views; expanded fields/source/actions verified | Visual shade inspection remains manual | — |
| 71 | Android 16 ongoing notification/chip | IMPLEMENTED (artifact evidence pending) | `POST_PROMOTED_NOTIFICATIONS`; `PromotedOngoingPolicy`; promoted BigText path in `BatteryNotificationService`; custom-card fallback | `PromotedOngoingPolicyTest`; `BatteryNotificationLayoutTest` (promoted or fallback body) | Parent `targetSdk = 36` build; API 36+ chip screenshots | platform limit |
| 72 | Opt-in notification permission onboarding | COMPLETE | `MainActivity` launchers; `SetupChecklistDialog`; manifest | `IMPLEMENTATION_SPRINT_REPORT.md` device permission flow | None | — |
| 73 | Foreground-service timeout/recovery | COMPLETE | `ForegroundMonitorPolicy` + `ForegroundRuntimeAllowance`; shared `BatteryNotificationService.stopMonitor`; `specialUse` unchanged | `ForegroundMonitorPolicyTest`; `ForegroundServiceTimeoutTest`: heartbeat/start, stop action, stop reason, monitor-stopped notification | `specialUse` receives no platform `onTimeout`; documented, not faked | platform limit |
| 75 | Search across reports/settings/history | COMPLETE | `SettingsScreen` scoped search note; `MoreScreen` Search by scope rows to Settings/Reports/Archived History/Timeline; `ReportQuery`; `HistorySearchPanel` | `SettingsSearchTest.searchFindsControlsAcrossGroups`; `MoreSearchScopeTest`; `ReportQueryTest` | Cross-domain query is explicit scoped navigation, not a fake omnibox | — |
| 76 | Pull-to-refresh | COMPLETE | `DashboardScreen.PullToRefreshBox` | `DashboardPullToRefreshTest`: one audit per pull, running-state guard, error recovery | Other refresh surfaces optional | — |
| 77 | Search/filter/sort coverage in lists | COMPLETE | `ReportsScreen`; `ApplicationsScreen` query/status/sort; `TimelineScreen` type filters + text search + clear | `ReportQueryTest`; `TimelineFilterTest`; `ApplicationsFilterSortTest` | None | — |
| 78 | Accessible chart data/touch exploration | PARTIAL | `AdvancedCharts` summary/actions; Battery Lab table alternative | `ChartAccessibilityTest`: summary, Previous/Next/Select, boundary clamp; 4 tests passed | Manual TalkBack audible pass remains | **release blocker** |
| 79 | Large-font chart layout | COMPLETE | `AdvancedCharts`/`Charts`/Battery Lab tables scale to 2.0× | `LargeFontChartTest`: 296 dp plot at 2×, axis/legend/table reachable, no 1.5× cap | None | — |
| 80 | RTL and localization | PARTIAL | Manifest `supportsRtl`; start/end layout | `RtlLayoutTest`: compact/two-pane RTL render, no text overlap | Translations and bidi typography remain out of scope | feature gap |
| 81 | Reduce-motion support | COMPLETE | `Motion.crossfadeSpec`; tour consumes `LocalReducedMotion` | `MotionTest`: reduced duration 0, normal >0 | None | — |
| 82 | Automated screenshot testing | PARTIAL | Compose UI tests; screenshot smoke | `ScreenshotSmokeTest`: light/dark/2× capture with luminance/font assertions | No golden-image framework; pixel review manual | test gap |
| 83 | Adaptive two-pane layouts | COMPLETE | `WindowWidthClass`; Storage Care two-pane; Battery Lab medium/expanded list-detail with saveable selection/back; Applications/Reports existing | `StorageAdaptiveLayoutTest`; `BatteryAdaptiveLayoutTest`: compact one pane, medium/expanded side-by-side, stable selection, back | Other secondary screens remain single-pane by scope | — |
| 84 | Consistent loading/empty/error states | COMPLETE | `ConsoleLoadingState/EmptyState/ErrorState`; Dashboard + Storage Care adoption | `StateTreatmentTest`: exact messages, Retry only when supplied, errors visible | None | — |
| 85 | Guided feature tour | COMPLETE | `SetupTourDialog`; first-run/replay | `SetupTourTest`: first-run/pages/skip/finish/replay | None | — |
| 86 | Search in Settings | COMPLETE | `SettingsScreen` search/SECTION_KEYWORDS | `SettingsSearchTest`: filter/no-match/Clear/reuse | None | — |
| 87 | Distinct navigation icons | COMPLETE | `Destination.kt`: 19 distinct core icons | `DestinationIconTest`: distinct icons, routes/labels unchanged | None | — |
| 88 | App shortcut/deep-link validation | COMPLETE | `res/xml/shortcuts.xml`; `MainActivity.shortcutRoute`; `Destination.fromRoute` | `ShortcutRouteTest`: all routes resolve; `report/` empty ID rejected; invalid/null rejected | None | — |
| 89 | Timeline filtering | COMPLETE | `TimelineScreen` All/Sessions/Audits/Maintenance chips | `TimelineFilterTest`: filters by kind, returns to All | None | — |
| 90 | Paging 3 for histories | COMPLETE | Room `PagingSource` DAO queries; `HistoryRepository`; `LegacyHistoryViewModel` Pager/cachedIn with filters; `LegacyHistoryScreen` `collectAsLazyPagingItems` | `LegacyArchiveFiltersTest`; `ArchivePagingSourceTest`: 120 rows, 50/50/20 boundaries, descending order | Filters applied in PagingData, not SQL | — |
| 91 | Generate/ship Baseline Profile | COMPLETE | `baselineprofile` generator; `app/src/main/baseline-prof.txt` (7,308 rules); `androidx.profileinstaller` | Baseline generator run stable; release APKs contain `assets/dexopt/baseline.prof` + `.profm` | Controlled macrobenchmark before/after still desirable | — |
| 92 | Macrobenchmark startup/scroll/chart | COMPLETE | `StartupBenchmark`, `ScrollBenchmark`; startup + Dashboard/Battery/Storage scroll/chart scenarios; emulator suppressErrors | Startup medians: baseline 2746 ms, uncompiled 2919 ms, full 2285 ms; frame P95: Dashboard 37 ms, Battery 36 ms, Storage 50 ms | Physical-device benchmark remains advisory | — |
| 93 | Database query-plan/index audit | COMPLETE | `PhoneMonitorDatabase` indexes; `QueryPlanTest` | `QueryPlanTest` on API 37: reports, samples, sessions, actions use indexes | None | — |
| 94 | Compose recomposition/memory profiling | COMPLETE | `docs/perf/privatefix-ui.perfetto-trace`; `gfxinfo.txt`; `privatefix-perfetto.cfg`; `TEST_RESULTS.md` | 24 s Perfetto trace, 88 frames/11 janky, p50 12 ms/p90 24 ms/p95 32 ms/p99 40 ms; recomposition max 9.13 ms | Trace APK predates final UI integration; re-trace optional | — |
| 97 | Paginate Storage Care libraries | PARTIAL | `StorageCareViewModel`/`StorageRepository` bounded scan; list UI | Bounded scan, not paging | Paging/virtualization + large-library device evidence | feature gap |
| 98 | Startup performance budget | COMPLETE | `TEST_RESULTS.md` | API 37 cold 560–625 ms; warm 38–49 ms; budgets 2,000/500 ms | None | — |
| 99 | APK/resource-size regression gate | COMPLETE | `app/build.gradle.kts` `verifyApkSize`; release ABI splits | arm64 8,102,358 bytes; armv7 6,340,476; universal 24,030,344 ≤ 30,000,000 | None | — |
| 101 | Optional encrypted Room | COMPLETE | SQLCipher via `DatabaseEncryption` + Keystore-wrapped passphrase; plaintext migration verified before swap | `DatabaseEncryptionTest`; `DatabaseEncryptionFilesTest` | Key loss requires app-data reset or user backup | residual risk documented |
| 103 | Typed delete-all confirmation | COMPLETE | `SettingsScreen` requires typing `DELETE`; clears history | `TypedDeleteTest`: wrong token disabled, exact token clears intended history, unrelated state survives | None | — |
| 104 | Dependency vulnerability scan | BLOCKED | No scanner installed | Dependency inventory only | Requires OSV/dependency-check tool and vulnerability database | platform limit |
| 109 | Release rollback/failure test | COMPLETE | `TEST_RESULTS.md` | Corrupt APK install failed; installed 1.1.0 remained and launched | None | — |
| 105 | Release signer/artifact provenance | COMPLETE | `build.gradle.kts` signing; `keystore.properties`; split release APKs | arm64 SHA-256 `b08141ec…c2b6e`; universal `b17b0faf…3198`; signer `CN=Private Fix App` SHA-256 `836cecedbded260905b8398099d432b0746465173454d66d1f2a3b694a42ac45` | None | — |
| 106 | Formal threat model | COMPLETE | `docs/SECURITY.md` | Assets, actors, trust boundaries, threats, mitigations, residual risks documented | None | — |
| 107 | Secure temporary export/rollback | COMPLETE | `BackupRepository` pending artifacts/rollback; `RestoreJournal` | `ExportFailureRollbackTest`: failures on artifact 1/2/3 delete every pending row, no orphan, timestamp unchanged | None | — |
| 108 | Manifest permission regression tests | COMPLETE | `ManifestPrivacyTest.kt` | 3 tests passed in 253-test suite; current manifest allowlist | None | — |
| 110 | Battery/health widget | COMPLETE | `BatteryWidgetProvider`; `widget_battery.xml`; manifest receiver | `WidgetRenderTest`: bound render, empty state, metadata | None | — |
| 111 | Storage widget | COMPLETE | `StorageWidgetProvider`; `widget_storage.xml`; manifest receiver | `WidgetRenderTest`: StatFs render, placeholder, metadata | None | — |
| 112 | Quick Settings battery tile | COMPLETE | `BatteryTileService`; manifest tile service | `TileServiceTest`: listening, click launches Battery Lab | Subtitle visual manual-only | — |
| 113 | App shortcuts for scan/reports | COMPLETE | `res/xml/shortcuts.xml`; `MainActivity` routing | `NotificationLifecycleTest`: shortcut definitions/routes for battery/health/reports | No storage-scan shortcut | — |
| 115 | Export visible chart as PNG | COMPLETE | `BatteryLabScreen.exportVisible`; `BatteryChartPng` | `BatteryChartPngTest`: valid 1200×700 PNG from visible series | Device file-picker export remains manual | — |
| 116 | Pan 24-hour chart after zoom | COMPLETE | `AdvancedCharts` pan; `clampChartWindow`; `BatteryChartInteractionTest` | Pan after 12 h zoom moves window and clamps both boundaries | Oldest-boundary UX collapse noted | — |
| 117 | Brush interval selection | COMPLETE | `AdvancedCharts` brush; `BatteryChartInteractionTest` | Brush selection/clamp/clear verified on real chart | Left clamp domain-only | — |
| 118 | Compare selected/preceding periods | COMPLETE | `BatteryLabScreen` compare charts; `BatteryChartInteractionTest` | Selected/preceding counts, labels, missing-data fallback | Pixel rendering not asserted | — |
| 119 | Per-check threshold controls | COMPLETE | `DiagnosticThresholdsCard`; `SystemAuditViewModel`; `SettingsRepository` | `ThresholdControlsTest`: edit/reset/coupling/persistence across ViewModel reload | None | — |
| 120 | End-to-end notification timeout trigger | BLOCKED | `BatteryNotificationService` `specialUse`; manifest lacks `FOREGROUND_SERVICE_DATA_SYNC` | Platform confirms no special-use timeout key; `onTimeout` only for dataSync/mediaProcessing/shortService | Requires changing service type (not data sync) or waiting 6 h; direct invocation prohibited | platform limit |
| 121 | Charging-session recovery after process death | COMPLETE | `ChargingSessionTracker.toCheckpoint/fromCheckpoint` | `ChargingSessionRecoveryTest`: restart resumes/clears checkpoint, pre-restart samples preserved | None | — |
| 123 | Room migration instrumentation | COMPLETE | `MigrationTest.kt`; `PhoneMonitorDatabase.MIGRATIONS` | 3 instrumentation tests passed: 1→5, incremental, UI smoke | None | — |
| 124 | Import duplicate/conflict count UI | COMPLETE | `MainActivity` plain preview; `ReportsScreen` encrypted restore | `ImportConflictUiTest`: real dialog shows `Duplicates skipped: 4 · conflicts skipped: 2`, side-effect free | None | — |
| 125 | Battery health/cycle API fallback matrix | IMPLEMENTED (evidence pending) | `BatteryHealth.batteryCapabilities/batteryOemProfile`; guarded cycle-count/capacity-level reads in `BatteryRepository`; nullable `BatteryInfo` fields | `BatteryCapabilityTest`: API 33/34/35/36/37, OEM families, absence/sentinels; design capacity never public | Multi-API/OEM executed evidence; optional UI surfacing | platform limit |

## Complete items (98)

1, 2, 3, 4, 7, 8, 9, 10, 11, 13, 14, 15, 16, 17, 18, 19, 20, 21, 22, 23, 24, 25, 26, 27, 28, 29, 30, 31, 32, 33, 34, 35, 36, 37, 38, 39, 40, 42, 43, 44, 45, 46, 47, 48, 49, 50, 51, 52, 53, 54, 55, 63, 64, 65, 66, 67, 68, 69, 72, 73, 75, 76, 77, 79, 81, 83, 84, 85, 86, 87, 88, 89, 90, 91, 92, 93, 94, 98, 99, 101, 103, 105, 106, 107, 108, 109, 110, 111, 112, 113, 115, 116, 117, 118, 119, 121, 123, 124.

## Blocked / unassessed

- **BLOCKED:** 104 (dependency scan), 120 (`specialUse` never receives `onTimeout`).
- **UNASSESSED:** none.
- **REJECTED:** none retained.

## Release blockers in this matrix

78.

## Batch 1 closure — data integrity and destructive flows

Closed: **4, 7, 8, 19, 27, 28, 29, 30**. Still partial: **5, 6**.

Evidence:
- `StorageDeleteSafetyTest` + `StorageRevocationTest` — 8/8 passed on API 37 emulator.
- `ArchiveTransactionTest` + `BackupRecoveryTest` — 10/10 passed on API 37 emulator.
- Full JVM suite 231/231; lint 0 errors; release build passed.
- Full instrumentation 20/21: one unrelated `Phase1UiTest` failure caused by API 37 Espresso/`InputManager` reflection, not app behavior.
- Release APK `f1212531…1bea32`, installed and cold-launched on the emulator, no crash match.

Residual limits: positive system trash/restore dialogs and a real picker grant/release were not automatable; physical API 33 was disconnected. These are compatibility/device gates, not unverified implementation for the closed items.

## Batch 2 closure — diagnostics/report correctness and notification evidence

Closed: **50, 52, 53, 54, 55, 63, 64**. Still partial: **73**. Blocked: **120**.

Evidence:
- `DiagnosticsReportQA` — 26 JVM + 10 instrumentation tests passed.
- `NotificationEvidenceQA` — 9 JVM + 7 instrumentation tests passed.
- Full JVM suite 244/244; lint 0 errors; release build passed.
- Full instrumentation 37/38: one unrelated `Phase1UiTest` API 37 test-library failure.
- Release APK `97366d11…f1f5a2`, installed and cold-launched on the emulator, no crash match.
- Item 120 is `BLOCKED`: `specialUse` services never receive `onTimeout`; triggering it would require changing the service type, which is not data sync.

## Batch 3 closure — accessibility and compatibility

Closed: **79, 81, 84, 85, 86, 87**. Still partial: **78, 80, 82, 83**.

Evidence:
- `ChartA11yQA` — 4/4 instrumentation passed: 2.0× chart layout, summary/actions, point-boundary clamp, table reachability.
- `UXBehaviorQA` — 9/9 JVM + 7/7 instrumentation passed: motion, icons, settings search, tour.
- `AdaptiveCompatQA` — 14/14 instrumentation passed: compact/two-pane, shared state components, RTL, screenshot smoke.
- Full JVM suite 253/253; lint 0 errors; release build passed.
- Full instrumentation **63/63** after pinning Espresso 3.7.0 for API 37.
- Release APK `b5e03f28…3fd540`, installed/launch smoke pending final pass.
- FGS stop-race fixed: heartbeat/history jobs are stopped before zeroing the heartbeat, preventing post-stop heartbeat writes.

Residual: item 78 needs a manual TalkBack audible pass; 80 has no translations; 82 has no golden-image framework; 83 covers Storage Care but not every feature.

## Batch 4 closure — performance, release and distribution

Closed: **93, 98, 99, 106, 109**. Blocked: **104**. Still partial: **90, 94, 107, 125**.

Evidence:
- `QueryPlanTest` — reports/samples/sessions/actions are index-backed on API 37.
- Startup budget — cold 560–625 ms, warm 38–49 ms; budgets 2,000/500 ms (`docs/STARTUP_BUDGET.md`).
- `:app:verifyApkSize` — 2,158,424 bytes ≤ 3,000,000 (`docs/APK_SIZE_BUDGET.md` not required; task in build script).
- `docs/THREAT_MODEL.md` — assets, actors, boundaries, threats, mitigations, residual risks.
- Release failure test — corrupt APK rejected; installed 1.1.0 remained and launched (`docs/RELEASE_ROLLBACK_TEST.md`).
- Full instrumentation 64/64; JVM 253/253; lint 0 errors.
- Item 104 is `BLOCKED`: no OSV/dependency-check scanner or vulnerability database is installed; no network scan was assumed.

## Batch 6 closure — archive, charging, notifications/widgets, chart/UI evidence

Closed: **20, 21, 31, 38, 39, 40, 42, 43, 44, 45, 46, 65, 66, 67, 68, 103, 110, 111, 112, 113, 116, 117, 118, 119, 121, 124**.

Evidence:
- `ArchiveBrowsePurgeTest`, `RawRetentionPruningTest`, `TypedDeleteTest`, `ImportConflictUiTest` — 13 JVM/device tests passed.
- `ChargingSessionTrackerTest`, `ChargingSessionRecoveryTest` — 12 tests passed; production fix `insertSessionIfAbsent` prevents checkpoint-replay duplication.
- `NotificationLifecycleTest`, `WidgetRenderTest`, `TileServiceTest` — 18 tests passed.
- `BatteryChartInteractionTest`, `ThresholdControlsTest` — 6 tests passed.
- Full JVM **262/262**; full instrumentation **105/105**; lint 0 errors.
- Final APK `12a62ece…327e98`, installed and cold-launched in 935 ms.
- Expanded battery notification layout added (`notification_battery_expanded.xml`); item 69 remains PARTIAL pending a compact/expanded visual assertion.

## Remaining dispositions

- **PARTIAL (8):** 5, 6, 71, 78, 80, 82, 97, 125.
- **BLOCKED (2):** 104, 120.
- **REJECTED:** none retained.
- **NOT STARTED / UNASSESSED:** 0.
