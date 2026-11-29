<#
.SYNOPSIS
    Runs full DroidTune VN validation:
    1. Driver JSON schema + SHA-256 validation
    2. Unit, Robolectric & Compose UI tests + Android Lint
    3. Debug, Release & AndroidTest APK build
    4. APK size (< 50 MB), aapt2 badging, and apksigner signature verification
    5. Optional ADB install + launch + connectedDebugAndroidTest when a device/emulator is attached
#>
[CmdletBinding()]
param(
    [string]$DriverBaseUrl = "",
    [switch]$InstallOnDevice,
    [switch]$SkipLint
)

$ErrorActionPreference = "Stop"
$RootDir = Split-Path -Parent $PSScriptRoot
$ToolchainDir = Join-Path $RootDir ".toolchain"
$JdkDir = Join-Path $ToolchainDir "jdk-17"
$SdkDir = Join-Path $ToolchainDir "android-sdk"
if (-not $env:GRADLE_USER_HOME -and (Test-Path $ToolchainDir)) {
    $env:GRADLE_USER_HOME = Join-Path $ToolchainDir ".gradle"
}
if (-not $env:ANDROID_USER_HOME -and (Test-Path $ToolchainDir)) {
    $env:ANDROID_USER_HOME = Join-Path $ToolchainDir ".android"
}

if (Test-Path $JdkDir) {
    $JavaExe = Get-ChildItem -Path $JdkDir -Filter "java.exe" -Recurse | Select-Object -First 1
    if ($JavaExe) {
        $env:JAVA_HOME = Split-Path -Parent (Split-Path -Parent $JavaExe.FullName)
        $env:PATH = "$($env:JAVA_HOME)\bin;$env:PATH"
    }
}
if (Test-Path $SdkDir) {
    $env:ANDROID_HOME = $SdkDir
    $env:ANDROID_SDK_ROOT = $SdkDir
    $env:PATH = "$SdkDir\platform-tools;$env:PATH"
}

if (-not $env:JAVA_HOME) {
    throw "JAVA_HOME not set and .toolchain\jdk-17 not found. Run .\scripts\setup-android-env.ps1 first."
}
if (-not $env:ANDROID_HOME -and -not (Test-Path (Join-Path $RootDir "local.properties"))) {
    throw "ANDROID_HOME not set and local.properties missing. Run .\scripts\setup-android-env.ps1 first."
}

Push-Location $RootDir
try {
    Write-Host "=== [1/4] Validating OEM drivers and SHA-256 checksums ==="
    python scripts/validate_drivers.py
    if ($LASTEXITCODE -ne 0) { throw "Driver validation failed" }

    $GradleArgs = @("--no-daemon")
    if ($DriverBaseUrl) {
        $GradleArgs += "-PDROIDTUNE_DRIVER_BASE_URL=$DriverBaseUrl"
    }

    Write-Host "=== [2/4] Running unit, Robolectric & Compose UI tests ==="
    $Tasks = @("testDebugUnitTest")
    if (-not $SkipLint) { $Tasks += "lintDebug" }
    $Tasks += @("assembleDebug", "assembleRelease", "assembleDebugAndroidTest")

    & .\gradlew.bat @Tasks @GradleArgs
    if ($LASTEXITCODE -ne 0) { throw "Gradle build/test failed" }

    Write-Host "=== [3/4] Inspecting built APKs ==="
    $DebugApk = Get-ChildItem "app\build\outputs\apk\debug\*.apk" | Select-Object -First 1
    $ReleaseApk = Get-ChildItem "app\build\outputs\apk\release\*.apk" | Select-Object -First 1
    $TestApk = Get-ChildItem "app\build\outputs\apk\androidTest\debug\*.apk" | Select-Object -First 1

    if (-not $ReleaseApk -or -not $DebugApk -or -not $TestApk) {
        throw "Expected Debug, Release, and AndroidTest APKs were not found."
    }

    $MaxBytes = 50 * 1024 * 1024
    foreach ($Apk in @($DebugApk, $ReleaseApk, $TestApk)) {
        $SizeMb = [math]::Round($Apk.Length / 1MB, 2)
        Write-Host ("APK: {0} -> {1} MB ({2} bytes)" -f $Apk.Name, $SizeMb, $Apk.Length)
        if ($Apk -eq $ReleaseApk -and $Apk.Length -ge $MaxBytes) {
            throw "Release APK exceeds 50 MB limit ($SizeMb MB)!"
        }
    }

    $BuildToolsDir = Get-ChildItem "$($env:ANDROID_HOME)\build-tools" -Directory | Sort-Object Name | Select-Object -Last 1
    if ($BuildToolsDir) {
        $ApkSigner = Join-Path $BuildToolsDir.FullName "apksigner.bat"
        $Aapt2 = Join-Path $BuildToolsDir.FullName "aapt2.exe"
        if (Test-Path $ApkSigner) {
            Write-Host "--- Verifying signatures ---"
            & $ApkSigner verify --print-certs $ReleaseApk.FullName
            if ($LASTEXITCODE -ne 0) { throw "Release APK signature invalid" }
            & $ApkSigner verify --print-certs $DebugApk.FullName
            if ($LASTEXITCODE -ne 0) { throw "Debug APK signature invalid" }
        }
        if (Test-Path $Aapt2) {
            Write-Host "--- APK badging summary ---"
            & $Aapt2 dump badging $ReleaseApk.FullName | Select-String -Pattern "^(package:|sdkVersion:|targetSdkVersion:|uses-permission:|application-label:)"
        }
    }

    Write-Host "=== [4/4] Checking connected ADB devices/emulators ==="
    $AdbCmd = Get-Command adb -ErrorAction SilentlyContinue
    if ($AdbCmd) {
        $Devices = (& adb devices) | Select-String -Pattern "^\S+\s+device$"
        if ($Devices.Count -gt 0) {
            Write-Host "Connected device(s) detected: $($Devices.Count)"
            if ($InstallOnDevice) {
                & adb install -r $ReleaseApk.FullName
                & adb shell am start -n vn.droidtune.adb/.MainActivity
                & .\gradlew.bat connectedDebugAndroidTest @GradleArgs
                if ($LASTEXITCODE -ne 0) { throw "connectedDebugAndroidTest failed" }
            } else {
                Write-Host "Pass -InstallOnDevice to install Release APK and run connectedDebugAndroidTest."
            }
        } else {
            Write-Host "No active ADB device/emulator attached (skipping on-device install/androidTest)."
        }
    }

    Write-Host "ALL CHECKS PASSED."
}
finally {
    Pop-Location
}
