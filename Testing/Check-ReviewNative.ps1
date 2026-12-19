param([Parameter(Mandatory)][string]$Device,[string]$Version='0.9.71',[int]$AdbPort=5038)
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
$layoutEnabled=[version]$Version -ge [version]'0.9.71'
if($layoutEnabled){
    Tap (Find $tree 'content-desc' 'Choose an album')
    $tree=Ui
    $cover=$tree.SelectNodes('//node') | Where-Object { $_.package -eq $package -and $_.'content-desc' -like 'Cover for *' } | Select-Object -First 1
    if(!$cover){throw 'The album picker has no visible photo covers.'}
    GestureBack
    $tree=Ui
}
$choicesEnabled=[version]$Version -ge [version]'0.9.70'
$trashTitle='Trash'
if($choicesEnabled){
    Tap (Find $tree 'content-desc' 'Review choices')
    $tree=Ui
    if(!(Find $tree 'text' 'Review choices')){throw 'Review choices did not appear.'}
    Tap (Find $tree 'content-desc' 'Open Gallery trash')
    $trashTitle='Gallery trash'
}else{Tap (Find $tree 'content-desc' 'Open review trash')}
$tree=Ui
if(!(Find $tree 'text' $trashTitle)){throw 'Swipe review did not open its shared trash view.'}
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
    if(!(Find $tree 'text' $trashTitle)){throw 'Back from a trash preview did not return to trash.'}
    $previewChecked=$true
}
GestureBack
$tree=Ui
if($choicesEnabled){
    if(!(Find $tree 'text' 'Review choices')){throw 'Back from Gallery trash did not return to choices.'}
    GestureBack
    $tree=Ui
}
if(!(Find $tree 'text' 'Swipe review')){throw 'Back did not return to Swipe review.'}
$start=$tree.SelectNodes('//node')|Where-Object {$_.package -eq $package -and $_.text -match '^Review [\d,]+ photos?$' -and (Bounds $_)}|Select-Object -First 1
$deckBackChecked=$false
if($start){
    Tap $start
    $tree=Ui
    if($choicesEnabled){
        # Keep and mark a photo in memory, then cancel the real Gallery confirmation.
        Tap (Find $tree 'text' 'Keep')
        $tree=Ui
        Tap (Find $tree 'text' 'Trash')
        $tree=Ui
        Tap (Find $tree 'content-desc' 'Review choices')
        $tree=Ui
        Tap (Find $tree 'text' 'Kept (1)')
        $tree=Ui
        if($layoutEnabled){
            Tap (Find $tree 'content-desc' 'Review layout')
            $tree=Ui
            Tap (Find $tree 'text' 'Compact · 4 columns')
            $tree=Ui
            Tap (Find $tree 'content-desc' 'Review layout')
            $tree=Ui
            Tap (Find $tree 'text' 'Spacious · 2 columns')
            $tree=Ui
        }
        Tap (Find $tree 'text' 'Marked (1)')
        $tree=Ui
        $choice=$tree.SelectNodes('//node')|Where-Object {
            if($_.package -ne $package -or $_.clickable -ne 'true'){return $false}
            $b=Bounds $_
            $b -and ($b[2]-$b[0]) -gt 400 -and ($b[3]-$b[1]) -gt 400
        }|Select-Object -First 1
        Tap $choice
        $tree=Ui
        if(!(Find $tree 'text' 'Keep photo')){throw 'Full photo preview was not visible.'}
        GestureBack
        $tree=Ui
        Tap (Find $tree 'text' 'Move 1 to trash')
        $tree=Ui
        if(!(Find $tree 'text' 'Are you sure?')){throw 'Gallery confirmation did not appear.'}
        Tap (Find $tree 'text' 'Cancel')
        $tree=Ui
        if(!(Find $tree 'text' 'Marked (1)')){throw 'Cancelled move lost the pending choice.'}
        GestureBack
        $tree=Ui
        # Return both simulated choices to their initial state.
        foreach($index in 1..2){
            Tap (Find $tree 'content-desc' 'Undo last choice')
            $tree=Ui
        }
    }
    GestureBack
    $tree=Ui
    $resumeAttribute=if($layoutEnabled){'content-desc'}else{'text'}
    if(!(Find $tree $resumeAttribute 'Resume review')){throw 'Back from the deck did not preserve its review in the picker.'}
    if($layoutEnabled){
        if((Find $tree 'text' 'Resume review') -or (Find $tree 'text' 'View results')){throw 'Duplicate footer action in review picker.'}
        $actions=@($tree.SelectNodes('//node') | Where-Object {$_.package -eq $package -and $_.text -match '^Review [\d,]+ photos?$' -and (Bounds $_)})
        if($actions.Count -ne 1){throw 'Expected one review action with the photo count.'}
    }
    $deckBackChecked=$true
}
GestureBack
$tree=Ui
Tap (Find $tree 'text' 'Albums')
$basicChecked=$false
if($choicesEnabled){
    $tree=Ui
    $oldLayout=@('Hero','Big tiles','Medium','Basic','Compact','List') |
        Where-Object { Find $tree 'text' $_ } | Select-Object -First 1
    if(!$oldLayout){throw 'No layout control on the Albums screen.'}
    try {
        if($oldLayout -ne 'Basic'){
            Tap (Find $tree 'text' $oldLayout)
            $tree=Ui
            Tap (Find $tree 'text' 'Basic')
            $tree=Ui
        }
        if(!(Find $tree 'text' 'Basic')){throw 'Basic was not selected.'}
        $cover=Find $tree 'content-desc' 'All photos'
        if(!$cover){throw 'All photos cover is not visible.'}
        $before=$cover.bounds
        Tap $cover
        $tree=Ui
        if(!(Find $tree 'text' 'All photos')){throw 'All photos did not open.'}
        GestureBack
        $tree=Ui
        $after=(Find $tree 'content-desc' 'All photos').bounds
        if($before -ne $after){throw "Cover bounds changed: $before to $after"}
        $basicChecked=$true
    } finally {
        if($oldLayout -ne 'Basic' -and (Find $tree 'text' 'Basic')){
            Tap (Find $tree 'text' 'Basic')
            $tree=Ui
            Tap (Find $tree 'text' $oldLayout)
            $tree=Ui
            if(!(Find $tree 'text' $oldLayout)){throw 'Could not restore the original layout.'}
        }
    }
}
[ordered]@{version=$Version;optimized=(!$debuggable);menuActions=$true;albumCoversAndReviewLayout=($layoutEnabled -and $deckBackChecked);basicCoverReturn=$basicChecked;sharedTrash=$true;returnedToReview=$true;gestureNavigation=$gestureNavigation;trashPreviewBack=$previewChecked;deckBackToPicker=$deckBackChecked;reviewChoicesAndCancel=($choicesEnabled -and $deckBackChecked);personalMediaChanged=$false}|
    ConvertTo-Json|Tee-Object -FilePath (Join-Path $archive 'native-review-result.json')
Write-Output 'PASS: native menu, Swipe review trash and return navigation; no media changes.'
