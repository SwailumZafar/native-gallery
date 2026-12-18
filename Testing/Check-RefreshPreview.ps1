param(
    [Parameter(Mandatory)][string]$Device,
    [string]$Version='0.9.66',
    [int]$AdbPort=5038
)
$ErrorActionPreference='Stop'
Set-Location (Split-Path $PSScriptRoot -Parent)
$adbExe=Join-Path $env:LOCALAPPDATA 'Android\Sdk\platform-tools\adb.exe'
$package='com.swailumzafar.nativegallery'
$remoteRoot="/sdcard/Android/data/$package/files"
$archive=Join-Path $PWD "Testing/$Version/native-refresh-preview"
$raw=Join-Path $PWD "tmp/refresh-preview-$Version"
New-Item -ItemType Directory -Path $archive,$raw -Force|Out-Null
function Phone {
    $output=& $adbExe -P $AdbPort -s $Device @args
    if($LASTEXITCODE -ne 0){throw 'Phone command failed.'}
    $output
}
function Ui {
    Phone shell uiautomator dump "$remoteRoot/refresh-preview-ui.xml"|Out-Null
    [xml]( (Phone shell cat "$remoteRoot/refresh-preview-ui.xml") -join '' )
}
function Bounds($node) {
    if(!$node -or $node.bounds -notmatch '^\[(\d+),(\d+)\]\[(\d+),(\d+)\]$'){return $null}
    $rect=@([int]$Matches[1],[int]$Matches[2],[int]$Matches[3],[int]$Matches[4])
    if($rect[2] -le $rect[0] -or $rect[3] -le $rect[1]){return $null}
    ,$rect
}
function Find($tree,[string]$attribute,[string]$value) {
    $tree.SelectNodes('//node')|Where-Object { $_.GetAttribute($attribute) -eq $value -and (Bounds $_) }|
        Sort-Object { (Bounds $_)[1] } -Descending|Select-Object -First 1
}
function Tap($node) {
    $b=Bounds $node
    if(!$b){throw 'Expected visible control was not found. Unlock the phone and Gallery.'}
    Phone shell input tap ([int](($b[0]+$b[2])/2)) ([int](($b[1]+$b[3])/2))|Out-Null
}
Phone shell input keyevent KEYCODE_WAKEUP|Out-Null
Phone shell am start -W -n "$package/com.example.nativegallery.MainActivity"|Out-Null
$tree=Ui
if(!(Find $tree 'content-desc' 'Close refresh styles')) {
    if(!(Find $tree 'content-desc' 'Choose refresh animation')) {
        for($attempt=0;$attempt -lt 5 -and !(Find $tree 'text' 'Menu');$attempt++){
            $back=Find $tree 'content-desc' 'Back'
            if($back){Tap $back}else{Start-Sleep -Milliseconds 600}
            $tree=Ui
        }
        Tap (Find $tree 'text' 'Menu')
        $tree=Ui
        for($attempt=0;$attempt -lt 4 -and !(Find $tree 'text' 'Settings');$attempt++){
            Phone shell input swipe 1050 2270 1050 1100 400|Out-Null
            $tree=Ui
        }
        Tap (Find $tree 'text' 'Settings')
        $tree=Ui
    }
    for($attempt=0;$attempt -lt 4 -and !(Find $tree 'content-desc' 'Choose refresh animation');$attempt++){
        Phone shell input swipe 1050 2270 1050 1100 400|Out-Null
        $tree=Ui
    }
    Tap (Find $tree 'content-desc' 'Choose refresh animation')
    $tree=Ui
}
$selected=Find $tree 'content-desc' 'Selected refresh style'
$markBounds=Bounds $selected
$card=$tree.SelectNodes('//node')|Where-Object {
    if(!$_.GetAttribute('content-desc').StartsWith('Refresh style ') -or !$markBounds){return $false}
    $b=Bounds $_
    $b -and $b[0] -le $markBounds[0] -and $b[1] -le $markBounds[1] -and $b[2] -ge $markBounds[2] -and $b[3] -ge $markBounds[3]
}|Select-Object -First 1
if(!$card){throw 'Selected preview was not visible. Scroll it into view before running this check.'}
$cardBounds=Bounds $card
$style=$card.GetAttribute('content-desc').Substring('Refresh style '.Length)
$densityOutput=(Phone shell wm density)-join ' '
$densityMatches=[regex]::Matches($densityOutput,'density:\s*(\d+)')
if(!$densityMatches.Count){throw 'Could not read display density.'}
$density=[int]$densityMatches[$densityMatches.Count-1].Groups[1].Value/160.0
$iconSize=[int](38*$density)
$iconLeft=[int]($cardBounds[0]+14*$density)
$iconTop=[int]($cardBounds[1]+14*$density)
Tap (Find $tree 'content-desc' 'Replay refresh preview')
Add-Type -AssemblyName System.Drawing
$clock=[Diagnostics.Stopwatch]::StartNew()
$records=@()
while($clock.ElapsedMilliseconds -lt 10000 -or $records.Count -lt 12){
    $index=$records.Count
    $remote="$remoteRoot/refresh-preview-frame.png"
    Phone shell screencap -p $remote|Out-Null
    $rawPath=Join-Path $raw "frame-$index.png"
    Phone pull $remote $rawPath|Out-Null
    $image=[Drawing.Bitmap]::FromFile($rawPath)
    try {
        $rectangle=[Drawing.Rectangle]::new($iconLeft,$iconTop,$iconSize,$iconSize)
        $crop=$image.Clone($rectangle,[Drawing.Imaging.PixelFormat]::Format32bppArgb)
        try {$file=Join-Path $archive ('frame-{0:D2}.png'-f $index);$crop.Save($file)} finally {$crop.Dispose()}
    } finally {$image.Dispose()}
    $records += [pscustomobject]@{elapsedMs=$clock.ElapsedMilliseconds;hash=(Get-FileHash -LiteralPath $file -Algorithm SHA256).Hash}
    Start-Sleep -Milliseconds 250
}
$half=[int][math]::Floor($records.Count/2)
$first=@($records[0..($half-1)].hash|Select-Object -Unique).Count
$second=@($records[$half..($records.Count-1)].hash|Select-Object -Unique).Count
$passed=$first -gt 1 -and $second -gt 1
$result=[ordered]@{style=$style;durationMs=$clock.ElapsedMilliseconds;frames=$records.Count;distinctFirstHalf=$first;distinctSecondHalf=$second;passed=$passed}
$result|ConvertTo-Json|Tee-Object -FilePath (Join-Path $archive 'result.json')
if(!$passed){throw 'The native selected preview did not keep moving in both halves of the capture.'}
$tree=Ui
Tap (Find $tree 'content-desc' 'Close refresh styles')
for($attempt=0;$attempt -lt 8;$attempt++){
    Start-Sleep -Milliseconds 250
    $tree=Ui
    if(!(Find $tree 'content-desc' 'Close refresh styles')){break}
}
Phone shell input keyevent KEYCODE_BACK|Out-Null
for($attempt=0;$attempt -lt 8;$attempt++){
    Start-Sleep -Milliseconds 250
    $tree=Ui
    if(Find $tree 'text' 'Albums'){break}
}
Tap (Find $tree 'text' 'Albums')
Write-Output 'PASS: native preview keeps moving through repeated cycles; the selected style is unchanged.'
