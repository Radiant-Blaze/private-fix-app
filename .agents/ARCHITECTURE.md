# Architecture

## Modules

- `:app` — application, Compose UI, features, data, domain, services.
- `:baselineprofile` — Baseline Profile and Macrobenchmark instrumentation.

## Layers

- `data/models` — immutable domain models.
- `data/local` — Room entities, DAO, SQLCipher database/key handling.
- `data/repositories` — DataStore settings, history, battery, storage, backups.
- `domain` — pure logic: diagnostics, storage classification, battery insights.
- `core` — utilities, notifications, storage scanner/scheduler, session tracker.
- `features/*` — screen + ViewModel slices.
- `ui` — theme, shared components, navigation shell.

## State

- ViewModels expose `StateFlow` UI state.
- Screens collect lifecycle-aware state; large derived collections are remembered
  or moved to the ViewModel.
- DataStore is the settings source; Room is the history source.
- SQLCipher wraps Room with a Keystore-protected passphrase.

## Destinations

Primary: Home, Storage, Battery, More. Diagnostics, System Health, Reports,
Legacy History, Timeline, Device Monitor, Security, Applications, Network,
Sensors, MediaProvider, Repair Center, Permissions, and Settings remain
addressable secondary routes.

## Safety boundaries

- SAF tree or optional all-files scan; protected folders are filtered at scan,
  publish, selection, dry-run, trash, and delete.
- Media batches use `MediaStore.createTrashRequest` on API 30+.
- Scheduled scan is WorkManager + notification only; no delete path.
- No network stack is present.
