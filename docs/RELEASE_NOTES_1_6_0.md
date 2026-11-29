# Phone Monitor (PRIVATE) 1.6.0

**Version:** 1.6.0 (versionCode 10)  
**Package:** `com.privatefix.app`  
**SDK:** min 26 / target 36 / compile 37

## Highlights

- **App Insights** — optional Usage Access for per-app storage, cache, Wi-Fi/mobile
  counters, last used, foreground time, standby bucket and unused-app review.
  Launcher-visible apps only; shared UIDs are aggregated and labelled; missing
  values stay missing.
- **Storage Guardian** — perceptual near-duplicate review, corrupt-media checks,
  verified SAF archive to an SD card or chosen folder, Photo Picker quick clean,
  and new-since-scan differences. Source deletion is a separate confirmed action
  after destination verification.
- **Battery & Thermal Coach** — charging-habit observations, optional 80% reminder,
  monitor-only thermal timeline, and explicit correlation caveats.
- **Privacy Watch** — local app-change review (version, installer, signer,
  permissions, special access), folder-bounded EXIF GPS audit, verified GPS-free
  copies with rollback journal, and a local maintenance digest.
- **Platform polish** — Storage Scan Quick Settings tile, Storage Scan launcher
  shortcut, English locale configuration, new screens using the shared console
  design system.
- **Notification reliability** — the battery monitor now refreshes immediately on
  power/battery broadcasts instead of waiting for its polling loop.

## Permissions and access

- No `INTERNET`, root, Shizuku, Accessibility Service, Device Admin,
  `QUERY_ALL_PACKAGES`, or VPN permission.
- Optional `PACKAGE_USAGE_STATS` special access, granted only in Android Settings.
- SAF tree access remains user-selected; all-files access remains optional.
- Photo Picker and system-mediated MediaStore delete/trash consent are used instead
  of `READ_MEDIA_IMAGES` / `READ_MEDIA_VIDEO`.

## Known limits

- Physical Realme RMX3511 / Android 13 validation is still required for SAF,
  Photo Picker, thermal, and OEM freeze behavior.
- Full localization/translations are not delivered; the app remains English-only.
- Realme/ColorOS App Quick Freeze can disable the app package in the background;
  Android exposes no app API to override it. See the Permission center guidance.
- Per-app standby buckets are public only for this app; other app buckets are
  labelled unavailable.
- HEIC/TIFF GPS metadata is audited but may be unsupported for rewriting.

## Verification

See `docs/TEST_RESULTS.md` and the campaign report. Release assets are not
published by this campaign until user approval.
