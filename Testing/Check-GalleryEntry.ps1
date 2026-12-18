param(
    [string]$Version = '0.9.63',
    [string]$Device,
    [int]$AdbPort = 5038,
    [string]$AdbPath = (Join-Path $env:LOCALAPPDATA 'Android\Sdk\platform-tools\adb.exe')
)
$ErrorActionPreference = 'Stop'
if (-not $Device) { throw 'Pass the exact connected ADB device identifier.' }
$package = 'com.swailumzafar.nativegallery'
function Phone {
    $phoneArguments = $args
    $result = & $AdbPath -P $AdbPort -s $Device @phoneArguments
    if ($LASTEXITCODE -ne 0) { throw "ADB failed: $($phoneArguments[0])" }
    $result
}
function Window {
    Phone shell uiautomator dump /sdcard/gallery-window.xml | Out-Null
    [xml]((Phone shell cat /sdcard/gallery-window.xml) -join '')
}
function Visible($Tree, [string]$Value, [switch]$Description) {
    foreach ($node in $Tree.SelectNodes('//node')) {
        $label = if ($Description) { $node.'content-desc' } else { $node.text }
        if ($label -ne $Value -or $node.package -ne $package) { continue }
        $bounds = [regex]::Match($node.bounds, '^\[(\d+),(\d+)\]\[(\d+),(\d+)\]$')
        if (!$bounds.Success) { continue }
        $left = [int]$bounds.Groups[1].Value; $top = [int]$bounds.Groups[2].Value
        $right = [int]$bounds.Groups[3].Value; $bottom = [int]$bounds.Groups[4].Value
        if ($right -gt $left -and $bottom -gt $top -and $left -ge 0 -and $right -le 1264 -and $bottom -le 2780) {
            return @{ Node = $node; X = [int](($left + $right) / 2); Y = [int](($top + $bottom) / 2) }
        }
    }
    return $null
}
function Tap($Tree, [string]$Value, [switch]$Description) {
    $control = Visible $Tree $Value -Description:$Description
    if (!$control) { throw "Visible $Value was not found. No tap was sent; check Gallery for App Lock." }
    Phone shell input tap $control.X $control.Y | Out-Null
}
function Require($Tree, [string]$Value, [switch]$Description) {
    if (!(Visible $Tree $Value -Description:$Description)) { throw "Gallery did not show $Value." }
}
$metadata = (Phone shell dumpsys package $package) -join "`n"
if ($metadata -notmatch ('versionName=' + [regex]::Escape($Version) + '(\s|$)')) { throw 'Wrong installed Gallery version.' }
Phone shell input keyevent KEYCODE_WAKEUP | Out-Null
Phone shell am start -W -f 0x20020000 -n "$package/com.example.nativegallery.MainActivity" | Out-Null
$tree = Window
if (!(Visible $tree 'Search albums')) { Tap $tree 'Albums' -Description; $tree = Window }
Require $tree 'Search albums'
Require $tree 'Medium'
Require $tree 'All photos' -Description
Write-Output 'Real Medium source is visible.'

# Cross several differently sized rows, then reverse direction and check settled chrome.
Phone shell input swipe 632 2250 632 900 700 | Out-Null
$tree = Window
Phone shell input swipe 632 1000 632 2350 700 | Out-Null
$tree = Window
Require $tree 'Albums' -Description
Write-Output 'Navigation bar returned after reversing the real Albums scroll.'
for ($i = 0; $i -lt 2; $i++) { Phone shell input swipe 632 1000 632 2400 400 | Out-Null }
$tree = Window
Tap $tree 'All photos' -Description
$tree = Window
Require $tree 'All photos'
Phone shell input keyevent KEYCODE_BACK | Out-Null
$tree = Window
Require $tree 'All photos' -Description
Write-Output 'Medium album opened and closed into its retained source.'
Tap $tree 'Menu' -Description
$tree = Window
$galleryProcess = (Phone shell pidof $package) -join ''
for ($i = 1; $i -le 3; $i++) {
    Tap $tree 'Document photos'
    $tree = Window
    Require $tree 'Document photos'
    if (((Phone shell pidof $package) -join '') -ne $galleryProcess) { throw 'Document Photos lost the app process.' }
    $menus = $tree.SelectNodes('//node') | Where-Object { $_.text -match '^Menus \([1-9]\d*\)$' } | Select-Object -First 1
    if ($menus -and (Visible $tree $menus.text)) {
        Tap $tree $menus.text
        $tree = Window
        if (!($tree.SelectNodes('//node') | Where-Object { $_.text -match '^Menus · \d+$' })) { throw 'Menus category did not appear.' }
    }
    Phone shell input keyevent KEYCODE_BACK | Out-Null
    $tree = Window
    Require $tree 'Document photos'
    Write-Output "Document Photos entry/category/back ${i}: passed; process retained."
}
Tap $tree 'Albums' -Description
$tree = Window
Require $tree 'Medium'
Require $tree 'All photos' -Description
Write-Output "PASS: Gallery $Version real-library entry, Medium return and navigation scroll checks."
Write-Output 'No hidden-album preferences or media files were changed.'
