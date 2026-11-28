# Release Readiness

**Status (2026-11-28): NOT READY.** Code, build, JVM, device, and lint gates pass on the API 37 emulator. Physical-device and manual system-dialog/TalkBack gates remain.

## Artifact

| Field | Value |
|---|---|
| Version | 1.1.0 (5) |
| SDK | minSdk 26 / targetSdk 36 / compileSdk 37 |
| APK | `dist/PrivateFixApp-1.1.0-arm64-release.apk` (primary); `-universal-` fallback |
| Size | arm64 8,116,146 bytes; universal 24,044,132; armv7 6,354,264 |
| SHA-256 | arm64 `b08141ec2fbda07d935c0498a94e138d8ad4d0f57b2c0871dbab0097203c2b6e`; universal `b17b0faf35e4e293c4056727deb632ae178608d707c6e6f70ffdd1e384883198` |
| Signing | Release keystore configured via private `keystore.properties` |
| Build | R8 + resource shrink + lint-vital passed |

## Gates

| Gate | Result |
|---|---|
| JVM | 315 passed, 0 failed |
| Instrumentation | 142 passed, 0 failed (API 37 emulator) |
| Lint | 0 errors, 71 warnings, 5 hints |
| Debug/release assemble | Passed |
| Device isolation | Debug uses `.qa`; release install/data preserved |
| Android TV box | App and QA packages removed; not used for testing |

## Backlog disposition

98 COMPLETE · 8 PARTIAL · 2 BLOCKED of 108 retained.

## Remaining release blockers

- Physical Realme RMX3511 / Android 13 run.
- Manual TalkBack traversal and audible chart interaction.
- Positive system trash/restore dialogs and real SAF grant/release.
- API/OEM matrix beyond API 37 emulator; promoted-ongoing chip evidence on API 36.1.
- Large-library Storage evidence (97).
- Dependency scanner and specialUse timeout remain blocked.
- Full-suite order-sensitive notification/threshold tests; isolation passes.

## Decision

Do not publish as final until the physical/manual gates are completed. The current APK is suitable for local testing.
