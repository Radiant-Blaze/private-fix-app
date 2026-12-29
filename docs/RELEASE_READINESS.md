# Release Readiness

**Status (2026-12-29): READY WITH WARNINGS.** Code, build, JVM, and release gates pass. Physical RMX3511, emulator instrumentation rerun, and manual TalkBack/system-dialog gates remain.

## Artifact

| Field | Value |
|---|---|
| Version | 1.7.0 (11) |
| SDK | minSdk 26 / targetSdk 36 / compileSdk 37 |
| APK | `dist/v1.7.0/PrivateFixApp-1.7.0-arm64-release.apk` (primary); `-universal-` fallback |
| Size | arm64 4,689,465 bytes; universal 10,366,355; armv7 3,636,155 |
| SHA-256 | arm64 `417f08189f09b9f2707c8cad00c776a5a32b4fbad89ba5c26ce59a5b08bcdb7a`; universal `162ff16281ec43ea4378ee1d1940d2dd0a79965203cea8bcc1c20dbf785e2ff0` |
| Signing | Release keystore configured via private `keystore.properties` |
| Build | R8 + resource shrink + lint-vital passed |

## Gates

| Gate | Result |
|---|---|
| JVM | 480 passed, 0 failed (v1.6.0 run: 477; v1.7.0 adds 3 boot-policy tests) |
| Instrumentation | Last full run: 163 passed (v1.6.0, API 37 emulator); v1.7.0 not rerun |
| Lint | 0 errors (v1.7.0 `lintDebug`; 87 total warnings/hints) |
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
