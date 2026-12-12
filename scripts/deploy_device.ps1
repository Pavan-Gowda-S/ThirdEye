# Build the debug APK, install it over the existing app on the connected phone, and relaunch.
# Usage: powershell -ExecutionPolicy Bypass -File scripts\deploy_device.ps1 [-RunTests]
param([switch]$RunTests)

$ErrorActionPreference = 'Stop'
$serial  = '10BG4B031N00AY4'                       # V2506 (Android 15)
$pkg     = 'ai.secondsense.app'
$jdk     = 'C:\Program Files\Eclipse Adoptium\jdk-17.0.20.101-hotspot'
$sdk     = "$env:LOCALAPPDATA\Android\Sdk"
$adb     = "$sdk\platform-tools\adb.exe"
$gradle  = 'C:\Users\Pavan Gowda S\.gradle\wrapper\dists\gradle-8.7-bin\bhs2wmbdwecv87pi65oeuq5iu\gradle-8.7\bin\gradle.bat'
$android = Join-Path $PSScriptRoot '..\android'
$apk     = Join-Path $android 'app\build\outputs\apk\debug\app-debug.apk'

# Gradle's loopback socket fails when TEMP has spaces, so use a space-free temp dir.
New-Item -ItemType Directory -Force -Path 'C:\gtmp' | Out-Null
$env:TEMP = 'C:\gtmp'; $env:TMP = 'C:\gtmp'
$env:JAVA_HOME = $jdk; $env:ANDROID_HOME = $sdk

$devices = & $adb devices | Select-String "^$serial\s+device"
if (-not $devices) { throw "Phone $serial is not connected or not authorized. Check USB and the phone's USB-debugging prompt." }

$tasks = if ($RunTests) { 'testDebugUnitTest assembleDebug' } else { 'assembleDebug' }
Push-Location $android
try {
    cmd /c "`"$gradle`" --no-daemon $tasks > C:\gtmp\deploy_build.log 2>&1"
    if ($LASTEXITCODE -ne 0) { Get-Content C:\gtmp\deploy_build.log -Tail 60; throw "Gradle failed (see C:\gtmp\deploy_build.log)" }
} finally { Pop-Location }
Write-Output "Build OK: $apk"

# -r replaces the app in place and keeps its saved data (contacts, memory).
& $adb -s $serial install -r $apk
if ($LASTEXITCODE -ne 0) { throw 'adb install failed' }

& $adb -s $serial shell monkey -p $pkg -c android.intent.category.LAUNCHER 1 | Out-Null
Write-Output "Installed and relaunched $pkg on $serial"
