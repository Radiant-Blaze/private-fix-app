# Testing

## JVM

```bat
gradlew.bat :app:testDebugUnitTest --no-daemon
```

## Lint

```bat
gradlew.bat :app:lintDebug --no-daemon
```

## Device / instrumentation

```bat
gradlew.bat :app:connectedDebugAndroidTest --no-daemon
```

Restrict to one serial when more than one device is connected:

```bat
set ANDROID_SERIAL=emulator-5554
gradlew.bat :app:connectedDebugAndroidTest --no-daemon
```

## Golden charts

Regenerate (first run / intentional visual change):

```bash
adb shell am instrument -w \
  -e class com.privatefix.app.ui.components.ChartGoldenMatrixTest \
  -e golden.regenerate true \
  com.privatefix.app.qa.test/androidx.test.runner.AndroidJUnitRunner
adb pull /sdcard/Android/data/com.privatefix.app.qa/files/goldens \
  app/src/androidTest/assets/goldens
```

Then rerun without `golden.regenerate`.

## Macrobenchmark

```bat
gradlew.bat :app:assembleBenchmark
adb install -r app\build\outputs\apk\benchmark\app-x86_64-benchmark.apk
gradlew.bat :baselineprofile:connectedAndroidTest --no-daemon ^
  -Pandroid.testInstrumentationRunnerArguments.class=com.privatefix.app.baselineprofile.StartupBenchmark ^
  -Pandroid.testInstrumentationRunnerArguments.androidx.benchmark.suppressErrors=EMULATOR
```

Physical-device results are required for release claims. Emulator results are
directional only.

## Known flake policy

Two notification/threshold tests are order-sensitive in a shared process and
pass in isolation. Prefer Test Orchestrator or sharding before treating a
full-suite timeout as a product regression.
