# Changelog

## 2026-12-29 — v1.7.0 Auto-start monitor on reboot

- Added `MonitorBootReceiver` (`RECEIVE_BOOT_COMPLETED`) to restart the optional
  foreground battery monitor after device reboot, quickshot, or app update.
- Restart is gated by the persisted monitor setting and notification permission, so
  an explicitly stopped monitor stays stopped across restarts.
- Added `MonitorBootPolicy` with JVM coverage and updated manifest least-privilege
  tests.
- Version metadata: 1.7.0 / versionCode 11.

## 2026-11-29 — v1.6.0 Platform Polish

- Added a Storage Scan Quick Settings tile that only opens Storage Care; it never starts a scan.
- Added a Storage Scan launcher shortcut with route validation.
- Final version metadata: 1.6.0 / versionCode 10.
- Added manifest locale configuration for English; full translation is not claimed.
- Battery monitor now refreshes on `ACTION_POWER_CONNECTED`, `ACTION_POWER_DISCONNECTED`
  and `ACTION_BATTERY_CHANGED` immediately instead of waiting for the polling loop.
  The source is included in the notification signature.
- Documented Realme/ColorOS App Quick Freeze: the app can refresh on power broadcasts,
  but Android exposes no API to override an OEM package disable.

## 2026-11-29 — v1.5.0 Privacy Watch

- Added local app-change review for version, installer, signing SHA-256, sensitive
  permissions and special access. Signer/installer changes are review signals, not
  malware claims; missing metadata is not a change.
- Added a bounded SAF EXIF GPS audit. GPS stripping writes a verified copy, keeps
  the source by default, and offers replacement/deletion only after re-reading the
  output. A rollback journal records copies.
- Added a maintenance digest derived from existing reports and app changes; no new
  collection engine or network path.
- Persistence uses feature-owned DataStore; no Room migration was required.

## 2026-11-29 — v1.4.0 Battery & Thermal Coach

- Added charging-habit analysis from saved samples/sessions: time above 80/90%,
  at 100%, overnight charging, hot charging, cycles/week and deep discharges.
  Missing data remains missing; thresholds and method are disclosed.
- Added an optional once-per-session 80% reminder through the existing foreground
  monitor. It respects Battery alerts channels and quiet hours and never limits charge.
- Added a monitor-only thermal timeline (API 29+) with charging, temperature and
  session context. Correlation is labelled as correlation, not causation.

## 2026-11-29 — v1.3.0 Storage Guardian

- Added perceptual-hash near-duplicate review distinct from exact SHA-256 duplicates;
  no automatic selection.
- Added corrupt-media checks (zero-byte, invalid/truncated images, unreadable video
  metadata) with explicit inaccessible/unsupported/incomplete states.
- Added SAF archive to SD/user folder using COPY → VERIFY → optional explicit source
  deletion, with journal, duplicate-name handling, cancellation and rollback.
- Added Photo Picker quick clean using system-mediated MediaStore delete/trash consent.
- Added new-since-last-scan deltas; no broad media read permission was added.

## 2026-11-29 — v1.2.0 App Insights

- Added optional Usage Access (`PACKAGE_USAGE_STATS`) for launcher-visible apps only.
- Added per-app storage/cache, Wi-Fi/mobile counters, last used, foreground time and
  standby bucket. Shared UIDs are aggregated and labelled; missing values stay null.
- Added unused 30/60/90-day filters, sorting and read-only app actions.
- Updated Network to show per-app traffic only after opt-in and Usage Access, and
  corrected diagnostics copy. No cache clearing or automatic uninstall.

## 2026-11-28 — Batch 9: task-first UX, chart accessibility, Macrobenchmark

- Home is cleanup-first with one `Find removable files` action; diagnostics/reports live in More.
- Fixed Storage tab restoring Settings from the saved back stack.
- Battery health/time estimates gated by confidence; OEM cycle/capacity labelled.
- Contextual one-at-a-time permissions; first-run tour→checklist ordering.
- Charts: tap-to-select detail, TalkBack point stepping, 8-cell golden matrix.
- Fixed pointer-input tight loop that hung brush/compare charts.
- Startup and scroll/chart Macrobenchmark scenarios run on API 37 emulator.
- Final: 351 JVM tests, 160/162 device tests (2 order-sensitive pass isolated), 0 lint errors.

