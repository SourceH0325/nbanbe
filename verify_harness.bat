@echo off
chcp 65001 >nul
cd /d "%~dp0"

if /i "%~1"=="--static-only" (
    powershell -NoProfile -ExecutionPolicy Bypass -File "scripts\verify_harness.ps1" -StaticOnly
) else (
    powershell -NoProfile -ExecutionPolicy Bypass -File "scripts\verify_harness.ps1"
)
exit /b %errorlevel%
