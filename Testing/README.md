# Reusable Gallery checks

Keep this folder, the source tests under `app/src/androidTest`, and the fixtures
under `app/src/androidTest/assets`. The installed test helper is intentionally
left on the phone. APKs are local artifacts and are ignored by Git.

## Run again

Open PowerShell in this repository:

```powershell
.\Testing\Run-Checks.ps1 -Check Video
.\Testing\Run-Checks.ps1 -Check Collage
.\Testing\Run-Checks.ps1 -Check All
.\Testing\Run-Checks.ps1 -Check Packaged
```

The script selects the single connected ADB device and reuses exact APK hash
matches already installed. If there is more than one connected device,
pass `-Device` with its exact identifier from `adb devices -l`.

`Video`, `Collage`, and `All` install the matching debug APK and standard test
helper. `Packaged` installs the optimized APK and SDK-only helper and exercises
video crop/filter/export plus Collage Studio in landscape. Installs preserve
app data; the script does not uninstall Gallery or the helper.

Unlock the phone and approve any normal Realme installation prompt. Files has
its own App Lock; unlock it when testing music and additional-video import.
Tests use generated media. Their published Gallery copies are cleaned up;
reusable fixtures and evidence are retained in this folder and the test files.

## Artifacts

The `0.9.59` folder contains matching debug/optimized app APKs and the two test
APK variants. `SHA256SUMS.txt` records their hashes. `fixtures` retains generated
Collage images and video/audio fixtures. `evidence` contains screenshots and
check logs. Each new run writes its log to `logs` with a UTC timestamp.
These artifacts match 0.9.59; rebuild matching artifacts for later app versions.

## Build APKs after cloning

The APK binaries are kept locally, so a fresh GitHub checkout needs to build
them first. Complete the Android SDK/JDK setup in the main README, then run:

```powershell
.\gradlew.bat :app:assembleDebug :app:assembleDebugAndroidTest :app:assembleBenchmark -PtargetDeviceAbi=arm64-v8a
New-Item -ItemType Directory -Path Testing/0.9.59 -Force
Copy-Item app/build/outputs/apk/debug/app-debug.apk Testing/0.9.59/Gallery-0.9.59-debug.apk
Copy-Item app/build/outputs/apk/benchmark/app-benchmark.apk Testing/0.9.59/Gallery-0.9.59-optimized.apk
Copy-Item app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk Testing/0.9.59/Gallery-0.9.59-ui-tests.apk
.\gradlew.bat :app:assembleDebugAndroidTest -PtargetDeviceAbi=arm64-v8a -PvideoEditorReleaseSmoke=true
Copy-Item app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk Testing/0.9.59/Gallery-0.9.59-packaged-tests.apk
```

The saved hashes identify the locally verified artifacts. Rebuilt test APKs
can have different hashes; the runner compares each installed APK with the
local file being used for that run.

The UI tests include intermediate animation frames, quick reversal, all ten
layouts, all four formats, all backdrop colours, both fit modes, photo actions,
the output-size choices, and Gap/Corners updates while a finger is held down.
The video suites cover eight export cases, ten editor interaction cases and
the real Gallery entry/landscape/return flow. Results apply to the clips,
Android version and physical phone exercised, not every possible codec/device.
