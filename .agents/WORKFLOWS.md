# Workflows

## CI

`.github/workflows/ci.yml` runs for pushes, pull requests, and manual dispatch:

1. Validate Gradle wrapper.
2. Install JDK 21 and Android SDK 37/build-tools 36.
3. `testDebugUnitTest`.
4. `lintDebug`.
5. `assembleDebug`.
6. Upload reports.

Dependency Review runs on pull requests and fails new high/critical
vulnerabilities.

## Dependabot

- Gradle weekly, Monday 09:00 Asia/Karachi.
- GitHub Actions weekly, Monday 09:00 Asia/Karachi.
- Minor/patch grouped; majors separate.
- Cooldowns: 30d major, 7d minor, 3d patch (Dependabot default for Actions).

## Local release

```bat
gradlew.bat :app:verifyApkSize
```

Produces ABI splits under `app/build/outputs/apk/release/`:

- `app-arm64-v8a-release.apk` — primary phone build.
- `app-armeabi-v7a-release.apk`.
- `app-universal-release.apk` — fallback.

Signing uses private `keystore.properties` and `keystore/`; both are gitignored.

## Repository settings (manual)

Enable in GitHub Settings:

- Dependabot alerts and security updates.
- Secret scanning + push protection.
- CodeQL default setup.
- Auto-merge if desired.
- Branch protection requiring `Verify / Android` and
  `Verify / Dependency review` on `main`.
