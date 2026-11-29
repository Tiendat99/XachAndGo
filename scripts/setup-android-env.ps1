<#
.SYNOPSIS
    Bootstraps a self-contained Android 15 (API 35) + JDK 17 + Gradle 8.9 build & APK test environment
    inside e:\Android\.toolchain (gitignored).
#>
[CmdletBinding()]
param(
    [switch]$SkipLocalKeystore
)

$ErrorActionPreference = "Stop"
$ProgressPreference = "SilentlyContinue"

$RootDir = Split-Path -Parent $PSScriptRoot
$ToolchainDir = Join-Path $RootDir ".toolchain"
$DownloadsDir = Join-Path $ToolchainDir "downloads"
$JdkDir = Join-Path $ToolchainDir "jdk-17"
$SdkDir = Join-Path $ToolchainDir "android-sdk"
$WrapperJar = Join-Path $RootDir "gradle\wrapper\gradle-wrapper.jar"
$WrapperJarSha256 = "498495120a03b9a6ab5d155f5de3c8f0d986a449153702fb80fc80e134484f17"

New-Item -ItemType Directory -Force -Path $ToolchainDir, $DownloadsDir | Out-Null

function Get-FileSha256([string]$Path) {
    return (Get-FileHash -Path $Path -Algorithm SHA256).Hash.ToLowerInvariant()
}

# 1. Portable Temurin JDK 17
$JavaExe = Get-ChildItem -Path $JdkDir -Filter "java.exe" -Recurse -ErrorAction SilentlyContinue | Select-Object -First 1
if (-not $JavaExe) {
    Write-Host "[1/5] Downloading Eclipse Temurin JDK 17 (Windows x64)..."
    $JdkZip = Join-Path $DownloadsDir "temurin-jdk17.zip"
    $JdkUrl = "https://api.adoptium.net/v3/binary/latest/17/ga/windows/x64/jdk/hotspot/normal/eclipse"
    Invoke-WebRequest -Uri $JdkUrl -OutFile $JdkZip -UseBasicParsing
    $ExtractTmp = Join-Path $ToolchainDir "jdk-tmp"
    if (Test-Path $ExtractTmp) { Remove-Item $ExtractTmp -Recurse -Force }
    Expand-Archive -Path $JdkZip -DestinationPath $ExtractTmp -Force
    $Inner = Get-ChildItem -Path $ExtractTmp -Directory | Select-Object -First 1
    if (Test-Path $JdkDir) { Remove-Item $JdkDir -Recurse -Force }
    Move-Item -Path $Inner.FullName -Destination $JdkDir
    Remove-Item $ExtractTmp -Recurse -Force
    $JavaExe = Get-ChildItem -Path $JdkDir -Filter "java.exe" -Recurse | Select-Object -First 1
}
$ResolvedJavaHome = Split-Path -Parent (Split-Path -Parent $JavaExe.FullName)
$env:JAVA_HOME = $ResolvedJavaHome
$env:PATH = "$ResolvedJavaHome\bin;$env:PATH"
Write-Host "[1/5] JDK ready at $ResolvedJavaHome"

# 2. Gradle 8.9 Wrapper JAR (SHA-256 verified)
if (-not (Test-Path $WrapperJar) -or (Get-FileSha256 $WrapperJar) -ne $WrapperJarSha256) {
    Write-Host "[2/5] Downloading Gradle 8.9 wrapper jar..."
    $WrapperUrl = "https://raw.githubusercontent.com/gradle/gradle/v8.9.0/gradle/wrapper/gradle-wrapper.jar"
    try {
        Invoke-WebRequest -Uri $WrapperUrl -OutFile $WrapperJar -UseBasicParsing
    } catch {
        Write-Host "Direct wrapper jar download failed; trying gradle-8.9-bin.zip..."
    }
    if (-not (Test-Path $WrapperJar) -or (Get-FileSha256 $WrapperJar) -ne $WrapperJarSha256) {
        $GradleZip = Join-Path $DownloadsDir "gradle-8.9-bin.zip"
        $GradleZipSha = "d725d707bfabd4dfdc958c624003b3c80accc03f7037b5122c4b1d0ef15cecab"
        Invoke-WebRequest -Uri "https://services.gradle.org/distributions/gradle-8.9-bin.zip" -OutFile $GradleZip -UseBasicParsing
        if ((Get-FileSha256 $GradleZip) -ne $GradleZipSha) {
            throw "gradle-8.9-bin.zip SHA-256 mismatch!"
        }
        $GradleExtract = Join-Path $ToolchainDir "gradle-tmp"
        if (Test-Path $GradleExtract) { Remove-Item $GradleExtract -Recurse -Force }
        Expand-Archive -Path $GradleZip -DestinationPath $GradleExtract -Force
        & (Join-Path $GradleExtract "gradle-8.9\bin\gradle.bat") -p $RootDir wrapper --gradle-version 8.9
        Remove-Item $GradleExtract -Recurse -Force
    }
    if ((Get-FileSha256 $WrapperJar) -ne $WrapperJarSha256) {
        throw "gradle-wrapper.jar SHA-256 verification failed!"
    }
}
Write-Host "[2/5] Gradle wrapper jar verified (SHA-256: $WrapperJarSha256)"

