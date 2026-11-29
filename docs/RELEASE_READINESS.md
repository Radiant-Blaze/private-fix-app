# Release Readiness

**Status (2026-11-29): READY WITH WARNINGS.** Code, build, JVM, emulator instrumentation, lint, and release gates pass. Physical RMX3511 and manual TalkBack/system-dialog gates remain.

## Artifact

| Field | Value |
|---|---|
| Version | 1.6.0 (10) |
| SDK | minSdk 26 / targetSdk 36 / compileSdk 37 |
| APK | `dist/v1.6.0/PrivateFixApp-1.6.0-arm64-release.apk` (primary); `-universal-` fallback |
| Size | arm64 4,689,333 bytes; universal 10,366,223; armv7 3,636,023 |
| SHA-256 | arm64 `f2f0c9727dbedf4735e175879bda17ca7847fa7be33270b1ff2f58750ff9fcf0`; universal `a60746f08a73f8501fe573b7a0909e6a92ba0486f9c3683d9b2e8982417a576e` |
| Signing | Release keystore configured via private `keystore.properties` |
| Build | R8 + resource shrink + lint-vital passed |

## Gates

| Gate | Result |
|---|---|
| JVM | 477 passed, 0 failed |
| Instrumentation | 163 passed, 0 failed (API 37 emulator) |
| Lint | 0 errors, 78 warnings, 5 hints |
| Debug/release assemble | Passed |
| Device isolation | Debug uses `.qa`; release install/data preserved |
| Android TV box | App and QA packages removed; not used for testing |

## Backlog disposition

The original 108-row ledger is preserved. Campaign features are tracked in
`docs/CAMPAIGN_V1_6_REPORT.md`; physical/manual gates remain.

## Remaining release blockers

- Physical Realme RMX3511 / Android 13 run.
- Manual TalkBack traversal and audible chart interaction.
- Positive system trash/restore dialogs and real SAF grant/release.
- API/OEM matrix beyond API 37 emulator; promoted-ongoing chip evidence on API 36.1.
- Large-library Storage evidence (97).
- Dependency scanner and specialUse timeout remain blocked.

## Decision

Ready for user review with warnings. Do not publish to a store or present physical
RMX3511 behavior as verified until those gates are completed. The APK is signed and
ready for local installation.