## 2026-11-28 — W2 storage trust & safety + clock-format preference

- Persistent protected folders/exclusions in DataStore (`storage_protected_folders`, bounded to 50):
  SAF tree URIs, absolute paths or relative paths are matched case-insensitively with path-segment
  boundaries. Protected files are skipped during walks and filtered again on publish, so they never
  reach results, counts, presets, totals or selections; dry runs and permanent deletion refuse a
  protected selection. UI adds by folder picker or typed path and removes it with confirmation.
- Media batches keep the Android 11+ `MediaStore.createTrashRequest` path (system confirmation,
  MediaStore-only eligibility, SAF items reported as permanent-only and left selected). The API gate
  is now a tested pure predicate (`StorageTrashPlanner.supportsSystemTrash`).
- Scheduled scan: opt-in `StorageScanInterval` (Off default; daily/weekly/monthly) backed by a
  unique WorkManager chain whose name/tag are distinct from the audit scheduler. The worker re-reads
  the setting each run, scans only the selected SAF tree, honors thresholds and protected folders,
  and posts one local notification with the removable count plus a deep link to Storage Care. It has
  no delete path. A manual scan stamps the same window so the scheduled run does not duplicate it.
- Time format preference (`time_format_mode`): System default / 12-hour / 24-hour in Appearance.
  Applied centrally through `FormatUtils`/`TimeFormatPreferences` for clock times, detail rows,
  settings timestamps and chart detail labels. CSV, report and backup-name timestamps keep their
  fixed machine-readable patterns.

### Tests added
- `StorageExclusionsTest` (normalization, SAF tree authority/id matching, absolute and relative
  path boundaries, case-insensitivity, label decoding, filtering).
- `StorageScanSchedulePolicyTest` (off/interval/last-run rules and distinct audit work chain).
- `StorageTrashPlannerTest.systemTrashGateMatchesMediaStoreAvailability` (API 29/30/34).
- `TimeFormatPreferencesTest` (mode resolution, patterns, 12/24-hour rendering with a fixed instant).
- `TimeFormatPreferenceStoreTest` (DataStore round-trip on device).


## 2026-11-28 — Batch 8: packaging, Baseline Profile, docs/repo cleanup

- Release ABI splits: arm64 8,102,358 bytes, armv7 6,340,476, universal 24,030,344.
- Generated 7,308-rule startup Baseline Profile; embedded `assets/dexopt/baseline.prof`/`.profm`; added ProfileInstaller.
- Removed rejected/deferred backlog rows; 108 retained rows (97 complete, 8 partial, 3 blocked).
- Consolidated docs to nine canonical files; removed generated build/temp/QA artifacts.
- Final gates: 315 JVM, 142 device tests, 0 lint errors.

## 2026-11-28 — Batch 7: Android 16 promoted ongoing, FGS semantics, battery capabilities

### Closed
- 71: `POST_PROMOTED_NOTIFICATIONS` declared; API 36.1+ Live Update path with
  `EXTRA_REQUEST_PROMOTED_ONGOING`, `setShortCriticalText`, and `hasPromotableCharacteristics`
  validation; the existing custom compact/expanded card remains the lossless fallback for
  API < 36.1, missing permission, disabled Live Updates, ineligible channel, or a rejected body.
- 73: documented FGS time-limit matrix (`ForegroundMonitorPolicy`) plus a real injected-clock
  allowance guard and one shared `stopMonitor(...)` recovery path. `specialUse` remains the
  service type and never receives a fabricated timeout.
- 125: explicit API/OEM battery capability matrix (`batteryOemProfile`,
  `batteryCapabilities`, `shouldReadCycleCount`, `shouldReadCapacityLevel`,
  `usableCycleCount`, `capacityLevelFromRaw`). Cycle count (API 34+) and capacity level
  (API 36) are read only when supported/present; design capacity is never claimed.

### Tests added
- `PromotedOngoingPolicyTest` (API 26/34/35/36.0/36.1/37 guards and fallback reasons).
- `ForegroundMonitorPolicyTest` (6 h/3 min/no-limit matrix and allowance transitions).
- `BatteryCapabilityTest` (API boundaries, OEM families, absence/sentinel states).
- `BatteryNotificationLayoutTest` now asserts the promoted body (no RemoteViews, promotion
  extra, title, actions, BigText source) or the custom fallback layout.

