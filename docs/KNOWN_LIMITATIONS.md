# Known Limitations

## Verification

- Final tests run on an API 37 emulator only (`sdk_gphone64_x86_64`). No physical Realme RMX3511 / Android 13 run.
- No API 26–36 device matrix or non-Google OEM device.
- Manual TalkBack traversal and audible chart exploration are pending.
- Positive system trash/restore dialogs and a real SAF grant/release are pending.
- Golden-image screenshot comparison is not installed; screenshots are inspected manually.

## Platform

- `specialUse` foreground service never receives `Service.onTimeout`. The app uses an elapsed-time guard and a shared stop/recovery path; end-to-end platform timeout (backlog 120) is blocked.
- Android 16 promoted-ongoing is API 36.1+ only. API 36.0 and denied/ineligible cases fall back to the custom notification card.
- Cycle count is API 34+; capacity level is API 36+; design capacity is not public. OEM-reported values are labelled, never inferred.
- All-files access cannot cover `Android/data` or `Android/obb` reliably.
- System trash availability is controlled by the provider/Android; recovery is not guaranteed.
- Agressive OEM task killers/Doze can delay WorkManager audits.

## Architecture

- Archive filters are applied in `PagingData`, not SQL; highly selective filters may walk several pages.
- Storage candidate windowing is UI-level virtualization over a scan capped at 20,000 files, not a persisted PagingSource.
- SQLCipher raises the universal APK to ~24 MB (native ABIs). Key loss makes the DB unrecoverable by design.
- Post-integration Perfetto re-trace and large-library device evidence are pending.

## Backlog

- **PARTIAL (8):** 5, 6, 71, 78, 80, 82, 97, 125.
- **BLOCKED (2):** 104 dependency scanner, 120 specialUse timeout.
