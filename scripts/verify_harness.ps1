param(
    [switch]$StaticOnly
)

$ErrorActionPreference = "Stop"
$root = Split-Path -Parent $PSScriptRoot
Set-Location $root

Write-Host "========================================================"
Write-Host "  nbanbe 개발 하네스 자동 검증 (Static Guard + Build)"
Write-Host "========================================================"
Write-Host ""

Write-Host "[1/3] JSON 설정 파일 유효성 검사..."
$versionInfo = Get-Content -Raw "version-info.json" | ConvertFrom-Json
if (-not $versionInfo.versionName -or -not $versionInfo.debugVersion -or -not $versionInfo.releaseVersion) {
    throw "version-info.json 필수 키(versionName/debugVersion/releaseVersion) 누락"
}
$manifest = Get-Content -Raw "app\src\main\assets\extensions\yt_customizer\manifest.json" | ConvertFrom-Json
if (-not $manifest.version) {
    throw "yt_customizer/manifest.json version 누락"
}
Write-Host "  - version-info.json OK (debug=$($versionInfo.debugVersion), release=$($versionInfo.releaseVersion))"
Write-Host "  - yt_customizer manifest.json OK (v$($manifest.version))"

Write-Host ""
Write-Host "[2/3] 프로젝트 불변 규칙(안티패턴) 정적 검사..."
$errors = @()

$contentJs = Get-Content -Raw "app\src\main\assets\extensions\yt_customizer\content.js"
$bgJs      = Get-Content -Raw "app\src\main\assets\extensions\yt_customizer\background.js"
$css       = Get-Content -Raw "app\src\main\assets\extensions\yt_customizer\styles.css"
$browserKt = Get-Content -Raw "app\src\main\java\com\example\nbanbe\ui\BrowserScreen.kt"
$appKt     = Get-Content -Raw "app\src\main\java\com\example\nbanbe\NbanbeApplication.kt"

if ($contentJs -match 'origMediaPause\.apply\(') {
    $errors += "[content.js] origMediaPause.apply() 금지 (Xray 오류 유발 -> .call(this) 사용)"
}
if ($contentJs -match 'removeProperty\([''"](width|height)[''"]\)') {
    $errors += "[content.js] video width/height removeProperty 금지 (0px 붕괴 유발)"
}
if ($bgJs -match 'types\s*:\s*\[[^\]]*[''"]fetch[''"]') {
    $errors += "[background.js] webRequest types에 fetch 금지 (Firefox/GeckoView는 xmlhttprequest 사용)"
}
$cssNoComments = [regex]::Replace($css, '/\*[\s\S]*?\*/', '')
if ($cssNoComments -match ':has\(') {
    $errors += "[styles.css] :has() 셀렉터 금지 (Stylo 성능 저하 유발)"
}
if ($browserKt -match 'setZOrderMediaOverlay') {
    $errors += "[BrowserScreen.kt] 동적 setZOrderMediaOverlay 호출 금지 (SurfaceView 검은화면 유발)"
}
if ($appKt -notmatch 'getProcessName\(\)\s*!=\s*packageName') {
    $errors += "[NbanbeApplication.kt] 자식 프로세스 초기화 가드 누락"
}

if ($errors.Count -gt 0) {
    foreach ($err in $errors) {
        Write-Host "  [ERROR] $err" -ForegroundColor Red
    }
    Write-Host "[FAIL] 정적 규칙 검사 실패! AGENTS.md 규칙을 확인하세요." -ForegroundColor Red
    exit 1
}
Write-Host "  - 모든 정적 가드 규칙 통과 (0 errors)"

if ($StaticOnly) {
    Write-Host ""
    Write-Host "[3/3] -StaticOnly 옵션으로 Gradle 빌드를 생략했습니다."
    Write-Host "[PASS] 정적 하네스 검증 완료!" -ForegroundColor Green
    exit 0
}

Write-Host ""
Write-Host "[3/3] Gradle Debug 빌드 검증 중..."
& ".\gradlew.bat" ":app:assembleDebug" "--no-daemon"
if ($LASTEXITCODE -ne 0) {
    Write-Host "[FAIL] Gradle 빌드 실패!" -ForegroundColor Red
    exit 1
}

Write-Host ""
Write-Host "========================================================"
Write-Host "  [PASS] 모든 하네스 검증 및 디버그 빌드 통과!" -ForegroundColor Green
Write-Host "========================================================"
exit 0