# 3. Android SDK Command-Line Tools
$SdkManager = Join-Path $SdkDir "cmdline-tools\latest\bin\sdkmanager.bat"
if (-not (Test-Path $SdkManager)) {
    Write-Host "[3/5] Downloading Android SDK Command-Line Tools..."
    $CmdZip = Join-Path $DownloadsDir "commandlinetools-win.zip"
    $CandidateUrl = "https://dl.google.com/android/repository/commandlinetools-win-15859902_latest.zip"
    try {
        Invoke-WebRequest -Uri $CandidateUrl -OutFile $CmdZip -UseBasicParsing
    } catch {
        $StudioHtml = (Invoke-WebRequest -Uri "https://developer.android.com/studio" -UseBasicParsing).Content
        if ($StudioHtml -match "https://dl\.google\.com/android/repository/commandlinetools-win-\d+_latest\.zip") {
            Invoke-WebRequest -Uri $Matches[0] -OutFile $CmdZip -UseBasicParsing
        } else {
            throw "Failed to locate Android command-line tools download URL."
        }
    }
    $CmdExtract = Join-Path $ToolchainDir "cmdline-tmp"
    if (Test-Path $CmdExtract) { Remove-Item $CmdExtract -Recurse -Force }
    Expand-Archive -Path $CmdZip -DestinationPath $CmdExtract -Force
    $LatestDir = Join-Path $SdkDir "cmdline-tools\latest"
    New-Item -ItemType Directory -Force -Path (Split-Path -Parent $LatestDir) | Out-Null
    if (Test-Path $LatestDir) { Remove-Item $LatestDir -Recurse -Force }
    $SrcDir = Join-Path $CmdExtract "cmdline-tools"
    if (-not (Test-Path $SrcDir)) {
        $SrcDir = (Get-ChildItem -Path $CmdExtract -Directory | Select-Object -First 1).FullName
    }
    Move-Item -Path $SrcDir -Destination $LatestDir
    Remove-Item $CmdExtract -Recurse -Force
}
Write-Host "[3/5] Android cmdline-tools ready at $SdkDir"

# 4. Install Android Platform 35, Build-Tools 35.0.0, and Platform-Tools (adb)
$env:ANDROID_HOME = $SdkDir
$env:ANDROID_SDK_ROOT = $SdkDir
Write-Host "[4/5] Installing platforms;android-35, build-tools;35.0.0, platform-tools..."
$PrevPref = $ErrorActionPreference
$ErrorActionPreference = "Continue"
(1..20 | ForEach-Object { "y" }) | & $SdkManager --sdk_root="$SdkDir" --licenses | Out-Null
& $SdkManager --sdk_root="$SdkDir" "platform-tools" "platforms;android-35" "build-tools;35.0.0"
$SdkExit = $LASTEXITCODE
$ErrorActionPreference = $PrevPref
if ($SdkExit -ne 0) {
    throw "sdkmanager failed with exit code $SdkExit"
}

$EscapedSdk = $SdkDir.Replace("\", "/")
Set-Content -Path (Join-Path $RootDir "local.properties") -Value "sdk.dir=$EscapedSdk" -Encoding ASCII

# 5. Local gitignored release test keystore
if (-not $SkipLocalKeystore) {
    $KeystoreDir = Join-Path $RootDir "keystore"
    $KeystorePath = Join-Path $KeystoreDir "local-release-test.jks"
    if (-not (Test-Path $KeystorePath)) {
        New-Item -ItemType Directory -Force -Path $KeystoreDir | Out-Null
        Write-Host "[5/5] Generating gitignored local test release keystore..."
        $PrevPrefKt = $ErrorActionPreference
        $ErrorActionPreference = "Continue"
        & "$ResolvedJavaHome\bin\keytool.exe" -genkeypair `
            -v `
            -keystore $KeystorePath `
            -storepass "droidtune-local-test" `
            -alias "droidtune-test" `
            -keypass "droidtune-local-test" `
            -keyalg RSA `
            -keysize 2048 `
            -validity 3650 `
            -dname "CN=DroidTuneVN-LocalTest, OU=QA, O=DroidTuneVN, L=HCM, C=VN"
        $KtExit = $LASTEXITCODE
        $ErrorActionPreference = $PrevPrefKt
        if ($KtExit -ne 0) {
            throw "keytool failed with exit code $KtExit"
        }
    }
}

Write-Host "Setup complete! Run .\scripts\verify-apk.ps1 to test and build Debug + Release APKs."
