# Gallery 0.9.67 — Menu continuity and Swipe review trash

Superseded during live review: despite the initial automated checks passing, the user still saw the menu icons pause before reaching their slots. The optimized build was stopped. Version 0.9.68 replaces the shared-transition drawing pipeline and checks the full approach to the target, rather than just the settled position.

- Kebab-menu icons keep one overlay owner through opening, spring settling and closing. This removes the rendering-layer handoff at the end of the animation.
- Swipe review's bottom action row contains only Keep and Trash. Undo is in the header; the swipe-instruction row and extra footer are removed.
- The header trash shortcut opens the same recently deleted photo/video list used by the gallery. It supports opening items, selection, restoration and the existing permanent-delete confirmation. Back returns to the same review session.
- Marked photos remain reversible until the existing Android trash flow confirms them. They can be reviewed from the trash header or from the completed-review screen. The real trash list refreshes while Swipe review is visible.

Validation:

- Debug build and all 348 unit tests passed.
- All ten phone checks passed: initial menu fade, label/divider alignment, reversing an exit, icon flight through spring settling, long-menu clipping, review swipes/Undo/confirmation, album selection, intermediate swipe frames, shared photo/video trash/restoration/session return, and the empty-trash state.
- Native Photos-menu open/close cycles were exercised on the debug app; their frame timing is retained separately from the optimized checks.
- Lint passed with no errors using the compatible 8.13 tooling (112 warnings and three hints). The tooling version is pinned because the prior parser crashes on the newer installed SDK's `37.0` metadata. The app still targets Android API 36.
- The optimized build and final native checks are in progress.

Tests, APKs and generated fixture evidence are retained for future testing. Review tests use generated fixtures rather than personal media. The native check only navigates and collects timing; it does not restore or delete personal media.

```powershell
.\Testing\Build-Local.ps1 -Mode Debug
.\Testing\Run-Checks.ps1 -Check Review -Version 0.9.67 -Device '<current-device>' -AdbPort 5038
.\Testing\Build-Local.ps1 -Mode Optimized
.\Testing\Check-ReviewNative.ps1 -Version 0.9.67 -Device '<current-device>' -AdbPort 5038
```
