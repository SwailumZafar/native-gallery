# Gallery 0.9.62 — refinements verified on 6 December 2026

Based on the previously delivered update, committed as `f541c1c`.

This build removes Document Photos' thumbnail menus and the duplicate Albums layout button. The remaining layout selector keeps a steady color, all six album layouts crossfade, and the Photos filter has one moving indicator. Video badges sit flush with the preview's lower-left corner. Hidden Albums uses lazy rows, stable status text and clearer instructions. The previous dark aperture is restored; the detailed light aperture remains, with smooth acceleration at both ends.

Living Flow reads current source-card coordinates, including ancestor press transforms, and the actual cover radius. Exiting layout content cannot overwrite the target layout's source captures.

CVs/résumés and job posts have separate categories. Filename hints and OCR evidence identify these gallery images; relevant screenshots share the same OCR pass. PDF and Word files are outside this requested scope.

Validation:

- 334 unit tests passed.
- 21 focused physical-device tests passed on Realme RMX3852 / Android 15, including all layout changes, an intermediate filter-indicator position, stable hidden-album toggles, clean document previews, and opening/closing pixel alignment inside an offset root.
- Optimized launch, All photos album entry, background/warm return and close passed. Intro: 158 frames, p95 post interval 16.636407 ms, maximum 25.651979 ms.
- Benchmark lint completed with 0 errors and 21 warnings.

The endpoint pixel check holds the animation clock and waits for two real frame commits before reading the compositor. The cache-only test injects a permit so the retained Gallery cannot pause its fixture; separate tests verify production interaction gating. Evidence contains generated test content and device chrome, with no personal photos.

Repeat the focused checks from the repository root:

```powershell
.\Testing\Run-Checks.ps1 -Check Refinements -Version 0.9.62 -Device '<current-device>' -AdbPort 5038
.\Testing\Run-Checks.ps1 -Check Launch -Version 0.9.62 -InspectAlbum 'All photos' -NoCapture -Device '<current-device>' -AdbPort 5038
```

The first command installs the matching debug app and UI helper; the second restores the optimized app and SDK-only helper. Test sources, fixture evidence, APKs and helper remain available for future testing. APKs stay local and are ignored by Git.
