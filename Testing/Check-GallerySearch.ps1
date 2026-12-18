param(
    [string]$Version = '0.9.64',
    [Parameter(Mandatory)][string]$Device,
    [int]$AdbPort = 5038,
    [string]$AdbPath = (Join-Path $env:LOCALAPPDATA 'Android\Sdk\platform-tools\adb.exe')
)
$ErrorActionPreference = 'Stop'
$package = 'com.swailumzafar.nativegallery'
function Phone {
    $phoneArguments = $args
    $output = & $AdbPath -P $AdbPort -s $Device @phoneArguments
    if ($LASTEXITCODE -ne 0) { throw "ADB failed: $($phoneArguments[0])" }
    $output
}
function Window {
    Phone shell uiautomator dump /sdcard/gallery-search-check.xml | Out-Null
    [xml]((Phone shell cat /sdcard/gallery-search-check.xml) -join '')
}
function Find($Tree, [string]$Value, [switch]$Description, [int]$MinY = 0, [string]$Class) {
    foreach ($node in $Tree.SelectNodes('//node')) {
        if ($node.package -ne $package) { continue }
        if ($Class) { if ($node.class -ne $Class) { continue } }
        elseif ($(if ($Description) { $node.'content-desc' } else { $node.text }) -ne $Value) { continue }
        $b = [regex]::Match($node.bounds, '^\[(\d+),(\d+)\]\[(\d+),(\d+)\]$')
        if (!$b.Success) { continue }
        $left = [int]$b.Groups[1].Value; $top = [int]$b.Groups[2].Value
        $right = [int]$b.Groups[3].Value; $bottom = [int]$b.Groups[4].Value
        if ($right -gt $left -and $bottom -gt $top -and $left -ge 0 -and $top -ge $MinY -and $right -le 1264 -and $bottom -le 2780) {
            return @{ X = [int](($left + $right) / 2); Y = [int](($top + $bottom) / 2); Bounds = $node.bounds }
        }
    }
    return $null
}
function Tap($Control) {
    if (!$Control) { throw 'The requested control is not visible; check the phone for App Lock.' }
    Phone shell input tap ([int]$Control.X) ([int]$Control.Y) | Out-Null
}
function Same-Viewport([string]$Before, [string]$After) {
    $a = [regex]::Match($Before, '^\[(\d+),(\d+)\]\[(\d+),(\d+)\]$')
    $b = [regex]::Match($After, '^\[(\d+),(\d+)\]\[(\d+),(\d+)\]$')
    if (!$a.Success -or !$b.Success) { return $false }
    # Android rounds transformed accessibility bounds to integer screen pixels.
    foreach ($index in 1..4) {
        if ([math]::Abs([int]$a.Groups[$index].Value - [int]$b.Groups[$index].Value) -gt 1) { return $false }
    }
    return $true
}
function Select-Tab([string]$Tab, $Tree) {
    for ($attempt = 0; $attempt -lt 4; $attempt++) {
        $nav = Find $Tree $Tab -MinY 2500
        if ($nav) { Tap $nav; return Window }
        $back = Find $Tree 'Back' -Description
        if (!$back) { throw 'The main gallery navigation is not visible.' }
        Tap $back; $Tree = Window
    }
    throw 'Could not return to the main gallery.'
}
$metadata = (Phone shell dumpsys package $package) -join "`n"
if ($metadata -notmatch ('versionName=' + [regex]::Escape($Version) + '(\s|$)')) { throw 'Wrong Gallery version.' }
Phone shell input keyevent KEYCODE_WAKEUP | Out-Null
Phone shell am start -W -f 0x20020000 -n "$package/com.example.nativegallery.MainActivity" | Out-Null
Start-Sleep -Seconds 3
$tree = Window
foreach ($tab in @('Albums', 'Photos')) {
    $tree = Select-Tab $tab $tree
    $field = Find $tree '' -Class 'android.widget.EditText'
    if (!$field -and $tab -eq 'Photos') {
        Tap (Find $tree 'Search' -Description)
        $tree = Window
        $field = Find $tree '' -Class 'android.widget.EditText'
    }
    if (!$field) { throw "$tab search field did not appear." }
    $clear = Find $tree 'Clear search' -Description
    if ($clear) { Tap $clear; $tree = Window; $field = Find $tree '' -Class 'android.widget.EditText' }
    $before = $field.Bounds
    Tap $field
    Phone shell input text a | Out-Null
    $tree = Window
    $after = Find $tree '' -Class 'android.widget.EditText'
    if (!(Same-Viewport $before $after.Bounds)) { throw "$tab search moved on the first character: $before -> $($after.Bounds)" }
    Phone shell input text qzxvgallerytrial | Out-Null
    $tree = Window
    $after = Find $tree '' -Class 'android.widget.EditText'
    if (!(Same-Viewport $before $after.Bounds)) { throw "$tab search moved when results became empty: $before -> $($after.Bounds)" }
    Tap (Find $tree 'Clear search' -Description)
    $tree = Window
    if (!(Same-Viewport $before (Find $tree '' -Class 'android.widget.EditText').Bounds)) { throw "$tab search moved while clearing." }
    Phone shell input keyevent KEYCODE_BACK | Out-Null
    $tree = Window
    if ($tab -eq 'Photos') {
        $close = Find $tree 'Close search' -Description
        if ($close) { Tap $close; $tree = Window }
        if (Find $tree '' -Class 'android.widget.EditText') { throw 'Photos search did not dismiss.' }
    }
    Write-Output "${tab}: first letter, empty results, clear and dismiss passed; fixed viewport $before."
}
Write-Output "PASS: Gallery $Version real-library search checks. No media or settings were changed."
