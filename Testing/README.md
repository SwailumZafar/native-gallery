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
.\Testing\Run-Checks.ps1 -Check Resume -Device 'PHONE_IP:PORT'
.\Testing\Run-Checks.ps1 -Check Launch -Device 'PHONE_IP:PORT'
.\Testing\Run-Checks.ps1 -Check Intro -Device 'PHONE_IP:PORT'
.\Testing\Run-Checks.ps1 -Check Interaction -Device 'PHONE_IP:PORT'
.\Testing\Run-Checks.ps1 -Check Review -Version 0.9.69 -Device 'PHONE_IP:PORT' -AdbPort 5038
```

The script selects the single connected ADB device and reuses exact APK hash
matches already installed. If there is more than one connected device,
pass `-Device` with its exact identifier from `adb devices -l`.
If another development tool owns a separate ADB server, pass its port explicitly,
for example `-AdbPort 5038 -Device '30e49129'`. The script does not stop that server.

`Video`, `Collage`, and `All` install the matching debug APK and standard test
helper. `Packaged` installs the optimized APK and SDK-only helper and exercises
video crop/filter/export plus Collage Studio in landscape. Installs preserve
app data; the script does not uninstall Gallery or the helper.

`Intro` uses 0.9.61 and includes a deliberate main-thread stall while the intro
continues rendering on its own surface. `Launch` now uses the 0.9.61 optimized
app and SDK-only helper to measure the intro's actual presentation intervals.
`Interaction` adds vault source hiding/restoration, resume quiet-window scheduling,
retained thumbnail quality and provider-reconciliation checks (19 device cases).
The 0.9.60 artifacts are retained; pass `-Version 0.9.60` to repeat that version.

`Review` defaults to 0.9.69 and runs the shared menu, fast swipe, trash and Back
navigation checks against the saved debug build. The version folder records
350 passing unit tests, 12 passing device checks and the optimized phone checks.
`Check-ReviewNative.ps1` additionally checks real edge gestures without changing
personal media. APKs for this version are retained locally and remain ignored by Git.

`Resume` uses the saved 0.9.60 debug app and helper. It checks retained image
visibility through metadata changes, consistent tall-photo crops, the iris frames,
a real task background/foreground cycle with a new generated photo, the updated
album cover on return, and existing thumbnail performance checks. `Launch` uses
the selected optimized app with the SDK-only launch helper. It saves actual
display frames and measures intro surface presentation intervals. For a read-only inspection
of an existing album, add `-InspectAlbum 'Album name' -InspectTitle 'filename.jpg'`.
Existing Video/Collage checks retain their 0.9.59 defaults; `-Version` overrides it.
Actual phone captures stay local because album covers can contain personal media.
Use `-NoCapture` with `Launch` to measure intro pacing without screenshot or
mid-animation accessibility-inspector overhead.

To rebuild the launch helper after the standard helper has been saved, run
`./gradlew.bat :app:assembleDebugAndroidTest -PgalleryLaunchSmoke=true -PtargetDeviceAbi=arm64-v8a`
and save its APK as `Testing/0.9.61/Gallery-0.9.61-launch-tests.apk`.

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