### Pending (not code)
- Parent-owned `targetSdk = 36` bump and target-36 build/install.
- API 36.x chip screenshots and a non-Google OEM execution row; item 120 stays blocked
  because `specialUse` cannot produce a platform timeout.

## 2026-11-28 — Persistence/security closure: storage presets, SQLCipher Room, finding ignore

### Closed
- 14: storage filter presets persist in DataStore (`storage_filter_presets`) and are shared by Storage Care and Settings; EXIF/GPS review now has a testable outcome model and fixture tests.
- 25: Room opens through SQLCipher with a random passphrase wrapped by an Android Keystore AES-256-GCM key; existing plaintext databases are exported, verified and swapped without dropping rows.
- 49: finding acknowledgment and ignore state persist with timestamps, bounded DataStore records, changed-finding invalidation, Diagnostics/System Health filters, and undo actions.

### Risk notes
- Keystore key loss (factory reset, key invalidation) makes the encrypted database unreadable; user backups are the only recovery path.
- A plaintext conversion failure leaves the original database untouched and opens it unencrypted for that launch; the next launch retries.

## 2026-11-28 — Batch 6: archive, charging, notifications/widgets, chart verification

### Closed
- 20/21: archive browse/filter/restore and purge boundaries.
- 31: raw-retention setting drives pruning.
- 38/39/40/121: charging accumulation, checkpoint recovery, idempotent replay, process restart.
- 42–46, 65–68: battery notifications, history, widgets, tile, refresh.
- 103: typed `DELETE` confirmation.
- 110–113: widget/tile/shortcut evidence.
- 116–119: pan/brush/compare/threshold controls.
- 124: plaintext import duplicate/conflict count UI.

### Fixed
- `HistoryRepository.insertSessionIfAbsent` prevents duplicate sessions when a checkpoint is replayed after a Room commit.
- Expanded battery notification layout added; item 69 remains partial pending compact/expanded visual assertion.
- FGS stop-race fix retained; notification tests use 20 s waits to avoid suite-order flakiness.

### Dispositions
- NOT STARTED and UNASSESSED statuses eliminated without deleting ledger rows: 17 items DEFERRED, 1 REJECTED (skip-only import conflict policy).
- Added `docs/PARTIAL_COMPLETION_RESEARCH.md` with a concrete plan, APIs, tests, and risks for all 21 PARTIAL items.

### Verified
- 262 JVM tests; **105/105 instrumentation**; lint 0 errors; release APK 2,159,340 bytes, SHA-256 `12a62ece50667965650c56cfd87aae95c231c5ab4724076cb686b2ef36327e98`; cold launch 935 ms.
- Final backlog: **82 COMPLETE, 21 PARTIAL, 17 NOT STARTED, 4 BLOCKED, 1 UNASSESSED**.
- Release remains **NOT READY**.

## 2026-11-28 — Batches 4/5: performance, release, remaining testable gaps

### Closed
- 93: query-plan audit; history queries use indexes.
- 98: startup budgets (cold ≤2 s, warm ≤500 ms) with measured samples.
- 99: `:app:verifyApkSize` gate (3 MB budget).
- 106: formal threat model.
- 109: corrupt-release install fails without removing the installed app.
- 88: shortcut/deep-link route validation; empty report IDs now rejected.
- 89: Activity Timeline filters (All/Sessions/Audits/Maintenance).
- 115: chart PNG renderer verified at 1200×700.

### Blocked
- 104: no dependency vulnerability scanner/vulnerability database is installed.

### Verified
- 253 JVM tests; 68/68 instrumentation; lint 0 errors; release APK 2,158,424 bytes, SHA-256 `e14994a2abf2cc21b13db6ad60d6848766749307f87e29d34b170a0b4d791695`; cold launch 566 ms on API 37.
- Final backlog: 56 COMPLETE, 47 PARTIAL, 17 NOT STARTED, 4 BLOCKED, 1 UNASSESSED.
- Release remains **NOT READY**.

## 2026-11-28 — Batch 3: accessibility and compatibility

