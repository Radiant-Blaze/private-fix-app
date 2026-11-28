# Security & Privacy

**Scope:** final app, targetSdk 36, minSdk 26. Local-only maintenance app.

## Guarantees

- No `INTERNET` permission, analytics, ads, tracking, remote servers, accounts, or upload.
- No Accessibility Service, Device Administrator, or VPN permission.
- Permissions are requested only when the relevant feature is opened: notifications, battery optimization, folder/all-files access.
- All history, reports, settings, and backups stay on-device unless the user explicitly exports.
- Deletion is never automatic. Permanent deletion requires review and a separate confirmation; dry-run and system-trash paths are offered where available.

## Data at rest

- Room database uses SQLCipher with a random 256-bit passphrase.
- The passphrase is wrapped by an Android Keystore AES-256-GCM key; only IV + ciphertext are stored in `noBackupFilesDir`.
- Existing plaintext databases are migrated with `sqlcipher_export`, verified (`integrity_check`, table count, `user_version`), then swapped. Failure keeps the plaintext DB and retries next launch.
- Encrypted backups use PBKDF2 + AES-GCM + HMAC. Backup passphrases are not stored.
- Key loss (factory reset, Keystore invalidation) makes the encrypted DB unrecoverable by design; restore from a user backup or reset app data.

## Storage access

- Default scope is a user-selected SAF tree.
- All-files access is optional and explicit; `Android/data` and `Android/obb` remain excluded.
- The app never recurses directory deletion; only selected files are removed.
- System trash availability is controlled by Android; the app does not claim guaranteed undo.

## Redaction & exports

- Report exports redact MAC/IPv4 addresses, SSIDs, serials, and 15-digit IMEIs when redaction is selected.
- Export previews are bounded; raw data remains local.
- Backup restore detects duplicates/conflicts and skips rather than overwriting silently.

## Residual risks

- OEM battery/thermal APIs vary; unavailable values are shown as unavailable, never fabricated.
- `specialUse` foreground service has no platform timeout callback; the service implements its own recovery/stop path and documents the platform limit.
- No dependency vulnerability scanner is installed (backlog 104 blocked).
- Physical-device verification is limited; final test evidence is API 37 emulator only.
