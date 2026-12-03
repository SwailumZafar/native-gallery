param(
    [ValidateSet('Video','Collage','All','Packaged')][string]$Check = 'All',
    [string]$Device,
    [string]$AdbPath = (Join-Path $env:LOCALAPPDATA 'Android\Sdk\platform-tools\adb.exe')
)
$ErrorActionPreference = 'Stop'
$version = '0.9.59'
$artifacts = Join-Path $PSScriptRoot $version
if (-not (Test-Path -LiteralPath $AdbPath)) { throw "ADB was not found: $AdbPath" }
if (-not $Device) {
    $connected = @(& $AdbPath devices -l | ForEach-Object {
        if ($_ -match '^(.+?)\s+device(?:\s|$)') { $Matches[1].Trim() }
    })
    if ($connected.Count -ne 1) { throw 'Connect one unlocked phone, or pass -Device using its exact ADB identifier.' }
    $Device = $connected[0]
}
$packaged = $Check -eq 'Packaged'
$appName = if ($packaged) { "Gallery-$version-optimized.apk" } else { "Gallery-$version-debug.apk" }
$helperName = if ($packaged) { "Gallery-$version-packaged-tests.apk" } else { "Gallery-$version-ui-tests.apk" }
$app = Join-Path $artifacts $appName
$helper = Join-Path $artifacts $helperName
foreach ($file in @($app,$helper)) { if (-not (Test-Path -LiteralPath $file)) { throw "Missing saved test artifact: $file" } }
function Install-MatchingApk([string]$file, [string]$package) {
    $expected = (Get-FileHash -LiteralPath $file -Algorithm SHA256).Hash
    $installed = @(& $AdbPath -s $Device shell pm path $package 2>&1) | Where-Object { "$_" -match '^package:' } | Select-Object -First 1
    if ($installed) {
        $remote = "$installed" -replace '^package:', ''
        $actual = "$(& $AdbPath -s $Device shell sha256sum $remote)".Split(' ')[0]
        if ($actual -eq $expected) { Write-Host "Already installed: $([IO.Path]::GetFileName($file))"; return }
    }
    & $AdbPath -s $Device install -r $file
    if ($LASTEXITCODE -ne 0) { throw "Installation failed: $file" }
}
Install-MatchingApk $app 'com.swailumzafar.nativegallery'
Install-MatchingApk $helper 'com.swailumzafar.nativegallery.test'
& $AdbPath -s $Device shell cmd statusbar collapse
$logDirectory = Join-Path $PSScriptRoot 'logs'
New-Item -ItemType Directory -Path $logDirectory -Force | Out-Null
$log = Join-Path $logDirectory ("$Check-" + [DateTime]::UtcNow.ToString('yyyyMMddTHHmmssZ') + '.txt')
if ($packaged) {
    & $AdbPath -s $Device shell am instrument -w -e expectedVersion $version -e collage true 'com.swailumzafar.nativegallery.test/com.example.nativegallery.ui.VideoEditorReleaseInstrumentation' 2>&1 | Tee-Object -FilePath $log
} else {
    $video = 'com.example.nativegallery.data.VideoEditorExportDeviceTest,com.example.nativegallery.ui.VideoEditorUiDeviceTest,com.example.nativegallery.ui.VideoEditorEntryDeviceTest'
    $collage = 'com.example.nativegallery.ui.CollageMotionDeviceTest'
    $classes = switch ($Check) { 'Video' { $video } 'Collage' { $collage } 'All' { "$video,$collage" } }
    & $AdbPath -s $Device shell am instrument -w -r -e class $classes 'com.swailumzafar.nativegallery.test/androidx.test.runner.AndroidJUnitRunner' 2>&1 | Tee-Object -FilePath $log
}
$text = Get-Content -LiteralPath $log -Raw
if ($LASTEXITCODE -ne 0 -or $text -match 'FAILURES!!!|INSTRUMENTATION_FAILED|AssertionError|Process crashed|INSTRUMENTATION_RESULT: shortMsg=') { throw "Check failed; inspect $log" }
if ($packaged -and ($text -notmatch 'OK \(optimized crop/filter/export\)' -or $text -notmatch 'OK \(optimized Collage Studio')) { throw "Packaged checks did not both report success; inspect $log" }
if (-not $packaged -and $text -notmatch 'OK \(\d+ tests?\)') { throw "JUnit checks did not report success; inspect $log" }
Write-Host "Passed. Log: $log"
Write-Host 'Test files and the installed helper have been kept.'
