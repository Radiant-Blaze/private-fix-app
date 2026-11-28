# Decisions

## D1 — No Internet permission

The app is local-only by design. Do not add networking, analytics, crash
reporting, remote config, or ads without an explicit product reversal.

## D2 — SQLCipher at rest

Room is encrypted with SQLCipher. The passphrase is random and wrapped by an
Android Keystore AES-GCM key. Plaintext databases are migrated with
`sqlcipher_export` and verified before swap. Key loss is unrecoverable by design.

## D3 — SAF/MediaStore over all-files

Scoped SAF is the default. All-files access is optional and explicit. Media
batches use system trash on API 30+; documents remain permanent-only.

## D4 — No automatic deletion

Scheduled scans notify only. Every deletion requires review/confirmation.
Protected folders are enforced at every stage.

## D5 — Standard notifications

The battery monitor uses standard BigText/BigText+Progress, not custom
RemoteViews. Live Update promotion is attempted only when platform eligibility
passes; otherwise the same standard body is used.

## D6 — ABI splits + Baseline Profile

Release ships arm64, armv7, and universal APKs. Baseline Profile is embedded and
installed via ProfileInstaller. Macrobenchmark is directional on emulators;
physical device remains the release gate.