### Closed
- 79: charts and tables scale to 2.0× without clipping.
- 81: reduced motion returns instant transitions; tour remains navigable.
- 84: shared loading/empty/error components adopted by Dashboard and Storage Care.
- 85: tour first-run/pages/skip/finish/replay verified.
- 86: Settings search filter/no-match/Clear verified.
- 87: 19 distinct navigation icons.

### Partial
- 78: per-point semantics/actions verified; manual TalkBack audible pass remains.
- 80: RTL rendering verified; translations remain out of scope.
- 82: light/dark/2× screenshot smoke with assertions; no golden framework.
- 83: Storage Care two-pane verified; not every feature has a two-pane layout.

### Verified
- Full JVM suite: **253 passed**.
- Full instrumentation: **63/63 passed** after Espresso 3.7.0 androidTest pin.
- Lint **0 errors**; release APK 2,158,424 bytes, SHA-256 `b5e03f28dbec37a0cd0fef440a2ec1002c340098b33ab5fbeeed4597ad3fd540`; installed and launched on API 37 emulator.
- Fixed FGS stop race: heartbeat/history jobs stop before heartbeat is zeroed.

## 2026-11-28 — Batch 2: diagnostics/report correctness and notification evidence

### Closed
- Item 50: partial-audit detection, dedupe, diff exclusion, stale-partial suppression.
- Item 52: new/worsened-only notification gating with first-run critical exception.
- Item 53: explicit selected-check export with preview and no whole-report fallback.
- Item 54: full check inventory and audit-scope counts in reports.
- Item 55: threshold/limitation/availability persisted across JSON/TXT/HTML/PDF, with explicit legacy fallbacks.
- Items 63/64: per-category notification controls and quiet-hours exceptions/urgent bypass/snooze.

### Partial / blocked
- Item 73 remains partial: stop action/heartbeat/monitor-stopped notification tested; timeout transition cannot run for `specialUse`.
- Item 120 is BLOCKED: `specialUse` services never receive `onTimeout`; changing to dataSync would misrepresent the service.

### Verified
- Full JVM suite: **244 passed**.
- Diagnostics: 26 JVM + 10 instrumentation tests passed.
- Notifications: 9 JVM + 7 instrumentation tests passed.
- Full instrumentation: 37/38; one unrelated API 37 `Phase1UiTest` Espresso/`InputManager` failure.
- Lint **0 errors**; release APK 2,142,040 bytes, SHA-256 `97366d11b7008f1f7e3f08de3d51d9be396563e36b82807c40b03407d3f1f5a2`; installed and cold-launched on API 37 emulator.

## 2026-11-27 — Batch 1: data integrity and destructive flows

### Closed
- Items 4, 7, 8: SAF per-file deletion outcomes, cancellation semantics, revoked-grant detection, and retry behavior.
- Item 19: transactional archive with ignored-insert protection.
- Items 27, 28: import preview/cancel/confirm and parser/I-O rollback.
- Items 29, 30: restore journal recovery and rotation that never deletes the newest complete backup.

### Verified
- 8 storage instrumentation tests and 10 archive/backup instrumentation tests passed on API 37 emulator.
- Full JVM suite: **231 passed**.
- `:app:lintDebug` — **0 errors, 59 warnings, 5 hints**.
- Release APK: 2,125,656 bytes, SHA-256 `f1212531cc11d52c027c731eeacdd1517b677b5ac8393be9d48b8e524d1bea32`; installed and cold-launched on API 37 emulator.
- Full instrumentation: 20/21; one unrelated `Phase1UiTest` API 37 Espresso/`InputManager` test-library failure.

### Still partial
- Items 5/6: positive system trash/restore dialogs and a real picker grant/release still require manual device interaction. Physical RMX3511/API 33 was disconnected.
- Release remains **NOT READY**; see `RELEASE_READINESS.md`.

## 2026-11-27 — Seven-agent integration wave

