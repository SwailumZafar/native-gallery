param(
    [ValidateSet('Create','Publish','Collect','Cleanup')][string]$Action='Create',
    [string]$Version='0.9.65',
    [Parameter(Mandatory)][string]$Device,
    [int]$AdbPort=5038
)
$ErrorActionPreference='Stop'
Set-Location (Split-Path $PSScriptRoot -Parent)
$adb=Join-Path $env:LOCALAPPDATA 'Android\Sdk\platform-tools\adb.exe'
$archive=Join-Path $PWD "Testing/$Version"
$planPath=Join-Path $archive 'native-portrait-fixture.json'
function Phone {
    $result=& $adb -P $AdbPort -s $Device @args
    if($LASTEXITCODE -ne 0){throw 'The phone command failed.'}
    $result
}
function Rows([string]$seed) {
    $output=Phone shell "content query --uri 'content://media/external/images/media?includePending=1' --projection _id:_display_name:_data --where `"_display_name LIKE '%$seed%'`""
    foreach($line in $output) {
        if($line -match '_id=(\d+), _display_name=([^,]+), _data=(.+)$') {
            $id=$Matches[1];$name=$Matches[2];$path=$Matches[3]
            $validName=$name -eq "$seed.jpg" -or $name -match ('^Edited_\d+_'+[regex]::Escape($seed)+'\.jpg$')
            $validPath=$path.StartsWith('/storage/emulated/0/Pictures/GalleryQA/') -or $path.StartsWith('/storage/emulated/0/Pictures/Native Gallery Edits/')
            if(!$validName -or !$validPath){throw 'A matching media row is outside the generated fixture scope.'}
            [pscustomobject]@{Id=$id;Name=$name;Path=$path;Uri="content://media/external/images/media/$id"}
        }
    }
}
function Publish($plan) {
    $row=@(Rows $plan.seed)|Where-Object {$_.Name -eq "$($plan.seed).jpg"}|Select-Object -First 1
    if(!$row){throw 'Could not verify the generated fixture path.'}
    $plan.uri=$row.Uri
    $plan|ConvertTo-Json|Set-Content -LiteralPath $planPath
    $staging='/sdcard/Android/data/com.swailumzafar.nativegallery/files/GalleryPortraitQA_input.jpg'
    Phone push app/src/androidTest/assets/portrait-reference.jpg $staging|Out-Null
    Phone shell cp $staging $row.Path|Out-Null
    Phone shell content update --uri $row.Uri --bind 'is_pending:i:0'|Out-Null
    Write-Output "Published one public portrait fixture in GalleryQA: $($plan.seed).jpg"
}
if($Action -eq 'Create') {
    if(Test-Path -LiteralPath $planPath) {
        $previous=Get-Content -LiteralPath $planPath -Raw|ConvertFrom-Json
        if($previous.active){throw 'A fixture is already active. Collect or clean it before creating another.'}
    }
    $seed='GalleryPortraitQA_'+[guid]::NewGuid().ToString('N')
    $plan=@{seed=$seed;uri='';active=$true;created=[DateTime]::UtcNow.ToString('o')}
    $plan|ConvertTo-Json|Set-Content -LiteralPath $planPath
    Phone shell content insert --uri content://media/external/images/media --bind "_display_name:s:$seed.jpg" --bind 'relative_path:s:Pictures/GalleryQA/' --bind 'mime_type:s:image/jpeg' --bind 'is_pending:i:1'|Out-Null
    Publish $plan
} else {
    $plan=Get-Content -LiteralPath $planPath -Raw|ConvertFrom-Json
    if($plan.seed -notmatch '^GalleryPortraitQA_[a-f0-9]{32}$'){throw 'Invalid fixture seed.'}
    if($Action -eq 'Publish'){Publish $plan;exit}
    $rows=@(Rows $plan.seed)
    if($Action -eq 'Collect') {
        $edited=$rows|Where-Object {$_.Name.StartsWith('Edited_')}|Sort-Object {[long]$_.Id} -Descending|Select-Object -First 1
        if(!$edited){throw 'No edited copy of this fixture has been saved.'}
        $destination=Join-Path $archive 'native-portrait-export.jpg'
        Phone pull $edited.Path $destination|Out-Null
        Add-Type -AssemblyName System.Drawing
        $bitmap=[Drawing.Bitmap]::FromFile($destination)
        try {
            $ratio=$bitmap.Width/[double]$bitmap.Height
            $pixel=$bitmap.GetPixel(5,5)
            $difference=[math]::Abs($pixel.R-67)+[math]::Abs($pixel.G-136)+[math]::Abs($pixel.B-199)
            if([math]::Abs($ratio-35/45) -gt .004 -or $difference -ge 35){throw 'The optimized export did not retain the chosen blue background and portrait ratio.'}
            Write-Output "PASS: optimized native portrait export; $($bitmap.Width) x $($bitmap.Height), blue background, 35:45 framing."
        } finally {$bitmap.Dispose()}
    } else {
        foreach($row in $rows){Phone shell content delete --uri $row.Uri|Out-Null}
        if(@(Rows $plan.seed).Count -ne 0){throw 'A generated fixture row remains.'}
        $plan.active=$false
        $plan|ConvertTo-Json|Set-Content -LiteralPath $planPath
        Write-Output "Cleaned $($rows.Count) generated fixture rows. Saved test files are retained."
    }
}
