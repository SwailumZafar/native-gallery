param([ValidateSet('Debug','Optimized','LaunchHelper')][string]$Mode='Debug')
$ErrorActionPreference='Stop'
Set-Location (Split-Path $PSScriptRoot -Parent)
$env:JAVA_HOME='C:\Program Files\Android\Android Studio\jbr'
$declared=[regex]::Match((Get-Content app/build.gradle.kts -Raw),'versionName\s*=\s*"([^"]+)"')
if(-not $declared.Success){throw 'No literal app version was found.'}
$version=$declared.Groups[1].Value
$statusPath=Join-Path $PWD "tmp/build-$Mode-status.json"
$log=Join-Path $PWD "tmp/build-$Mode.txt"
$state=@{status='running';mode=$Mode;version=$version;pid=$PID;started=[DateTime]::UtcNow.ToString('o');log=$log}
$state | ConvertTo-Json | Set-Content $statusPath
try {
    $tasks=switch($Mode){
        'Debug' {@(':app:assembleDebug',':app:assembleDebugAndroidTest',':app:testDebugUnitTest')}
        'Optimized' {@(':app:assembleBenchmark',':app:lintBenchmark')}
        'LaunchHelper' {@(':app:assembleDebugAndroidTest','-PgalleryLaunchSmoke=true')}
    }
    & .\gradlew.bat @tasks '-PtargetDeviceAbi=arm64-v8a' '-Pkotlin.compiler.execution.strategy=in-process' --no-daemon --offline --console=plain --max-workers=1 > $log 2>&1
    if($LASTEXITCODE -ne 0){throw "Gradle exited with code $LASTEXITCODE; see $log"}
    $archive=Join-Path $PSScriptRoot $version
    New-Item -ItemType Directory $archive -Force | Out-Null
    switch($Mode){
        'Debug' {
            Copy-Item app/build/outputs/apk/debug/app-debug.apk (Join-Path $archive "Gallery-$version-debug.apk")
            Copy-Item app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk (Join-Path $archive "Gallery-$version-ui-tests.apk")
        }
        'Optimized' {Copy-Item app/build/outputs/apk/benchmark/app-benchmark.apk (Join-Path $archive "Gallery-$version-optimized.apk")}
        'LaunchHelper' {Copy-Item app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk (Join-Path $archive "Gallery-$version-launch-tests.apk")}
    }
    $state.status='passed'
} catch {
    $state.status='failed';$state.error=$_.Exception.Message
} finally {
    $state.finished=[DateTime]::UtcNow.ToString('o')
    $state | ConvertTo-Json | Set-Content $statusPath
}
