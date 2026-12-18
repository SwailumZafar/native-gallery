# Gallery 0.9.65 — Subtle refresh, swipe review and portrait backgrounds

Implementation:

- Refresh artwork is 38 dp instead of 64 dp. There is no circular backplate, shadow or label pill. The indicator fades in place inside a clipped strip below safe drawing insets. Rocket lift finishes inside that strip; elastic motion is smaller and more damped. Sync spin's arrowhead follows the actual arc endpoint and tangent.
- Menu → Swipe review offers all photos or an album, optional individual selection, fitted full-image review, left to mark for trash, right to keep, Undo, and a final trash review. Photos can be restored individually before submitting the existing gallery trash flow. Burst frames are reviewed separately. A library reload does not wipe the session while loading, and an external removal cannot classify the wrong next photo.
- Edit photo → Portrait uses Google's bundled selfie segmentation model on the device. White, blue, red, light gray and cream backgrounds work with the existing adjustment, crop, undo/redo and Save copy pipeline. Portrait framing presets include 35 × 45 mm, 2 × 2 in and 33 × 48 mm aspect ratios. The original remains unchanged.
- The matte is refined against the source image's edges with a bounded-resolution guided filter. Background changes crossfade; adjustment sliders retain their direct preview updates. Passport and ID framing keeps its proportions when a crop corner is dragged, and the selected format remains highlighted after custom framing.
- Review cards expose the next photo continuously as they leave. Short held swipes spring back; fast flicks can commit. Background photo analysis yields while review/editing is active in the foreground, and resumes when appropriate after leaving or backgrounding the tool. The review surface sets its own dark/light content colors.
- Magic Eraser was researched, rather than added as an unrelated feature. The existing OpenCV dependency can support local inpainting for small-object cleanup; more complex reconstruction would require an additional generative model.

References:

- [Swipewipe interaction and review flow](https://swipewipe.com/features/swipe-to-clean)
- [Slidebox's gesture-based photo organization](https://slidebox.co/)
- [Google ML Kit selfie segmentation](https://developers.google.com/ml-kit/vision/selfie-segmentation/android)
- [OpenCV inpainting](https://docs.opencv.org/4.5.5/d7/d8b/group__photo__inpaint.html)

The portrait fixture is Google's public MediaPipe sample, included only in the test helper. Its source is recorded beside the test asset. Device tests use fixture photos and test-created exports; no personal photos are deleted during verification.

Repeat after building:

```powershell
.\Testing\Build-Local.ps1 -Mode Debug
.\Testing\Run-Checks.ps1 -Check PhotoTools -Version 0.9.65 -Device '<current-device>' -AdbPort 5038
.\Testing\Run-Checks.ps1 -Check Motion -Version 0.9.65 -Device '<current-device>' -AdbPort 5038
```

Validation:

- Debug and optimized builds passed. The final source passed 348 unit tests.
- Device checks passed: 30 photo-tools/editor checks and 36 gallery motion regressions. These runs preceded the last refresh-clock continuity adjustment; its device verification continues in 0.9.66.
- The first optimized build passed the SDK-only launch/aperture/Albums/warm-return check. Its native portrait flow exported a 798 × 1024 JPEG with the selected blue background and 35:45 framing. Swipe review was checked on the generated fixture, including left, Undo and right gestures.
- Both generated portrait fixture rows were removed from the phone after verification. The source fixture, exported example, test helpers and versioned APKs are retained in the workspace. No personal photo was deleted.
- The final optimized 0.9.65 APK was built after the quota stop, but was superseded by 0.9.66 before installation.

Saved device results and generated fixture screenshots are beside this file. Earlier test files and versioned artifacts are retained.
