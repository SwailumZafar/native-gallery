# Menu, aperture and Document Photos checks — 6 December 2026

This patch is based on `4eabc27`. It keeps version 0.9.61/code 64, so these artifacts use a dated folder rather than replacing previous saved builds.

Verified on the Realme RMX3852 (Android 15):

- 333 JVM tests passed.
- 13 focused device tests passed: popup intermediate frames, even divider spacing, bottom anchors, interrupted close/reopen, both aperture themes and orientations, transparent final reveal, independent intro rendering, reduced motion, category filtering, correction UI and persistence, and foreground analysis scheduling.
- The generated-photo OCR/cache test passed for a 24-photo fixture: document cold scan 4129 ms, cached scan 4 ms. These are fixture measurements, not a full-library estimate.
- Live Photos and Albums menus have aligned labels and even divider spacing. Video duration badges appear at the lower-left. Document card actions are accessible in the real library.
- The optimized build was installed and its cold-launch/aperture/Albums check passed: 145 intro frames, p95 frame-post interval 18.48849 ms, maximum 33.512187 ms. This run did not include a warm return.
- Six repeated Photos-menu open/close cycles completed in the optimized app. Overall rendering p95 was 21 ms, versus 24 ms in the earlier build; this is a short interaction sample rather than a general performance guarantee.

The `evidence` images contain generated backgrounds only. Personal-library screenshots remain in ignored `tmp`, outside this evidence folder.

Build from the repository root with Android Studio's JBR as `JAVA_HOME`:

```powershell
.\gradlew.bat :app:assembleDebug :app:assembleDebugAndroidTest :app:testDebugUnitTest :app:assembleBenchmark '-PtargetDeviceAbi=arm64-v8a' '-Pkotlin.compiler.execution.strategy=in-process' --no-daemon --offline --console=plain --max-workers=1
```

Use the matching debug APK and UI-test APK for AndroidJUnitRunner checks. Use the optimized APK and SDK-only launch-test APK for launch checks. Install with `adb install -r -t` to preserve app data. The launch helper uses only Android/Java APIs and is retained from the existing 0.9.61 launch checks.

The focused tests are `PremiumDropdownMenuDeviceTest`, `PhotoLaneIntroDeviceTest`, `PhotoLaneIntroSurfaceDeviceTest`, `DocumentCategoryCorrectionDeviceTest`, `PhotoAnalysisSchedulingTest`, and the two document tests in `UsefulFeaturesUiTest`. `PhotoAnalysisPerformanceTest#coldAndCachedScanning` checks real on-device OCR and cache reuse.

Test sources, APKs, helper, generated evidence and logs are retained for future checks.
