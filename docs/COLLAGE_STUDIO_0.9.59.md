# Collage Studio 0.9.59

Package `com.swailumzafar.nativegallery`, version code 62. Physical-device
verification uses the RMX3852, Android 15, on December 3, 2026.

## Changes

- Layouts, Style and Photos use a sliding selection indicator and coordinated
  panel fades/slides. Their viewport stays the same size so switching settings
  does not resize the preview.
- The photo picker and workspace animate in both directions. Photo-count
  changes, focus hints, saving state and output-size labels crossfade.
- Layouts and photo swaps morph normalized frame positions; additions/removals
  fade and scale. Aspect changes use one canvas ratio animation, avoiding
  cascaded width/height springs.
- Backdrops, selection outlines, rounded corners and Polaroid framing/captions
  transition together. Fill/Fit changes crossfade the image framing.
- Gap and Corners have separate, full-width thin controls with numeric values,
  larger touch handles and restrained haptic ticks. Geometry follows the finger
  directly while dragging.
- Layout cards, tabs, choices, swatches and action buttons have animated touch
  feedback. Landscape uses preview and controls side by side.

The JPEG renderer still uses the same geometry model and saves a new copy.
Source photos are read-only. Save uses final chosen values, not an intermediate
animation frame.

## Live verification

All 19 distinct video cases were exercised again: eight export-engine cases,
ten editor interaction cases and the actual Gallery entry/landscape/return flow.
They cover trimming, joining/reordering, crop/rotation/flips, speed, filters and
adjustments, text, privacy/tracking, music/voiceover, microphone recording,
quality/resolution, frame capture, cancellation, imports and held-slider pixels.
Two cases were rerun separately after fixing test-clock handling for continuous
playback and allowing time for Realme's Files lock. Both reruns pass. The shared
video slider also passes after the Collage slider plumbing change.

Three Collage device cases cover:

1. Intermediate transition pixels, quick reversal and a stationary preview.
2. Gap geometry and corner pixels changing before the finger releases.
3. All ten layouts, all four formats, all seven backdrops, slider endpoints,
   Fill/Fit, picker editing, replacement, shuffle, removal, output-size choices,
   and a decoded 1600x1200 JPEG with the selected background.

The saved `Testing/Run-Checks.ps1 -Check Collage` runner was exercised against
0.9.59 and passed all three cases. The local unit suite passes all 320 tests.
The optimized build and lint complete successfully (zero errors, 18 warnings).

The saved Packaged runner also passes against the installed non-debuggable
0.9.59 APK. Video crop/Mono/export decodes at 320x320 and 6033ms. Collage Studio
in landscape exports 1600x1200 with all four selected photos, Cream background,
Gap/Corners settings and Fit mode. Original hashes remain unchanged. During
that scripted Collage window, 559 actual window frames were recorded; p95 was
10.342641ms. This measures that interaction window on this phone, not a universal
frame-rate guarantee.

Reviewed phone captures:

- [Layouts](../Testing/evidence/collage-0.9.59/collage-layouts.png)
- [Style and sliders](../Testing/evidence/collage-0.9.59/collage-style.png)
- [Photos and output choices](../Testing/evidence/collage-0.9.59/collage-photos.png)
- [Intermediate transition](../Testing/evidence/collage-0.9.59/collage-style-transition.png)
- [Corners while held](../Testing/evidence/collage-0.9.59/collage-corners-held.png)
- [Decoded sample export](../Testing/evidence/collage-0.9.59/collage-test-export.jpg)

Generated source hashes remain unchanged. The fixture images and test captures
are retained for reuse; published test copies are cleaned from Gallery.

## Reusable testing files

See [Testing/README.md](../Testing/README.md). Matching app/test APKs, fixtures,
logs and evidence are kept under `Testing`. The installed helper is retained.
`Run-Checks.ps1` has separate Video, Collage and Packaged checks; All combines
Video and Collage.

The optimized APK SHA-256 is
`90F06735C8B303524C9CC74F475CC552BB30561392EFE7E3A45E760998DC75B4`.
The runner confirmed the installed APK matches it. All APK hashes are recorded
in [SHA256SUMS.txt](../Testing/0.9.59/SHA256SUMS.txt).

## Limits

Coverage uses generated media and one physical phone. It does not establish
compatibility or perfect frame pacing for every codec, photo count, device,
Android version or storage provider. Controlled-clock checks prove intermediate
animation states; the packaged check records real rendered-frame timing.
