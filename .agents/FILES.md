# Files

| Path | Purpose |
|---|---|
| `app/src/main/java/com/privatefix/app/MainActivity.kt` | Activity, permission prompts, shell host |
| `app/src/main/java/com/privatefix/app/ui/` | Theme, navigation, shared components |
| `app/src/main/java/com/privatefix/app/features/` | Screen + ViewModel slices |
| `app/src/main/java/com/privatefix/app/data/` | Room, DataStore, repositories, backup |
| `app/src/main/java/com/privatefix/app/domain/` | Pure classification/diagnostics logic |
| `app/src/main/java/com/privatefix/app/core/` | Notifications, storage scanner, audit worker, utilities |
| `app/src/main/res/layout/` | Widget/resource layouts (notification uses standard styles) |
| `app/src/test/` | JVM tests |
| `app/src/androidTest/` | Instrumentation, Compose, golden, migration tests |
| `baselineprofile/` | Baseline Profile generator + Macrobenchmark |
| `docs/` | Canonical product/design/security/test docs |
| `dist/` | Local release APKs (gitignored) |