### Added
- Dashboard: Scan & Repair review path, health trend/deltas, quick actions, charging ETA, findings inbox, scan provenance, pull-to-refresh, explicit card states.
- Battery: session shading, observed-capacity trend, charger/cable comparison, temperature heatmap, interruption log, voltage-sag detector, accessible chart summaries.
- Storage: verified duplicate groups, per-file deletion outcomes/retry, trash/restore hardening, scan diff, treemap, presets, evidence sheet, manifest export, deletion dry run.
- Diagnostics: per-check evidence/limits, Quick/Full/Deep profiles, resumable partial audits, audit diff, threshold reset, thermal/RAM history, bounded I/O benchmark, transport log, sensor test mode.
- Reports/backup: PDF/HTML exports with templates, audit diff reports, full-text history search, saved report presets, passphrase-encrypted backups, HMAC manifest authentication, restore journal/conflict handling, redaction preview.
- Security/repair: posture card, dangerous-settings checklist, permission watchlist/explanations, app filters, repair wizard/ranking, before-after context.
- Settings/notifications: per-channel controls, test notification, bounded history, actions, quiet-hour exceptions, battery-level alerts, monitoring-health card, permission explainers, settings search, retention dashboard, AMOLED/high-contrast, reduced motion, color-blind-safe statuses, replayable tour, local crash/ANR diagnostics.

### Verified
- `:app:testDebugUnitTest` — **231 tests, 0 failures, 0 skipped**.
- Instrumentation — **3 tests, 0 failures** (Room 1→5, incremental, UI shell/settings), isolated `.qa` package.
- `:app:lintDebug` — **0 errors, 59 warnings, 5 hints**.
- `:app:assembleRelease` — passed; APK 2,125,656 bytes, SHA-256 `122f284568b79b880d3e90e7ae3df2f7874fc1abb34de440ffd5683b0016e980`.
- RMX3511 / Android 13: in-place release install, cold launch 2,960 ms, hot 131 ms, no fatal/ANR match.

### Still open
- Full screen/navigation pass, TalkBack, API 26–37 matrix, SAF destructive failure/revocation, current-device backup failure paths, background/power checks. Release remains **NOT READY**; see `RELEASE_READINESS.md`.

## 2026-11-27 — Integration fixes and final verification pass

### Fixed
- Battery-history estimate durations retain millisecond precision (with nearest-millisecond rounding before presentation); chart-window clamping retains partially overlapping selections and handles fully disjoint ranges.
- Privacy regression assertions now allow the explicitly exported widgets and permission-protected Quick Settings tile while still asserting the expected component allowlist.
- Deletion confirmation test now matches the implemented irreversible-deletion warning.
- Storage zero-byte threshold callback is wired through `StorageCareViewModel`; checkpoint JSON parsing and backup export URI lifetime compile correctly.

### Verified
- `:app:testDebugUnitTest` — 120 tests, 0 failures.
- `:app:assembleDebugAndroidTest` — instrumentation APK assembled; tests were not executed on-device.
- `:app:assembleRelease` — success; APK `app/build/outputs/apk/release/app-release.apk`, 1,896,280 bytes, SHA-256 `5d221e58ebfc9ef738b33aa3a8b14e3489cc16482ce34a31e7da77fbe750b395`.
- RMX3511 / Android 13: release installed over existing version, app launched successfully in 2,737 ms, process remained running; screenshot `docs/screenshots/final-qa/post-release-launch.png`.

### Limitations
- This was a launch smoke test, not a full screen, migration, export, deletion or power-consumption pass. TalkBack, emulator API coverage, and instrumentation execution remain unverified; see `RELEASE_READINESS.md`.

## 2026-11-27 — Backlog and release evidence reconciliation

- Added `ROADMAP_COMPLETION_MATRIX.md`, an evidence-based audit of all 125 assigned item IDs. Ten are complete, 84 partial, 28 not started, two blocked, and item 74 is unassessed because its title and requirements are missing from retained assignment records. Items 56–62 also lack preserved individual titles.
- Reconciled current progress and limitations with the 120-test/build/device launch evidence. The release remains **NOT READY**; see `RELEASE_READINESS.md` for explicit gates.


## 2026-11-27 — Physical handset UI review

### Fixed
- Detailed chart Y-axis widths now measure formatted min/mid/max labels to avoid clipping signed power and unit-bearing temperature labels on the RMX3511.

### Observed
- The 24H, 5 min–24 h zoom, metric, chart/table and export controls are reachable; trailing metrics require a horizontal swipe on the narrow handset, and brush/period-comparison controls require scrolling below the long history chart.
- This source update is pending final build/install and post-fix device screenshot verification.

## 2026-11-27 — Chart comparison and export hardening

