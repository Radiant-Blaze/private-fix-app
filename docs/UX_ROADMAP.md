# UX & Performance Roadmap

**Goal:** make the app task-first, safer to trust, faster, and accessible without removing capabilities.

**Principles:** no fake boosters, no auto-delete, no Accessibility/Shizuku/root, SAF/MediaStore first, reversible actions, evidence behind disclosure.

## Workstreams

| ID | Workstream | Owner files | Acceptance |
|---|---|---|---|
| W1 | Task-first Home | `features/dashboard/DashboardScreen.kt`; navigation/More screens | One primary “Find removable files” task; diagnostics/reports/advanced tools moved behind Advanced; existing routes/actions preserved |
| W2 | Storage trust & safety | Storage ViewModel/Screen/Repository; new exclusions + MediaStore trash + scheduled scan worker/scheduler | Persistent protected folders; media batches use system trash; scheduled scan only notifies, never deletes |
| W3 | Battery honesty | Battery Lab, `BatteryHealth`, `BatteryInsights`, `BatteryRepository` | Health/time estimates hidden until confidence gate; OEM cycle/capacity surfaced only when reported; no health score fabrication |
| W4 | Contextual permissions | `MainActivity`, setup/permission screens/dialogs | Permission rationale at point of use; one prompt at a time; no tour/checklist/permission stacking |
| W5 | Macrobenchmark | `baselineprofile` benchmark scenarios | Startup + scroll/chart benchmark scenarios compile/run; results documented |
| W6 | Accessibility & golden UI | `AdvancedCharts`, shared a11y components, instrumentation tests | TalkBack chart traversal documented/tested; light/dark/2×/RTL golden matrix with deterministic comparison |

## Ownership rules

- W2 exclusively owns Storage files.
- W4 exclusively owns MainActivity and onboarding/permission dialogs.
- W1 owns Home/navigation/More only.
- W3 owns Battery files only.
- W5 owns benchmark sources only.
- W6 owns charts/shared accessibility and UI test files only.
- Parent owns build files, dependency graph, final integration, release build.

## Order

1. W1/W2/W3/W4 in parallel.
2. W5/W6 in parallel with integration.
3. Parent compiles, resolves overlaps, runs JVM + device suite, rebuilds split APKs.

## Implementation status (2026-11-28)

| ID | Status | Delivered |
|---|---|---|
| W1 | Implemented | Home cleanup-first; `Find removable files`; single `Run health audit`; Diagnostics/Reports in More; Storage-tab Settings restore bug fixed |
| W2 | Implemented | Protected folders; MediaStore trash; scheduled notify-only scan; 12/24-hour clock; tests |
| W3 | Implemented | Confidence gating for health/time estimates; OEM cycle/capacity labels; device evidence |
| W4 | Implemented | Contextual one-at-a-time permissions; tour→checklist ordering; point-of-use rationales |
| W5 | Implemented | Startup/warm/scroll/chart Macrobenchmark scenarios; exact commands |
| W6 | Implemented | Tap-to-select chart details; TalkBack point stepping; 8-cell golden matrix with checked-in PNGs |

Verification: 351 JVM tests; 160/162 device tests (2 order-sensitive timeouts pass isolated); lint 0 errors; startup + scroll/chart Macrobenchmark green on API 37 emulator. Final split APKs rebuilt.
