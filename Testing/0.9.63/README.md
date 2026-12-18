# Gallery 0.9.63 — Medium layout and entry regressions

Verified on 6 December 2026 on the connected Realme RMX3852 running Android 16. The optimized build is installed on the phone.

Changes:

- Album covers share a spring-driven position and size transition across all six layouts. The cover physically resizes instead of replacing the grid with a crossfade.
- Medium Living Flow uses a centered aperture without the small-tile page-height stretch. Opening and closing preserve the actual cover coordinates and corner radius. The transition watchdog respects the device's animation-duration setting.
- Document Photos no longer combines animated grid-item placement with the gallery's lookahead entry. Category content crossfades smoothly; scan updates can arrive during entry.
- Hidden Albums uses capitalized “Hidden” labels, a steady row background, native switch motion and crossfading status text in fixed-height space.
- The navigation bar follows consumed scroll pixels rather than estimated row heights. Direction thresholds and a critically damped reveal prevent repeated direction flips and overshoot.

Validation:

- 337 unit tests passed, including Medium geometry and navigation direction changes across variable-height rows.
- 23 physical-device tests passed. They include actual intermediate cover widths, every layout transition, document entry with asynchronous results inside SharedTransitionLayout, stable hidden-row pixels, both text frames during the toggle fade, and opening/closing endpoint pixels.
- Real-library checks passed in both debug and optimized builds. Document Photos repeatedly opened with 240 cached results, switched to Menus, and returned without replacing or crashing the app process. The optimized check also scrolled Albums in both directions and opened/closed All photos with Medium selected.
- Medium opening and closing were inspected in native phone captures, including slow motion. The original animation scale was restored to 1.0. Private captures remain in ignored `tmp/`; only generated fixture screenshots are included here.
- Optimized intro, Medium All photos entry, background/warm return and close passed. Intro: 149 presented frames, p95 interval 17.61 ms, maximum 45.02 ms.
- Benchmark lint passed with 0 errors, 21 warnings and 3 informational findings.

Repeat from the repository root:

```powershell
.\Testing\Run-Checks.ps1 -Check Refinements -Version 0.9.63 -Device '<current-device>' -AdbPort 5038
.\Testing\Run-Checks.ps1 -Check Launch -Version 0.9.63 -InspectAlbum 'All photos' -InspectTitle 'All photos' -NoCapture -Device '<current-device>' -AdbPort 5038
.\Testing\Check-GalleryEntry.ps1 -Version 0.9.63 -Device '<current-device>' -AdbPort 5038
```

The first command installs the matching debug app and UI helper. The second restores the optimized app and SDK-only helper. The third checks the real library with Medium selected and leaves Albums visible; it preserves hidden-album preferences and media. The SDK-only launch helper is the unchanged 0.9.62 binary, retained here for 0.9.63 verification; it validates the installed app version through the `expectedVersion` argument and uses Android APIs without target Kotlin linkage.

APKs, test sources, fixture evidence, checksums and logs have been kept for future testing. APKs remain local and ignored by Git. No new commit or push was made for this regression pass.
