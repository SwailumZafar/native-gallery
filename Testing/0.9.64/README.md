# Gallery 0.9.64 — Search, screenshots and refresh motion

Verified on 7 December 2026. The optimized build is installed on the phone.

Changes:

- Useful Screenshots now has a continuous two-column grid, dates on cards, consistent card heights, Pinned / Codes & links / Follow-ups collections, and an animated All / Useful / Completed selector. Filtering and grouping run off the UI thread.
- Photos and Albums share a stable search field with room for the first glyph, a fixed 48 dp clear-button slot, spring focus and clear animations, and smooth dismissal. Empty results keep the Photos header height. Rapid dismissal cancels pending focus work.
- Three-dot menus use a spring popover, consistent icon alignment and one divider between every row. Dots unfold into the menu icons in an overlay so row and surface clipping cannot cut off their flight. Opening and closing both retain intermediate animation frames.
- Settings → Motion → Refresh animation offers Sync spin (default), Rocket launch, Wave fill, Pendant lamp, Sunrise, Balloon pop, Bouncing dots, Elastic header, Goo drop and Arrow flip. Each choice has an animated preview and is saved immediately.
- Refresh completion follows the real media refresh, including pending refresh work and the refresh mutex. Success is shown only after the work succeeds; a failure never displays “Updated”.
- This build also includes the retained 0.9.63 Medium-layout, album entry, Document Photos, hidden-album and scrolling-navigation fixes.

Validation on the connected Realme RMX3852 / Android 16:

- 339 unit tests passed, with no failures, errors or skipped tests.
- All 36 Motion device tests passed. They cover all ten pull/release/completion styles, cancelled short pulls, delayed and failed refresh work, preference persistence, intermediate search dismissal, rapid focus cancellation, screenshot-grid scroll retention, menu icon flight and closing, and the previous animation regressions.
- A separate four-test popover run passed. Generated intermediate frames contain all three flying icons, and the test verifies that their positions change before settling.
- The six search/refresh checks passed again after strengthening the completion capture. All ten completion frames must contain visible checkmark pixels; the test clock is paused so screenshot synchronization cannot consume the whole completion interval.
- Real-library search passed in Photos and Albums in both debug and optimized builds: first character, no results, clearing and dismissal. Accessibility bounds permit one physical pixel for Android rounding; the former 12-pixel clear-target shift fails this check.
- Useful Screenshots was inspected with the actual library. Private real-library captures remain in ignored `tmp/`; saved evidence contains generated fixtures only.
- Both the debug build and optimized arm64 build passed. Benchmark lint passed with zero errors, 21 existing warnings and 3 informational findings.
- The real Photos popover was inspected for consistent separators and alignment. A real pull-to-refresh also reached its visible “Updated” phase.
- Optimized intro, All photos entry, background/warm return and close passed. Intro: 154 presented frames, p95 interval 17.33 ms, maximum 30.58 ms. Screenshots were disabled for this real-library launch check.

Generated evidence includes each style while pulling, syncing and showing its completion checkmark. The earlier `refresh/` samples are retained alongside the final `refresh-verification/` frames.

Repeat from the repository root:

```powershell
.\Testing\Build-Local.ps1 -Mode Debug
.\Testing\Run-Checks.ps1 -Check Motion -Version 0.9.64 -Device '<current-device>' -AdbPort 5038
.\Testing\Check-GallerySearch.ps1 -Version 0.9.64 -Device '<current-device>' -AdbPort 5038
.\Testing\Build-Local.ps1 -Mode Optimized
.\Testing\Run-Checks.ps1 -Check Launch -Version 0.9.64 -InspectAlbum 'All photos' -InspectTitle 'All photos' -NoCapture -Device '<current-device>' -AdbPort 5038
```

The SDK-only launch helper is the unchanged saved 0.9.63 binary, copied under this version's name. It validates `expectedVersion` and uses Android APIs without target Kotlin linkage. The regular Compose test helper must be used with the debug app.

APKs, test sources, fixture evidence and logs are retained for future testing. APKs remain local and ignored by Git. No commit or push was made for this change.
