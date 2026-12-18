# Gallery 0.9.69 — Responsive review and Back navigation

- Keep/trash decisions publish the next card immediately. Up to two noninteractive outgoing cards finish their 140 ms flight independently; new swipes and button taps do not wait for the previous flight. Two upcoming images are prepared. A returning short swipe can be interrupted by the next drag.
- Short fast flicks use the same thresholds in both directions. The last card remains visible until its outgoing animation finishes.
- Back from the deck returns to the picker and preserves the session, with Resume review. Back from the trash page returns to the review. Swipe review's handler is disabled while the full viewer owns Back, and the gallery handler yields while the review owns it.
- The fixed-target menu animation confirmed in 0.9.68 is retained. Its background spring, shadow, icon scale, text movement and fades are gentler.
- The shared photo/video trash shortcut and the clean Keep/Trash bottom action row are retained.

Validation completed so far:

- 350 unit tests passed, with no failures or skips.
- All 12 device checks passed: five shared menu checks, six review/gesture/trash checks, and the empty trash screen check. The menu check samples successive icon positions and verifies continued movement toward the final row without a pause or layer handoff.
- The native phone check passed using actual edge gestures: trash preview to Trash, Trash to Swipe review, deck to picker with Resume review, and picker back to Menu. No personal media was changed.
- Generated menu fixture frames and debug frame timings are retained. The popup sample contained 40 frames, with a 14.75 ms p95 and 93.08 ms maximum; no sampled frame exceeded 100 ms. This short sample does not establish smoothness for every interaction.

- The optimized build passed and is installed on the phone. Lint reported zero errors, 112 warnings and three hints.
- Optimized launch, aperture, Albums and warm return checks passed. The launch sample recorded 153 frames, an 18.81 ms p95 frame gap and a 30.74 ms maximum gap.
- The native menu and edge-gesture checks also passed on the installed optimized build, including trash preview return and preserving the deck session in the picker.

Test artifacts and earlier builds are retained. Menu fixture screenshots deliberately use magenta blocks to track icon positions; these are test markers, not application icons. No personal media was changed.

```powershell
.\Testing\Build-Local.ps1 -Mode Debug
.\Testing\Run-Checks.ps1 -Check Review -Version 0.9.69 -Device '<current-device>' -AdbPort 5038
.\Testing\Build-Local.ps1 -Mode Optimized
.\Testing\Check-ReviewNative.ps1 -Version 0.9.69 -Device '<current-device>' -AdbPort 5038
```
