# Photo Lane intro pacing, 0.9.61

The intro now renders on a dedicated, vsync-driven SurfaceView thread. Preparing
Gallery on the main thread cannot stop the lettering. Gallery preparation begins
after the intro's first window frame, and glyph outlines/positions are prepared
once per size instead of measuring and shaping every letter on every frame.

Letter movement uses smoothstep easing and starts just beyond each screen edge.
This removes the earlier long, nearly stationary easing tail. The assembly takes
1,220 ms and the aperture 880 ms: **2,100 ms total, exactly 500 ms longer** than
0.9.60. The readiness gate still prevents revealing an unprepared Gallery.

Fresh launches play the intro; warm Recents returns keep the current page. The
renderer releases its thread with the surface and respects disabled animations.

## Checks

```powershell
.\Testing\Run-Checks.ps1 -Check Intro -Device 'PHONE_IP:PORT'
.\Testing\Run-Checks.ps1 -Check Launch -Device 'PHONE_IP:PORT'
```

- The three intro device checks passed on the Realme RMX3852. They verify the
  wordmark/iris output, continued frame presentation during a deliberate 300 ms
  main-thread stall, and readiness/release with motion disabled.
- Unit checks verify the additional 500 ms, simultaneous four-side arrivals and
  continued movement during the final quarter of letter travel.
- The SDK-only launch helper reads actual intro surface-post intervals from an
  atomic timing record. This measures the independent surface rather than the
  underlying Gallery window's frame durations.

All older fixtures, source tests and saved APKs are retained. APK binaries remain
local and ignored by Git. Personal phone captures stay in ignored `tmp` and the
app's own verification directory.

## Vault and resume changes

The locked grid now hides the current viewer's tile throughout opening, viewing,
interactive dragging and the closing hero, then restores it when viewer ownership
ends. Paging transfers the hidden source to the current photo. A generated-pixel
device check exercises the actual vault grid row without reading private images.

Visible grid flings now participate in the shared image-work scheduler, so new
decodes and large uploads wait for motion to settle. Resuming the UI restarts a
one-second analysis quiet window; touching/scrolling continues to postpone analysis.
The existing refresh-rate preference is reasserted after the window regains focus,
after Recents has restored its surface, while respecting the user's setting.

## Verified results

- 323 unit tests passed; all 19 interaction/device cases passed on the RMX3852.
  `interaction-checks-passed.txt` records the result.
- The authorized private viewer was opened and drag dismissal exercised on-device.
  Vault capture protection was preserved. Its hidden-source pixels were verified
  separately with the synthetic vault row test.
- The earlier debug scrolling probe measured p95 21 ms before backgrounding,
  20 ms after a ten-second return, and 20 ms after a 45-second return. It did not
  reproduce the reported larger slowdown.
- The final optimized build and SDK-only helper completed successfully. Optimized
  lint reports zero errors and 19 warnings. APK hashes are in `SHA256SUMS.txt`.
- The final optimized APK is installed (code 64, non-debuggable), and its on-device
  SHA-256 matches the archived APK. USB verification used the existing ADB server
  on port 5038; it was not restarted or replaced.
- Optimized launch, aperture, Download entry and warm album return passed. Isolated
  intro measurement recorded 232 posted frames, p95 interval 15.73 ms and maximum
  interval 44.15 ms near 186 ms of startup. The pacing run connects the accessibility
  inspector only after motion completes, because enabling it during travel distorts
  the measurement. `isolated-intro-pacing-passed.txt` records the result.
- Optimized scrolling measured p95 12 ms before backgrounding and 13 ms after a
  45-second return. A separate accepted RUNNING_CRITICAL memory callback followed
  by return/scroll measured p95 11 ms. The original MODERATE callback was rejected
  by Android while the process was still foreground and is not counted as a trim
  test. The persistent slowdown was not reproduced in these controlled sequences;
  multi-hour idle and other memory-pressure patterns are outside this check.