### Fixed
- Battery history brush intervals use half-open boundaries extended past the final saved sample; adjacent comparison periods do not double-count shared endpoints.
- PNG exports break lines over missing-data gaps and render isolated samples explicitly.
- Period comparison stacks full-width on handset layouts and remains side-by-side on wide layouts; the control row scrolls horizontally.

### Verification
- Source changes and focused chart-window assertions are in place. Final JVM, instrumentation compilation, release build, and post-change device UI verification are pending.

## 2026-11-27 — Battery history zoom and signed power

### Added
- 24H battery-history chart now supports a discrete zoom slider from **5 min to 24 h**
  (5/10/15/30 min, 1/2/3/6/12/24 h), backed by raw minute samples. The control is only
  shown for 24H; 1H, 7D, 30D and 1Y retain their existing behavior.
- Power is now signed: charging is `+W`, discharging is `−W`, with a zero reference line
  on the power chart. The sign comes from `ACTION_BATTERY_CHANGED` status because current
  polarity differs by OEM.
- Power axis is data-driven: zero moves to the bottom for all-positive data, the top for
  all-negative data, and proportionally for mixed data. Padding is applied only on the
  data side, so no unused negative half exists. Negative discharge is never clipped.
  Covered by `PowerAxisTest`.

### Changed
- Removed the redundant 1H range chip; 24H is the smallest range and owns the zoom slider.
- 24H history uses raw persisted samples instead of hourly buckets so the 5-minute zoom
  has real resolution.
- Power labels now use explicit `+`/`-` formatting.

### Verified
- Device: 24H chart showed 1,177 raw samples; slider reached 5 min (5 points) and 12 h
  (525 points). Power chart rendered signed values.
- JVM suite: 54 tests, 0 failures.
- Release APK: 1,791,084 bytes, SHA-256
  `8a8f6b8084c89e918235ea65fb153cd481d6ed9b3225f0ba794a2a7b4babd703`.

## 2026-11-25 — Persistent battery notification behavior

### Fixed
- The foreground battery status card no longer re-posts on every warm app start. The
  service tracks its own running/foreground state, and `MainActivity` no longer invokes a
  redundant refresh intent.
- The status card now uses Android's tested Traffic Light pattern: a default-importance
  channel plus a notification-level silent group (`setSilent`, `setOnlyAlertOnce`,
  `localOnly`, public visibility, immediate foreground behavior). It remains visible in the
  shade and is not minimized like a low-importance/silent channel.
- The notification `when` value is pushed forward by ten years while `showWhen` stays
  false, matching Traffic Light's persistent-card ordering so it stays above newer event
  notifications without displaying a timestamp.
- The ongoing card no longer vibrates or makes a sound on refresh; the channel's sound is
  suppressed at notification level.

### Verified
- Active notification: one record, channel `phone_monitor_battery_status_v7`, importance 3,
  `groupKey=silent`, `sound=null`, `vibrate=null`, visibility `PUBLIC`.
- Warm start leaves exactly one notification record; shade screenshot shows Phone Monitor
  above the Traffic Light and other status cards.
- Status icon now uses Traffic Light's bitmap technique: 24dp×density square, 96-unit design
  canvas, white bold value (72/96) and unit (46/96), anti-aliased/subpixel text, baselines
  54/96 and 94/96. The larger unit line fixes the previously cramped `%`/`W`/`°C`.
- Notification refresh reuses the bitmap/canvas/paints, caches the `PendingIntent`, content
  views and battery filter, and polls every 30 s while the screen is off instead of every 5 s.
  Screen-on still refreshes every second and updates immediately on `ACTION_SCREEN_ON`.
- JVM suite: 53 tests, 0 failures.
- Release APK: 1,774,700 bytes, SHA-256
  `7a7a57d757e069a05f75dc8087f3c001da6a29fcdf4073e04394066ce3e2904a`.

## 2026-11-25 — Legacy history, retention and backup hardening

### Added
- Room v5 archive tables for diagnostic reports and maintenance actions, with an additive
  v4→v5 migration that preserves active history.
- Transactional, idempotent 12-month retention (configurable 6/12/24/36 months); old
  records move to the legacy archive and are never automatically deleted.
- Legacy History screen: report/action browsing, pagination, search, date/status filters,
  report detail, repair-action detail, CSV export and restore-to-active.
- Archived record types in CSV (`archived_report`, `archived_action`) with original IDs and
  archival timestamps appended to the existing schema.
