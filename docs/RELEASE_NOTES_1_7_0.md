# Phone Monitor (PRIVATE) 1.7.0

**Version:** 1.7.0 (versionCode 11)  
**Package:** `com.privatefix.app`  
**SDK:** min 26 / target 36 / compile 37

## Highlights

- **Auto-start after restart** — the optional foreground battery monitor now restarts
  itself after device reboot, quickshot, or an app update when the user had it enabled
  and notifications are still allowed.
- **Respects user choice** — a monitor stopped from its notification or Settings stays
  stopped across restarts; boot broadcasts are gated by the persisted setting.
- **Least privilege** — adds only `RECEIVE_BOOT_COMPLETED`; still no `INTERNET`,
  root, Shizuku, Accessibility Service, Device Admin, `QUERY_ALL_PACKAGES`, or VPN.
- Carries forward all 1.6.0 features: App Insights, Storage Guardian, Battery & Thermal
  Coach, Privacy Watch, and notification reliability fixes.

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

See `docs/TEST_RESULTS.md` for current evidence.
