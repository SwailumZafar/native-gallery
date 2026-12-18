# Gallery 0.9.68 — Fixed menu targets

The user confirmed on the phone that this replacement no longer stutters, and requested softer visual styling. That refinement and the later rapid-swipe/back-navigation fixes continue in 0.9.69.

The menu layout and icon targets stay fixed. A separate floating layer draws the dots and icons directly in popup coordinates; the panel's background spring cannot move the icon targets. Icon travel uses one continuous 300 ms opening / 220 ms closing curve, without a shared-transition overlay or a transfer at spring settling. Long-menu clipping and menu-item hit targets are retained.

Swipe review keeps 0.9.67's two-button bottom row, header Undo, and shared photo/video trash shortcut with preview and restore support.

Validation is in progress. The earlier live report is recorded in 0.9.67; its passing tests did not establish that the original pause was fixed. The updated device check samples the full icon approach for pauses, reversals and late position changes.

The phone's screenrecord command rejected file output and produced no frames through its stream output. Diagnostic attempts are retained in ignored temporary storage. Phone screenshots and native frame-timing checks are used for verification instead.

```powershell
.\Testing\Build-Local.ps1 -Mode Debug
.\Testing\Run-Checks.ps1 -Check Review -Version 0.9.68 -Device '<current-device>' -AdbPort 5038
.\Testing\Build-Local.ps1 -Mode Optimized
.\Testing\Check-ReviewNative.ps1 -Version 0.9.68 -Device '<current-device>' -AdbPort 5038
```
