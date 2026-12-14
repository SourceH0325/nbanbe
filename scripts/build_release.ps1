param(
    [string]$Mode = ""
)

$ErrorActionPreference = "Stop"
[Console]::OutputEncoding = [System.Text.Encoding]::UTF8

$RootDir = Split-Path -Parent $PSScriptRoot
Set-Location $RootDir

$versionFile = Join-Path $RootDir "version-info.json"
if (-not (Test-Path $versionFile)) {
    Write-Host "[ERROR] version-info.json 파일을 찾을 수 없습니다." -ForegroundColor Red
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
Write-Host "  nbanbe APK 빌드 및 배포 스크립트" -ForegroundColor Cyan
Write-Host "  Debug 버전   : $debugVer"
Write-Host "  Release 버전 : $releaseVer"
Write-Host "========================================================" -ForegroundColor Cyan
Write-Host ""

$isInteractive = [string]::IsNullOrWhiteSpace($Mode)
$choice = $Mode.Trim().ToLowerInvariant()

if ($isInteractive) {
    Write-Host "  [1] Debug APK 빌드"
    Write-Host "  [2] Release APK 빌드"
    Write-Host "  [3] Debug + Release 모두 빌드"
    Write-Host "  [0] 종료"
    Write-Host ""
    $choice = (Read-Host "원하는 작업을 선택하세요 (1/2/3/0)").Trim().ToLowerInvariant()
}

$gradlew = Join-Path $RootDir "gradlew.bat"
$debugSrc = Join-Path $RootDir "app\build\outputs\apk\debug\app-debug.apk"
$releaseSrc = Join-Path $RootDir "app\build\outputs\apk\release\app-release.apk"
$debugDst = Join-Path $distDir "nbanbe-$debugVer.apk"
$releaseDst = Join-Path $distDir "nbanbe-$releaseVer-release.apk"

function Copy-ApkArtifact([string]$src, [string]$dst, [string]$label) {
    if (-not (Test-Path $src)) {
        Write-Host "[ERROR] $label APK 파일을 찾을 수 없습니다: $src" -ForegroundColor Red
        exit 1
    }
    Copy-Item -Path $src -Destination $dst -Force
    $sizeMb = [Math]::Round((Get-Item $dst).Length / 1MB, 2)
    Write-Host "[OK] $label APK 생성 완료: $dst ($sizeMb MB)" -ForegroundColor Green
}

$lastApk = ""

switch ($choice) {
    "0" {
        exit 0
    }
    { $_ -in @("1", "debug") } {
        Write-Host ""
        Write-Host "[BUILD] Debug APK 빌드 중..." -ForegroundColor Yellow
        & $gradlew :app:assembleDebug --no-daemon
        if ($LASTEXITCODE -ne 0) {
            Write-Host "[ERROR] Debug 빌드에 실패했습니다." -ForegroundColor Red
            exit $LASTEXITCODE
        }
        Copy-ApkArtifact $debugSrc $debugDst "Debug"
        $lastApk = $debugDst
    }
    { $_ -in @("2", "release") } {
        Write-Host ""
        Write-Host "[BUILD] Release APK 빌드 중..." -ForegroundColor Yellow
        & $gradlew :app:assembleRelease --no-daemon
        if ($LASTEXITCODE -ne 0) {
            Write-Host "[ERROR] Release 빌드에 실패했습니다." -ForegroundColor Red
            exit $LASTEXITCODE
        }
        Copy-ApkArtifact $releaseSrc $releaseDst "Release"
        $lastApk = $releaseDst
    }
    { $_ -in @("3", "both") } {
        Write-Host ""
        Write-Host "[BUILD] Debug + Release APK 모두 빌드 중..." -ForegroundColor Yellow
        & $gradlew :app:assembleDebug :app:assembleRelease --no-daemon
        if ($LASTEXITCODE -ne 0) {
            Write-Host "[ERROR] 빌드에 실패했습니다." -ForegroundColor Red
            exit $LASTEXITCODE
        }
        Copy-ApkArtifact $debugSrc $debugDst "Debug"
        Copy-ApkArtifact $releaseSrc $releaseDst "Release"
        $lastApk = $releaseDst
    }
    default {
        Write-Host "[ERROR] 잘못된 선택입니다: $choice" -ForegroundColor Red
        exit 1
    }
}

if ($isInteractive -and -not [string]::IsNullOrWhiteSpace($lastApk)) {
    Write-Host ""
    $doInstall = (Read-Host "연결된 Android 기기에 설치할까요? ($lastApk) [y/N]").Trim().ToLowerInvariant()
    if ($doInstall -eq "y") {
        Write-Host "[ADB] 기기에 설치 중..." -ForegroundColor Yellow
        & adb install -r $lastApk
        if ($LASTEXITCODE -ne 0) {
            Write-Host "[WARN] ADB 설치 실패. USB 디버깅 연결을 확인하세요." -ForegroundColor Yellow
        } else {
            Write-Host "[OK] 기기 설치 완료!" -ForegroundColor Green
        }
    }
}

Write-Host ""
Write-Host "모든 작업이 완료되었습니다. 출력 폴더: $distDir" -ForegroundColor Cyan
exit 0