- Streaming CSV writer/import parser with a 64 MB file guard, batch inserts inside a single
  Room transaction, multiline quoted-field support and accurate skipped counts.
- Automatic backup cadence selector: Daily, Weekly, Monthly.
- Tests for archived CSV round trips, multiline fields, 10,000-row parsing, old-backup
  compatibility and calendar-month retention.

### Fixed
- Setup checklist no longer flashes at launch while DataStore settings are still loading.
- `MainActivity` waits for `SettingsSnapshot.loaded` before showing first-run UI.

### Changed
- CSV import no longer loads the whole file into a string; the old 8 MB cap is replaced by
  streaming plus a documented 64 MB ceiling.
- Legacy filters use horizontally scrolling chips so long labels do not wrap vertically.
- Backup copy now describes archived-report support and the in-app archive.

### Verified
- JVM suite: 53 tests, 0 failures.
- Lint: 0 errors, 29 warnings, 1 hint.
- Release APK: 1,774,700 bytes, SHA-256
  `b470d6c9532bef832c646d7ad180cc6f6f49b7b2b0b514901e7fc87aaa3d7d81`.
- Physical device: v4→v5 in-place migration, archived CSV import, archive browsing,
  restore-to-active, and no duplicate re-archival after restore.

All code and documentation changes for Phone Monitor (PRIVATE). Dates use the development
machine's local date. Phase 0 is documentation-only.

## 2026-11-25 — Phase 0: baseline

### Added
- `docs/AUDIT_BASELINE.md` — architecture, feature-to-source map, measured baseline,
  25 findings with IDs, compatibility matrix, limitations, preservation rules.
- `docs/IMPLEMENTATION_PLAN.md` — phases 1–13 with exit criteria, verification protocol,
  risks and document deliverables.
- `docs/PROGRESS.md` — phase tracker and Phase 0 handoff.
- `docs/CHANGELOG.md` — this file.

### Changed
- No production source files.

### Verified
- `:app:assembleRelease` succeeds; APK 1,725,516 bytes.
- `:app:testDebugUnitTest`: 27 tests, 0 failures.
- `:app:lintDebug`: 24 warnings, 0 errors.
- Physical device: cold start 948 ms, PSS ≈ 57 MB, Android 13 (API 33).

## 2026-11-25 — Phase 1: UI/UX overhaul (in verification)

### Added
- Purple/violet Material 3 palette; complete light/dark surface-container roles; Material XML
  and notification fallbacks updated to matching purple values; launcher icon recoloured.
- Optional `dynamic_color` setting (default off) with Settings switch; wallpaper palette applies
  only when enabled on Android 12+.
- Width-class shell (`WindowWidthClass`): NavigationBar on compact, NavigationRail on
  medium/expanded, max content width, two-pane Applications and Reports on expanded.
- Unified first-run setup checklist replacing stacked permission/backup/battery dialogs.
- Single Scaffold-level Snackbar host; Storage/Media/Repair feedback migrated from Toast.
- Chart/Table toggle for battery history with a bucket table alternative.
- Access status dialog with per-item actions (notifications, battery settings, storage guidance).
- Heading semantics for panel/section headers; expandable row state descriptions/action labels.
- Predictive back enabled; battery action now opens public App info first (OEM detail screen is
  not portably startable).

### Changed
- Dynamic color is no longer forced on Android 12+.
- Battery wording aligned to OEM screens: `Optimized (managed)` vs `Unrestricted (Doze exempt)`.

### Tests
- Added `Phase1UiTest` and `ThemeContrastTest`.

### Docs
- `ACCESSIBILITY_REPORT.md`, `ANDROID_COMPATIBILITY.md`, `KNOWN_LIMITATIONS.md`,
  `TEST_RESULTS.md`, screenshot set under `docs/screenshots/phase1/`.

## 2026-11-25 — Phases 2–5 (implementation batch)

### Phase 2 — accessibility
- Copy rows now announce "Copy command"; storage rows announce selected state and select/deselect.
- Dashboard finding rows meet 48dp and use "Open diagnostics" action labels.
- Chart axis/height scale with font scale; battery telemetry provenance note added.
- Accessibility report updated with contrast measurements and pending TalkBack/scale checks.

