param(
    [ValidateSet('Video','Collage','All','Packaged','Resume','Launch','Intro','Interaction','Refinements','Motion','PhotoTools','Refresh','Review')][string]$Check = 'All',
    [string]$Version,
    [string]$InspectAlbum,
    [string]$InspectTitle,
    [switch]$NoCapture,
    [string]$Device,
    [int]$AdbPort = 5037,
    [string]$AdbPath = (Join-Path $env:LOCALAPPDATA 'Android\Sdk\platform-tools\adb.exe')
)
$ErrorActionPreference = 'Stop'
$version = if ($Version) { $Version } elseif ($Check -eq 'Refresh') { '0.9.73' } elseif ($Check -in @('Review','PhotoTools')) { '0.9.72' } elseif ($Check -eq 'Motion') { '0.9.64' } elseif ($Check -eq 'Refinements') { '0.9.62' } elseif ($Check -in @('Intro','Launch','Interaction')) { '0.9.61' } elseif ($Check -eq 'Resume') { '0.9.60' } else { '0.9.59' }
$artifacts = Join-Path $PSScriptRoot $version
if (-not (Test-Path -LiteralPath $AdbPath)) { throw "ADB was not found: $AdbPath" }
if (-not $Device) {
    $connected = @(& $AdbPath -P $AdbPort devices -l | ForEach-Object {
        if ($_ -match '^(.+?)\s+device(?:\s|$)') { $Matches[1].Trim() }
    })
    if ($connected.Count -ne 1) { throw 'Connect one unlocked phone, or pass -Device using its exact ADB identifier.' }
    $Device = $connected[0]
}
$packaged = $Check -in @('Packaged','Launch')
$appName = if ($packaged) { "Gallery-$version-optimized.apk" } else { "Gallery-$version-debug.apk" }
$helperName = switch ($Check) {
    'Packaged' { "Gallery-$version-packaged-tests.apk" }
    'Launch' { "Gallery-$version-launch-tests.apk" }
    default { "Gallery-$version-ui-tests.apk" }
}
$app = Join-Path $artifacts $appName
$helper = Join-Path $artifacts $helperName
foreach ($file in @($app,$helper)) { if (-not (Test-Path -LiteralPath $file)) { throw "Missing saved test artifact: $file" } }
function Install-MatchingApk([string]$file, [string]$package) {
    $expected = (Get-FileHash -LiteralPath $file -Algorithm SHA256).Hash
    $installed = @(& $AdbPath -P $AdbPort -s $Device shell pm path $package 2>&1) | Where-Object { "$_" -match '^package:' } | Select-Object -First 1
    if ($installed) {
        $remote = "$installed" -replace '^package:', ''
        $actual = "$(& $AdbPath -P $AdbPort -s $Device shell sha256sum $remote)".Split(' ')[0]
        if ($actual -eq $expected) { Write-Host "Already installed: $([IO.Path]::GetFileName($file))"; return }
    }
    & $AdbPath -P $AdbPort -s $Device install -r -t $file
    if ($LASTEXITCODE -ne 0) { throw "Installation failed: $file" }
}
Install-MatchingApk $app 'com.swailumzafar.nativegallery'
Install-MatchingApk $helper 'com.swailumzafar.nativegallery.test'
if ($Check -in @('Refinements', 'Motion', 'PhotoTools', 'Refresh', 'Review')) {
    # Keep a retained MainActivity's background scan policy out of isolated fixture tests.
    & $AdbPath -P $AdbPort -s $Device shell am force-stop 'com.swailumzafar.nativegallery'
}
& $AdbPath -P $AdbPort -s $Device shell cmd statusbar collapse
& $AdbPath -P $AdbPort -s $Device shell input keyevent KEYCODE_WAKEUP
$logDirectory = Join-Path $PSScriptRoot 'logs'
New-Item -ItemType Directory -Path $logDirectory -Force | Out-Null
$log = Join-Path $logDirectory ("$Check-" + [DateTime]::UtcNow.ToString('yyyyMMddTHHmmssZ') + '.txt')
if ($Check -eq 'Launch') {
    $arguments = @('-P',"$AdbPort",'-s',$Device,'shell','am','instrument','-w','-e','expectedVersion',$version)
    if($NoCapture) { $arguments += @('-e','capture','false') }
    if ($InspectAlbum) { $arguments += @('-e','inspectAlbum',("'" + $InspectAlbum.Replace("'", "'\''") + "'")) }
    if ($InspectTitle) { $arguments += @('-e','inspectTitle',("'" + $InspectTitle.Replace("'", "'\''") + "'")) }
    $arguments += 'com.swailumzafar.nativegallery.test/com.example.nativegallery.ui.GalleryLaunchReleaseInstrumentation'
    & $AdbPath @arguments 2>&1 | Tee-Object -FilePath $log
} elseif ($packaged) {
    & $AdbPath -P $AdbPort -s $Device shell am instrument -w -e expectedVersion $version -e collage true 'com.swailumzafar.nativegallery.test/com.example.nativegallery.ui.VideoEditorReleaseInstrumentation' 2>&1 | Tee-Object -FilePath $log
} else {
    $video = 'com.example.nativegallery.data.VideoEditorExportDeviceTest,com.example.nativegallery.ui.VideoEditorUiDeviceTest,com.example.nativegallery.ui.VideoEditorEntryDeviceTest'
    $collage = 'com.example.nativegallery.ui.CollageMotionDeviceTest'
    $resume = 'com.example.nativegallery.ui.GalleryResumePreviewDeviceTest,com.example.nativegallery.ui.PhotoPreviewGeometryDeviceTest,com.example.nativegallery.ui.PhotoLaneIntroDeviceTest,com.example.nativegallery.ui.GalleryResumeUiDeviceTest,com.example.nativegallery.ui.LiveMediaArrivalTest,com.example.nativegallery.ui.GalleryResumeRevisionTest,com.example.nativegallery.ui.GalleryArrivalDeviceTest,com.example.nativegallery.ui.AlbumRowActivationTest,com.example.nativegallery.ui.GalleryImagePerformanceTest,com.example.nativegallery.ui.PeopleTransitionSourceTest'
    $intro = 'com.example.nativegallery.ui.PhotoLaneIntroDeviceTest,com.example.nativegallery.ui.PhotoLaneIntroSurfaceDeviceTest'
    $interaction = "com.example.nativegallery.ui.LockedMediaSourceDeviceTest,com.example.nativegallery.data.PhotoAnalysisSchedulingTest,$intro,com.example.nativegallery.ui.GalleryImagePerformanceTest,com.example.nativegallery.ui.GalleryResumeRevisionTest"
    $refinements = "$intro,com.example.nativegallery.ui.PremiumDropdownMenuDeviceTest,com.example.nativegallery.ui.PhotoFilterBarTest,com.example.nativegallery.ui.GalleryRefinementDeviceTest,com.example.nativegallery.ui.GalleryRegressionDeviceTest,com.example.nativegallery.data.DocumentCategoryCorrectionDeviceTest,com.example.nativegallery.ui.UsefulFeaturesUiTest#documentChipsSwitchToFilteredCategoriesWithoutTraversingOtherSections,com.example.nativegallery.ui.UsefulFeaturesUiTest#documentCardsHaveCleanPreviewsWithoutOverflowMenus,com.example.nativegallery.data.PhotoAnalysisSchedulingTest,com.example.nativegallery.data.PhotoAnalysisPerformanceTest#coldAndCachedScanning"
    $motion = "$refinements,com.example.nativegallery.ui.RefreshAndSearchDeviceTest,com.example.nativegallery.ui.UsefulFeaturesUiTest#screenshotGridShowsUnscannedCapturesAndPreservesScrollAfterDetails,com.example.nativegallery.ui.GallerySettingsSheetTest"
    $photoTools = 'com.example.nativegallery.ui.PhotoReviewAndPortraitDeviceTest,com.example.nativegallery.ui.RefreshAndSearchDeviceTest,com.example.nativegallery.data.PhotoEditorRenderingTest,com.example.nativegallery.ui.PhotoEditorUiTest'
    $review = 'com.example.nativegallery.ui.PremiumDropdownMenuDeviceTest,com.example.nativegallery.ui.GalleryRefinementDeviceTest#openingAndClosingEndpointsStayOnTheDrawnCoverInsideAnOffsetRoot,com.example.nativegallery.ui.GalleryRefinementDeviceTest#everyAlbumLayoutHasAnIntermediateTransitionAndOnlyOneLayoutControl,com.example.nativegallery.ui.PhotoReviewAndPortraitDeviceTest#completedReviewOpensBothGroupsAndOnlySubmitsRevisedMarks,com.example.nativegallery.ui.PhotoReviewAndPortraitDeviceTest#actualSwipesUndoAndTrashReviewNeverDeleteUntilConfirmation,com.example.nativegallery.ui.PhotoReviewAndPortraitDeviceTest#albumAndIndividualPhotoSelectionScopeTheReview,com.example.nativegallery.ui.PhotoReviewAndPortraitDeviceTest#cancelledSwipesSpringBackAndCommittedSwipesHaveAnIntermediateFrame,com.example.nativegallery.ui.PhotoReviewAndPortraitDeviceTest#sharedTrashShowsConfirmedPhotosAndVideosRestoresAndPreservesTheReview,com.example.nativegallery.ui.PhotoReviewAndPortraitDeviceTest#rapidShortFlicksKeepAndTrashWithoutWaitingForThePreviousExit,com.example.nativegallery.ui.PhotoReviewAndPortraitDeviceTest#systemBackClosesTheViewerThenTrashThenPausesTheDeckWithoutLosingProgress,com.example.nativegallery.ui.GalleryPolishTest#recentlyDeletedEmptyStateRendersAndLauncherScalesCleanly'
    if ([version]$version -lt [version]'0.9.70') {
        $review = $review.Replace('com.example.nativegallery.ui.PhotoReviewAndPortraitDeviceTest#completedReviewOpensBothGroupsAndOnlySubmitsRevisedMarks,','')
    }
    if ($Check -eq 'Review' -and [version]$version -ge [version]'0.9.71') {
        $review += ',com.example.nativegallery.ui.PhotoReviewAndPortraitDeviceTest#reviewLayoutChangesBothGroupsAndPreviewReturnsToCurrentTile,com.example.nativegallery.ui.UsefulFeaturesUiTest#pressingOneTabLeavesItsNeighborsAndTheBarFixed,com.example.nativegallery.ui.UsefulFeaturesUiTest#navigationIconColorsPreviewTheHoveredTabBeforeRelease,com.example.nativegallery.ui.UsefulFeaturesUiTest#albumsHoldOpensLockedShortcutOnceAndDraggingStillSelectsTabs'
    }
    if ($Check -eq 'Review' -and [version]$version -ge [version]'0.9.72') {
        $review += ',com.example.nativegallery.ui.UsefulFeaturesUiTest#navigationStretchesAlongTheFingerAndReturnsToRest'
    }
    if ($Check -eq 'PhotoTools' -and [version]$version -ge [version]'0.9.72') {
        $model = Join-Path (Split-Path $PSScriptRoot -Parent) 'tmp/migan_pipeline_v2.onnx'
        if (Test-Path -LiteralPath $model) {
            if ((Get-FileHash -LiteralPath $model).Hash -ne '6f1f3530a1a2324b19752018ce756088b07973cda8d7d890034ace5c8a48c40b') {
                throw 'Unexpected MI-GAN model checksum.'
            }
            & $AdbPath -P $AdbPort -s $Device push $model '/sdcard/Android/data/com.swailumzafar.nativegallery/files/migan_pipeline_v2.onnx'
            if ($LASTEXITCODE -ne 0) { throw 'Unable to stage the optional test model.' }
            $photoTools += ',com.example.nativegallery.ui.RepairModelDeviceTest'
        } else { Write-Host 'Optional MI-GAN fixture absent. Skipping the AI-only device check.' }
    }
    $classes = switch ($Check) { 'Video' { $video } 'Collage' { $collage } 'All' { "$video,$collage" } 'Resume' { $resume } 'Intro' { $intro } 'Interaction' { $interaction } 'Refinements' { $refinements } 'Motion' { $motion } 'PhotoTools' { $photoTools } 'Refresh' { 'com.example.nativegallery.ui.RefreshAndSearchDeviceTest' } 'Review' { $review } }
    if ($Check -eq 'Refresh' -and [version]$version -ge [version]'0.9.73') {
        $classes += ',com.example.nativegallery.ui.GalleryRefinementDeviceTest#springStartsImmediatelyAtThePartiallyVisibleBottomCover,com.example.nativegallery.ui.GalleryRefinementDeviceTest#openingAndClosingEndpointsStayOnTheDrawnCoverInsideAnOffsetRoot,com.example.nativegallery.ui.UsefulFeaturesUiTest#navigationStretchesAlongTheFingerAndReturnsToRest'
    }
    & $AdbPath -P $AdbPort -s $Device shell am instrument -w -r -e class $classes 'com.swailumzafar.nativegallery.test/androidx.test.runner.AndroidJUnitRunner' 2>&1 | Tee-Object -FilePath $log
}
$text = Get-Content -LiteralPath $log -Raw
if ($LASTEXITCODE -ne 0 -or $text -match 'FAILURES!!!|INSTRUMENTATION_FAILED|AssertionError|Process crashed|INSTRUMENTATION_RESULT: shortMsg=') { throw "Check failed; inspect $log" }
if ($Check -eq 'Packaged' -and ($text -notmatch 'OK \(optimized crop/filter/export\)' -or $text -notmatch 'OK \(optimized Collage Studio')) { throw "Packaged checks did not both report success; inspect $log" }
if ($Check -eq 'Launch' -and $text -notmatch 'OK \(Gallery launch/aperture/Albums/warm return\)') { throw "Launch checks did not report success; inspect $log" }
if (-not $packaged -and $text -notmatch 'OK \(\d+ tests?\)') { throw "JUnit checks did not report success; inspect $log" }
Write-Host "Passed. Log: $log"
Write-Host 'Test files and the installed helper have been kept.'
