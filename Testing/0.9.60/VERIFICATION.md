# Gallery 0.9.60: resume previews and launch motion

The retained-thumbnail regression first failed on the unchanged 0.9.59 app:
a loaded green bitmap became fully transparent after its provider revision changed.
The 0.9.60 implementation preserves the last resolved pixels and completed reveal
for that URI, and keys a new-source reveal to its actual animation instance.

Photo posters now decode the oriented original used by the detail pass. Versioned,
revision-specific cache identities bypass earlier OEM preview crops. Album return
submits two current Albums frames before taking its hero source; changing the cover
invalidates an older captured source.

Fresh launcher starts assemble the bold Photo Lane wordmark from four directions
in the icon's five colors, then open six iris blades into Albums. The assembly takes
920 ms and the iris 680 ms, with the actual Gallery readiness gate between them.
Warm Recents returns keep the browsing page and do not replay the intro. Disabled
system animations skip travel and the iris. No media decoding is used for the intro.

## Repeatable checks

```powershell
.\Testing\Run-Checks.ps1 -Check Resume -Device 'PHONE_IP:PORT'
.\Testing\Run-Checks.ps1 -Check Launch -Device 'PHONE_IP:PORT'
```

The resume workflow uses a generated green photo, backgrounds the actual task for
12 seconds, inserts a generated blue photo, returns to the same activity, checks
both visible thumbnails and the updated cover on album return. It restores the
saved browsing location and removes only its published fixture photos. Independent
tests exercise metadata changes without remounting the image, stable tall-photo
framing, aperture output, retained detail, deferred loading and cache performance.

App/test APKs and generated intro evidence remain in this directory. The helper
stays installed. Full phone captures remain in ignored local `tmp` and the app's
`externalFiles/launch-verification` directory because they can show personal media.
Green in the generated aperture images stands in for the revealed Gallery.
The optimized APK uses the existing local signing key and preserves application data.

## Results

- Debug and optimized arm64 APKs built successfully. 321 unit tests passed.
- Optimized lint: zero errors, 18 warnings (the existing baseline).
- Realme RMX3852, Android 15: 26 distinct device cases passed across the full
  pass and targeted reruns. The two remaining cases were rerun after correcting
  test assumptions about decode-edge interpolation and retained activity/search
  state. No app source changes were needed for those harness corrections.
- The retained-task workflow passed with the same Activity resumed, both green
  and newly inserted blue photos visible, no intro replay, and the updated blue
  album cover after return. `resume-ui-passed.txt` records the final result.
- `baseline-preview-failure.txt` is an intentional 0.9.59 failure, retained to
  document the reproduced transparent-image bug. The geometry/rerun log retains
  the successful crop check and the earlier search-placeholder harness failure.

- Optimized live launch, aperture, Albums, Download opening, warm album return and
  dismissal passed. The SDK-only runner recorded 259 window frames with an
  instrumented frame-duration p95 of 26.65 ms. `optimized-launch-passed.txt` records
  the result. Captures include screenshot overhead.
- The third Download thumbnail was pixel-identical across all seven captured
  visible frames (mean absolute RGB difference 0 against the settled crop).
  Actual opening and return sequences were inspected; personal captures stay local.
- Installed app: 0.9.60 (code 63), optimized/non-debuggable. Its on-device APK hash
  matches `Gallery-0.9.60-optimized.apk` in `SHA256SUMS.txt`. Original media and app
  settings were preserved, and the reusable test helper remains installed.
