# Gallery 0.9.71

Swipe review shows a photo cover and progress for each album. The picker has one counted review button. The play icon resumes a paused queue in the current album, and the checklist opens its results. Sessions stay in memory while the review ViewModel is alive. Starting a new review only replaces the active album's choices.

Kept and Marked share a choice of one through six columns. The preview uses Gallery's photo bounds animation and speed preference, with vertical drag dismissal and horizontal paging. A press on the navigation bar animates the touched item while the shell remains fixed. The sliding selection follows both direct bar drags and page swipes.

The 352 unit tests and 19 focused device tests passed. The focused run includes tab isolation, hover, long press, group layout changes, preview opening and closing, drag dismissal, rapid swipes and Back navigation. The generated sample screens use the public portrait fixture. Earlier failed test runs are retained in the log directory.

```powershell
.\Testing\Build-Local.ps1 -Mode Debug
.\Testing\Run-Checks.ps1 -Check Review -Version 0.9.71 -Device '<device>' -AdbPort 5038
.\Testing\Build-Local.ps1 -Mode Optimized
.\Testing\Build-Local.ps1 -Mode LaunchHelper
.\Testing\Run-Checks.ps1 -Check Launch -Version 0.9.71 -Device '<device>' -AdbPort 5038 -NoCapture
.\Testing\Check-ReviewNative.ps1 -Version 0.9.71 -Device '<device>' -AdbPort 5038
```

The native check expects a fresh session with at least three photos. It cancels Gallery's actual trash prompt and undoes the two test choices. APKs are retained locally.
