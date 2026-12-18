# Gallery 0.9.66 — Refresh motion follow-up

The refresh artwork keeps each style's identity and the compact 38 dp size. There are no shared circular backplates. The existing clipped indicator strip remains below the camera cutout.

- Pulling, release, pending work and completion now share their visible rotation/wave pose. The rocket remains visible after its lift, with animated exhaust. The lamp gradually lights, the wave settles its fill level, the balloon expands into confetti, and the drop contracts into its spinner. Dots and the elastic lines ease into their repeating motion.
- Completion crossfades the artwork into a drawn checkmark. Failure also fades in instead of replacing the artwork in one frame. Status labels crossfade in a fixed space.
- The selected settings preview repeats the whole pull → refresh → checkmark → fade-out sequence, with a pause before replaying.
- A new device check samples every style at release, during pending work, and during completion. It checks visible motion and intermediate frames, in addition to the existing real-gesture, completion, size and camera-clearance checks.

Validation:

- Final debug build passed, with 348 unit tests and no failures or skipped tests.
- All seven refresh/search device checks passed on the Realme phone. Coverage includes real gestures for all ten styles, pending-work and failure handling, visible animation, intermediate release/completion frames, repeating-clock boundaries, compact size and camera clearance.
- Saved evidence includes 200 artwork/motion frames and 30 real-gesture frames. In the installed optimized app, the selected Sunrise preview kept moving through a 12.9-second capture (five distinct frames in its first half and six in its second). The helper returned to Albums and left the selected style unchanged.
- The optimized build passed and was installed on the phone. Its SDK-only launch, aperture, Albums navigation and warm-return checks passed. The exact APK hashes are in SHA256SUMS.txt.
- Android lint reported no errors, with 21 warnings and three informational findings.
- The first cold test-window run had launch failures; the full suite passed after Gallery was visibly opened, and passed again after the loop corrections. The earlier failure log is retained for diagnosis.

Earlier test files and versioned APKs are retained. Native captures contain only the preview artwork; full screenshots stay in ignored local temporary storage.

```powershell
.\Testing\Build-Local.ps1 -Mode Debug
.\Testing\Run-Checks.ps1 -Check Refresh -Version 0.9.66 -Device '<current-device>' -AdbPort 5038
.\Testing\Build-Local.ps1 -Mode Optimized
.\Testing\Check-RefreshPreview.ps1 -Version 0.9.66 -Device '<current-device>' -AdbPort 5038
```
