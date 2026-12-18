param([Parameter(Mandatory)][string]$Device,[string]$Version='0.9.69',[int]$AdbPort=5038)
$ErrorActionPreference='Stop'
Set-Location (Split-Path $PSScriptRoot -Parent)
$adbExe=Join-Path $env:LOCALAPPDATA 'Android\Sdk\platform-tools\adb.exe'
$package='com.swailumzafar.nativegallery'
$remote="/sdcard/Android/data/$package/files/native-review-check.xml"
$archive=Join-Path $PWD "Testing/$Version"
function Phone {
    $result=& $adbExe -P $AdbPort -s $Device @args
    if($LASTEXITCODE -ne 0){throw 'Phone command failed.'}
    $result
}
function Ui {
    Phone shell uiautomator dump $remote|Out-Null
    [xml]((Phone shell cat $remote)-join '')
}
function Bounds($node) {
    if(!$node -or $node.bounds -notmatch '^\[(\d+),(\d+)\]\[(\d+),(\d+)\]$'){return $null}
    $b=@([int]$Matches[1],[int]$Matches[2],[int]$Matches[3],[int]$Matches[4])
    if($b[2] -le $b[0] -or $b[3] -le $b[1] -or $b[1] -ge 2780){return $null}
    ,$b
}
function Find($tree,[string]$attribute,[string]$value) {
    $tree.SelectNodes('//node')|Where-Object { $_.package -eq $package -and $_.GetAttribute($attribute) -eq $value -and (Bounds $_) }|
        Sort-Object {(Bounds $_)[1]} -Descending|Select-Object -First 1
}
function Tap($node) {
    $b=Bounds $node
    if(!$b){throw 'Required Gallery control is not visible. Unlock the phone and Gallery.'}
    Phone shell input tap ([int](($b[0]+$b[2])/2)) ([int](($b[1]+$b[3])/2))|Out-Null
}
$gestureNavigation=((Phone shell settings get secure navigation_mode)-join '').Trim() -eq '2'
function GestureBack {
    if($gestureNavigation){Phone shell input swipe 2 1400 420 1400 320|Out-Null}
    else {Phone shell input keyevent KEYCODE_BACK|Out-Null}
}
$info=(Phone shell dumpsys package $package)-join "`n"
if($info -notmatch ('versionName='+[regex]::Escape($Version)+'(?:\s|$)')){throw 'The expected app version is not installed.'}
$debuggable=$info -match '(?m)^\s*(?:pkgFlags|flags)=\[[^\r\n]*\bDEBUGGABLE\b'
Phone shell input keyevent KEYCODE_WAKEUP|Out-Null
Phone shell am start -W -n "$package/com.example.nativegallery.MainActivity"|Out-Null
$tree=Ui
for($i=0;$i -lt 6 -and !(Find $tree 'text' 'Photos');$i++){
    $back=Find $tree 'content-desc' 'Back'
    if($back){Tap $back}else{Start-Sleep -Milliseconds 500}
    $tree=Ui
}
Tap (Find $tree 'text' 'Photos')
$tree=Ui
$options=Find $tree 'content-desc' 'Photo options'
if(!$options){throw 'Photos options were not visible.'}
Phone shell dumpsys gfxinfo $package reset|Out-Null
Tap $options
Start-Sleep -Milliseconds 700
Phone shell dumpsys gfxinfo $package framestats|Set-Content (Join-Path $archive 'native-open-menu-framestats.txt')
$tree=Ui
foreach($action in @('Refresh','Select all','Settings')){
    if(!(Find $tree 'text' $action)){throw "Native menu action missing: $action"}
}
Phone shell input keyevent KEYCODE_BACK|Out-Null
Start-Sleep -Milliseconds 650
$tree=Ui
Tap (Find $tree 'text' 'Menu')
$tree=Ui
for($i=0;$i -lt 4 -and !(Find $tree 'text' 'Swipe review');$i++){
    Phone shell input swipe 1050 2250 1050 1100 400|Out-Null
    $tree=Ui
}
Tap (Find $tree 'text' 'Swipe review')
$tree=Ui
Tap (Find $tree 'content-desc' 'Open review trash')
$tree=Ui
if(!(Find $tree 'text' 'Trash')){throw 'Swipe review did not open its shared trash view.'}
$previewChecked=$false
$tile=$tree.SelectNodes('//node')|Where-Object {
    if($_.package -ne $package -or $_.clickable -ne 'true'){return $false}
    $b=Bounds $_
    $b -and $b[1] -gt 600 -and ($b[2]-$b[0]) -gt 200 -and ($b[3]-$b[1]) -gt 200 -and
        [math]::Abs(($b[2]-$b[0])-($b[3]-$b[1])) -lt 20
}|Select-Object -First 1
if($tile){
    Tap $tile
    $tree=Ui
    GestureBack
    $tree=Ui
    if(!(Find $tree 'text' 'Trash')){throw 'Back from a trash preview did not return to trash.'}
    $previewChecked=$true
}
GestureBack
$tree=Ui
if(!(Find $tree 'text' 'Swipe review')){throw 'Back did not return to Swipe review.'}
$start=$tree.SelectNodes('//node')|Where-Object {$_.package -eq $package -and $_.text -match '^Review [\d,]+ photos?$' -and (Bounds $_)}|Select-Object -First 1
$deckBackChecked=$false
if($start){
    Tap $start
    $tree=Ui
    GestureBack
    $tree=Ui
    if(!(Find $tree 'text' 'Resume review')){throw 'Back from the deck did not preserve its review in the picker.'}
    $deckBackChecked=$true
}
GestureBack
$tree=Ui
Tap (Find $tree 'text' 'Albums')
[ordered]@{version=$Version;optimized=(!$debuggable);menuActions=$true;sharedTrash=$true;returnedToReview=$true;gestureNavigation=$gestureNavigation;trashPreviewBack=$previewChecked;deckBackToPicker=$deckBackChecked;personalMediaChanged=$false}|
    ConvertTo-Json|Tee-Object -FilePath (Join-Path $archive 'native-review-result.json')
Write-Output 'PASS: native menu, Swipe review trash and return navigation; no media changes.'
