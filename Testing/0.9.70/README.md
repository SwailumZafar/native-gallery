# Gallery 0.9.70

Swipe review opens Review choices after the last card or from the checklist in the header. Kept and Marked have separate grids. Tap a photo to inspect it, swipe between photos in that group, or change the decision. The Move to trash button sends only the marked group to Gallery's confirmation dialog. Gallery trash remains available separately.

The Basic layout uses a centered cover during Living Flow. The shared menu renders labels and icons in the same layer throughout the popup animation. The magenta and cyan squares in the menu test images measure icon and label positions.

## Checks

- 351 unit tests passed, including Basic geometry at multiple cover sizes and positions.
- 15 device tests passed, including completion, switching groups, preview paging, reclassification, rapid swipes, Back, shared trash, album transitions and simultaneous menu motion.
- The debug phone check opened both groups, inspected a marked photo, canceled the actual confirmation and undid the test choices. It also verified edge navigation, Gallery trash preview return and Basic cover bounds before opening and after closing.
- The installed optimized build passed the same native checks and the launch, aperture, Albums and warm return test. Lint reported 113 warnings and three hints with no errors. One warning suggests using a lambda for the animated tab offset.

The test images show public samples and generated markers. APKs stay local. Run the native check with a fresh review session and at least three photos in the library. The script leaves the final trash confirmation unapproved.

```powershell
.\Testing\Build-Local.ps1 -Mode Debug
.\Testing\Run-Checks.ps1 -Check Review -Version 0.9.70 -Device '<device>'
.\Testing\Build-Local.ps1 -Mode Optimized
.\Testing\Build-Local.ps1 -Mode LaunchHelper
.\Testing\Run-Checks.ps1 -Check Launch -Version 0.9.70 -Device '<device>' -NoCapture
.\Testing\Check-ReviewNative.ps1 -Version 0.9.70 -Device '<device>' -AdbPort 5037
```
