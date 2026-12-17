param(
    [string]$Mode = ""
)

$ErrorActionPreference = "Stop"
[Console]::OutputEncoding = [System.Text.Encoding]::UTF8

$RootDir = Split-Path -Parent $PSScriptRoot
Set-Location $RootDir

$versionFile = Join-Path $RootDir "version-info.json"
if (-not (Test-Path $versionFile)) {
    Write-Host "[ERROR] version-info.json not found." -ForegroundColor Red
    exit 1
}

$versionInfo = Get-Content -Raw -Encoding UTF8 $versionFile | ConvertFrom-Json
$debugVer = if ($versionInfo.debugVersion) { [string]$versionInfo.debugVersion } else { "1.0.0-debug" }
$releaseVer = if ($versionInfo.releaseVersion) { [string]$versionInfo.releaseVersion } else { "1.0.0" }

$distDir = Join-Path $RootDir "dist"
if (-not (Test-Path $distDir)) {
    New-Item -ItemType Directory -Path $distDir | Out-Null
}

Write-Host "========================================================" -ForegroundColor Cyan
Write-Host "  nbanbe APK Build & Release Script" -ForegroundColor Cyan
Write-Host "  Debug Version   : $debugVer"
Write-Host "  Release Version : $releaseVer"
Write-Host "  Target ABI      : arm64-v8a"
Write-Host "========================================================" -ForegroundColor Cyan
Write-Host ""

$isInteractive = [string]::IsNullOrWhiteSpace($Mode)
$choice = $Mode.Trim().ToLowerInvariant()

if ($isInteractive) {
    Write-Host "  [1] Build Debug APK"
    Write-Host "  [2] Build Release APK"
    Write-Host "  [3] Build Debug + Release APKs"
    Write-Host "  [0] Exit"
    Write-Host ""
    $choice = (Read-Host "Select an option (1/2/3/0)").Trim().ToLowerInvariant()
}

$gradlew = Join-Path $RootDir "gradlew.bat"
$debugSrc = Join-Path $RootDir "app\build\outputs\apk\debug\app-debug.apk"
$releaseSrc = Join-Path $RootDir "app\build\outputs\apk\release\app-release.apk"
$debugDst = Join-Path $distDir "nbanbe-$debugVer.apk"
$releaseDst = Join-Path $distDir "nbanbe-$releaseVer-release.apk"

function Copy-ApkArtifact([string]$src, [string]$dst, [string]$label) {
    if (-not (Test-Path $src)) {
        Write-Host "[ERROR] $label APK not found: $src" -ForegroundColor Red
        exit 1
    }
    Copy-Item -Path $src -Destination $dst -Force
    $sizeMb = [Math]::Round((Get-Item $dst).Length / 1MB, 2)
    Write-Host "[OK] $label APK created: $dst ($sizeMb MB)" -ForegroundColor Green
}

$lastApk = ""

switch ($choice) {
    "0" {
        exit 0
    }
    { $_ -in @("1", "debug") } {
        Write-Host ""
        Write-Host "[BUILD] Building Debug APK (arm64-v8a)..." -ForegroundColor Yellow
        & $gradlew :app:assembleDebug "-PabiFilter=arm64-v8a" --no-daemon
        if ($LASTEXITCODE -ne 0) {
            Write-Host "[ERROR] Debug build failed." -ForegroundColor Red
            exit $LASTEXITCODE
        }
        Copy-ApkArtifact $debugSrc $debugDst "Debug"
        $lastApk = $debugDst
    }
    { $_ -in @("2", "release") } {
        Write-Host ""
        Write-Host "[BUILD] Building Release APK (arm64-v8a)..." -ForegroundColor Yellow
        & $gradlew :app:assembleRelease "-PabiFilter=arm64-v8a" --no-daemon
        if ($LASTEXITCODE -ne 0) {
            Write-Host "[ERROR] Release build failed." -ForegroundColor Red
            exit $LASTEXITCODE
        }
        Copy-ApkArtifact $releaseSrc $releaseDst "Release"
        $lastApk = $releaseDst
    }
    { $_ -in @("3", "both") } {
        Write-Host ""
        Write-Host "[BUILD] Building Debug + Release APKs (arm64-v8a)..." -ForegroundColor Yellow
        & $gradlew :app:assembleDebug :app:assembleRelease "-PabiFilter=arm64-v8a" --no-daemon
        if ($LASTEXITCODE -ne 0) {
            Write-Host "[ERROR] Build failed." -ForegroundColor Red
            exit $LASTEXITCODE
        }
        Copy-ApkArtifact $debugSrc $debugDst "Debug"
        Copy-ApkArtifact $releaseSrc $releaseDst "Release"
        $lastApk = $releaseDst
    }
    default {
        Write-Host "[ERROR] Invalid selection: $choice" -ForegroundColor Red
        exit 1
    }
}

if ($isInteractive -and -not [string]::IsNullOrWhiteSpace($lastApk)) {
    Write-Host ""
    $doInstall = (Read-Host "Install to connected Android device? ($lastApk) [y/N]").Trim().ToLowerInvariant()
    if ($doInstall -eq "y") {
        Write-Host "[ADB] Installing APK..." -ForegroundColor Yellow
        & adb install -r $lastApk
        if ($LASTEXITCODE -ne 0) {
            Write-Host "[WARN] ADB install failed. Check USB debugging connection." -ForegroundColor Yellow
        } else {
            Write-Host "[OK] Installed successfully!" -ForegroundColor Green
        }
    }
}

Write-Host ""
Write-Host "Done. Output directory: $distDir" -ForegroundColor Cyan
exit 0