### Phase 3 — platform
- Predictive back enabled (`enableOnBackInvokedCallback`).
- Compatibility matrix expanded with permission audit, background execution, storage failure
  behavior, and emulator-vs-device labeling.
- Corrected battery optimization navigation to public App info (OEM detail activity not portable)
  and aligned wording to Optimized/Unrestricted.

### Phase 4 — battery
- Documented telemetry provenance, sign convention, unavailable-vs-zero behavior, sampling and
  retention; added performance/battery-overhead report.
- No sampling-rate or session-model change without measurements; limitations documented.

### Phase 5 — diagnostics
- Report detail parses and displays `availability` as source/limitation.
- Added regression test for availability parsing.
- Documented 38 checks, severity/confidence rationale and remaining anomaly work.


## 2026-11-25 — Phases 6–10 (implementation batch)

### Phase 6 — Storage Care
- Added pure `StorageClassifier`; `.nomedia` excluded; Mihon paths flagged; `SAFE` vs `REVIEW`
  safety; deletion warning for uncertain selections; 4 classifier tests.

### Phase 7 — Device Monitor
- Added app PSS/Java/native heap from `Debug.MemoryInfo`, snapshot timestamp and accurate
  system-vs-app memory notes.

### Phase 8 — Security Check
- Application details now include debuggable, backup-allowed, cleartext-traffic and
  granted-sensitive-permission indicators.

### Phase 9 — Reports/Repair
- Report search, severity filters, sort, filtered empty state; JSON export validation;
  export success/failure Snackbar; source/limitation per check.

### Phase 10 — Final audit
- Added FINAL_PERFORMANCE_AUDIT, PRIVACY_SECURITY_AUDIT, RELEASE_READINESS and consolidated
  PHASE_6_TO_10_FINAL_REPORT. No release/publish action taken.

### Verification
- 36 unit tests pass; lint 0 errors/27 warnings; release APK build passes.
- Physical-device/emulator verification remains blocked (phone unavailable).

## 2026-11-25 — Verification/stabilization pass

- Tightened `StorageClassifier`: extension alone is not safe; all candidates require review;
  added uppercase/nested `.nomedia` tests.
- Extracted report filter/sort into `domain/ReportQuery.kt`; added 6 unit tests.
- Added report serialization count/timestamp/availability test; fixed an incorrect test
  assumption about `generatedAtMillis`.
- Added memory formatting/rounding tests.
- Clean sequential release build: 1,758,316 B, SHA-256 `28771ad3…1821`, verified to contain
  Phase 6–10 strings.
- Unit tests 47/47; lint 0 errors/22 warnings.
- Device/emulator verification blocked (no device, no AVDs); release remains not ready.

## 2026-11-25 — Phases 11–13

- Fixed large-font bottom navigation clipping (compact “Diag” label).
- Fixed report summaries to include unavailable checks; fixed wrapped “Unavailable” filter chip.
- Measured cold/warm start, PSS, audit duration, CPU snapshot and wake locks on RMX3511.
- Verified SAF folder scan/`.nomedia` exclusion, TXT/JSON export and independent JSON parsing.
- Final clean release APK: 1,758,316 B, SHA-256 `548ee965…ca74`.
- Added Phase 11/12/13 reports and set release status NOT READY.

## 2026-11-25 — Release-candidate verification V1–V4

- Completed physical screen coverage for Applications, Network, Sensors, MediaProvider,
  Repair Center, Activity Timeline and revisited primary screens.
- Verified storage confirmation/cancellation and a controlled single-file deletion with
  disposable fixtures; `.nomedia` excluded; unrelated files preserved.
- Re-measured startup/memory/wake locks; no FATAL/ANR.
- Final clean APK 1,758,316 B, SHA-256 `a8020a9f…d68a`; installed and smoke-tested.
- Verdict: CONDITIONALLY READY pending TalkBack and migration-test coverage.

## 2026-11-25 — Performance optimization pass

- Skip Room/MediaStore backup discovery after the setup checklist is dismissed.
- Back off notification refresh to 5 s while the screen is off; 60 s history sampling unchanged.
- Profiled startup/memory/CPU/wake locks on RMX3511; measurements too noisy to claim improvement.
- Baseline Profiles identified as the next high-impact optimization (generation blocked by
  signature/data-preservation constraints).
