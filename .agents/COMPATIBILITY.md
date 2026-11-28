# Compatibility

- minSdk 26, targetSdk 36, compileSdk 37.
- API 30+: `MediaStore.createTrashRequest`; below that media deletion is
  reported unsupported.
- API 34+: cycle count; API 36+: capacity level; design capacity never public.
- API 36.1+: promoted Live Update eligibility; API 36.0/denied falls back to the
  same standard notification without promotion.
- `specialUse` FGS has no platform timeout callback; a guarded recovery path is
  used and documented.
- `Android/data` and `Android/obb` remain excluded from all-files scans.
- Physical RMX3511 / Android 13 and non-Google OEMs remain evidence gaps.
