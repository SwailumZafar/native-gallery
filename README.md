# Photo Lane

Photo Lane is a privacy-focused Android photo and video gallery built with
Kotlin and Jetpack Compose. It reads the device library through MediaStore and
keeps its core organization, search, editing, and vault flows on the device.

> Photo Lane 0.9.90 is a pre-release build. A candidate Play identity and reproducible
> release configuration are in place. Confirm ownership of the final application
> ID, then complete physical-device, accessibility, and large-library testing
> before public launch.

## Current capabilities

- Date-grouped photo and video timeline with configurable grid density
- **Keep or Trash** with All, Photos, and Videos filters. Review items individually with reversible choices and a video seek bar, or move an explicit selection to Recently deleted after confirmation.
- Settings with current preferences and replayable album and viewer motion previews
- Local video poster recovery for missing metadata, with background preparation while the gallery is idle
- Magic Eraser with brush repairs and an optional 28 MB MI-GAN download from Hugging Face for on-device processing
- Albums, favorites, hidden albums, unified search, selection, sharing, and trash flows
- Saved smart albums with media-type, date, folder/name, and favorite filters
- Optional offline People scanning with round face thumbnails, saved names, and person photo collections; conservative matching rejects ambiguous bridges, weak detections, and outdated photo revisions
- Photo viewing, video playback with brightness/volume indicators across from the gesture hand, metadata, and basic photo editing
- Offline video editing with a compact animated workspace, thumbnail trimming, split/join/reorder, crop/rotate/flip, adjustments and filters, speed, music, voiceover, timed text, tracked privacy regions, frame capture, and cancellable MP4 export up to 2160p; originals are preserved
- PIN/biometric-gated locked media stored with Android Keystore-backed AES-GCM
- Vault PIN/password/pattern access, escalating lockouts, recovery, and a curated decoy view
- On-device document photo discovery with grouped sections, category shortcuts, live scan progress, and text search
- Private copies in the Share flow, with multi-photo review, metadata removal, face pixelation, text/manual covers, and retries for failed copies
- Useful screenshots with a photo grid, on-device text search, categories, pinned/done states, and upcoming follow-ups
- Moments with preloaded photo crossfades, return to the same scroll position, editable collections, covers, notes, and content-based memory suggestions
- Places with readable names, offline nearby-city labels, photo GPS coverage counts, and editable manual place tags with album cover cards, album search, pinchable grids, and separate photo preview/selection
- Unified search across filenames, dates, cached recognized text, named People, and saved Places; searching does not start another scan
- Burst review with cached, on-demand suggestions based on detail and lighting, while keeping the final main-photo choice manual
- Collage Studio with 10 animated layouts, 4 aspect ratios, up to 9 photos, fit/fill, frame swapping, replacement, colours, and export sizes
- Duplicate-candidate and large-file cleanup views
- Light, dark, and system themes plus playback and motion preferences
- Responsive phone, landscape, tablet, and separating-hinge foldable layouts
- Optional Android media-management access for fewer system confirmations on supported devices

Offline nearby-city labels use [GeoNames](https://www.geonames.org/) city data under
[CC BY 4.0](https://creativecommons.org/licenses/by/4.0/). See the bundled
`app/src/main/assets/places/NOTICE.txt` for the source and transformation details.

Hidden albums are an organization feature, not an encrypted security boundary.
Use Locked media for sensitive files.

## Stack

- Kotlin 2 and Jetpack Compose
- Android Gradle Plugin 8.7
- MediaStore and Media3
- ML Kit bundled, on-device text recognition
- OpenCV YuNet face detection and SFace recognition, with bundled offline models
- Android Keystore
- JUnit

## Build and verify

Requirements:

- JDK 17
- Android SDK with API 36 installed

From PowerShell:

```powershell
.\gradlew.bat :app:assembleDebug
.\gradlew.bat :app:testDebugUnitTest
.\gradlew.bat :app:lintDebug
```

The debug APK is generated at
`app/build/outputs/apk/debug/app-debug.apk`.

For on-device performance testing and everyday local use, build the optimized,
locally signed variant with `.\gradlew.bat :app:assembleBenchmark`. Its APK is
`app/build/outputs/apk/benchmark/app-benchmark.apk`; it updates the existing local
installation in place. Run instrumentation against the debug variant first.
For an ARM64 phone, add `-PtargetDeviceAbi=arm64-v8a` to produce a smaller device
package. Omit this property when a universal package is needed.

Use `.\gradlew.bat :app:installBenchmark -PtargetDeviceAbi=arm64-v8a` to build,
install and precompile on an ARM64 phone. With multiple devices, set
`ANDROID_SERIAL` first. Both `installBenchmark` and `installRelease` run the
Photo Lane compilation step after successful local installs. For an existing APK,
use `.\scripts\install-optimized-apk.ps1 -Device <serial> -ApkPath <path>`.

The APK also bundles an [Android Baseline Profile](https://developer.android.com/topic/performance/baselineprofiles/overview)
for startup and album navigation. For installs outside these tools, Android
controls when to compile the profiled code. Opening an APK directly on the
phone does not run the full ADB compilation step.

## Release build

The candidate Play application ID is `com.swailumzafar.nativegallery`. Confirm
that exact identity before the first Play upload; after an application ID is
published it cannot be casually changed. Release builds are minified and
resource-shrunk. They remain unsigned when signing variables are absent, so
local and CI release checks do not require access to secrets.

To sign with the Play upload key, set these environment variables outside the
repository:

```powershell
$env:NATIVE_GALLERY_UPLOAD_KEYSTORE = "C:\secure\native-gallery-upload.jks"
$env:NATIVE_GALLERY_UPLOAD_STORE_PASSWORD = "<store password>"
$env:NATIVE_GALLERY_UPLOAD_KEY_ALIAS = "<key alias>"
$env:NATIVE_GALLERY_UPLOAD_KEY_PASSWORD = "<key password>"
.\gradlew.bat :app:bundleRelease
```

Never commit a keystore, passwords, generated signing properties, APKs, or
Android App Bundles. The release bundle is generated at
`app/build/outputs/bundle/release/app-release.aab`.

## Project structure

```text
app/src/main/java/com/example/nativegallery/
+-- data/        MediaStore, settings, editor, OCR, and vault repositories
+-- model/       Gallery media models
+-- ui/          Compose screens, navigation, and view models
+-- MainActivity.kt
```

The internal Kotlin namespace remains unchanged in 0.9.0 to avoid a risky
package-only migration; it does not affect the Play application ID. Installing
this application ID creates a different Android app/data sandbox from earlier
`com.example.nativegallery` builds, so their settings and encrypted vault do not
migrate automatically. Restore any wanted locked media before switching IDs.

## Release documentation

- [Privacy policy](docs/PRIVACY_POLICY.md)
- [Play Data safety draft](docs/PLAY_DATA_SAFETY.md)
- [Release checklist](docs/RELEASE_CHECKLIST.md)

## License

No public license has been selected yet. All rights are reserved until a
license file is added.
