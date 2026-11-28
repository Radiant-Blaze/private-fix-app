# Third-Party Licenses

The MIT License in the repository root covers only source code authored by the
Radiant-Blaze project. The following components remain under their own licenses.

| Component | License | Upstream |
|---|---|---|
| AndroidX / Jetpack Compose / Material 3 / Room / DataStore / WorkManager / Paging / ProfileInstaller / AndroidX Test / Espresso / UiAutomator | Apache License 2.0 | https://developer.android.com/jetpack/androidx |
| Kotlin standard library / compiler | Apache License 2.0 | https://kotlinlang.org/ |
| Gradle / Gradle wrapper | Apache License 2.0 | https://gradle.org/ |
| SQLCipher for Android (`net.zetetic:sqlcipher-android`) | Zetetic SQLCipher license (not MIT) | https://www.zetetic.net/sqlcipher/license/ |
| JUnit 4 | Eclipse Public License 1.0 | https://junit.org/junit4/ |
| org.json | See upstream distribution | https://github.com/stleary/JSON-java |
| Android SDK / platform resources / Material icons | Android SDK terms; icons Apache 2.0 | https://developer.android.com/studio/terms |

## Notes

- SQLCipher ships native libraries and raises the universal APK size. Its
  license is separate from this project's MIT license.
- Dependencies are resolved from Google Maven and Maven Central; consult each
  artifact's POM for the authoritative license at the pinned version.
- No third-party music, artwork, stock photography, or bundled custom fonts are
  included.

If you redistribute this project, preserve this file, `CREDITS.md`, and the
upstream license notices required by each dependency.
