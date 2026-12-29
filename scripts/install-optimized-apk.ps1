param(
    [string]$Device = $env:ANDROID_SERIAL,
    [string]$ApkPath = (Join-Path $PSScriptRoot '..\app\build\outputs\apk\benchmark\app-benchmark.apk')
)

$ErrorActionPreference = 'Stop'
$sdk = if ($env:ANDROID_HOME) { $env:ANDROID_HOME } else { Join-Path $env:LOCALAPPDATA 'Android\Sdk' }
$adb = Join-Path $sdk 'platform-tools\adb.exe'
$apk = (Resolve-Path -LiteralPath $ApkPath).Path
$command = (Get-Content -Raw -LiteralPath (Join-Path $PSScriptRoot 'compile-gallery.sh')).Replace("`r`n", "`n")
if (!$Device) {
    $Device = & $adb get-serialno
    if ($LASTEXITCODE -ne 0 -or !$Device) { throw 'Select a connected phone with -Device <serial>.' }
}

Write-Host "Installing $apk on $Device"
& $adb -s $Device install -r -t $apk
if ($LASTEXITCODE -ne 0) { throw 'Installation failed. Precompilation skipped.' }
# Send the script on stdin so Windows does not strip Android shell quotes.
($command + "`nexit 0`n") | & $adb -s $Device shell sh -s
if ($LASTEXITCODE -ne 0) { throw 'Photo Lane was installed but precompilation could not be verified.' }
