@echo off
cd /d "%~dp0"
rem Create / repair the MusicHub shortcut, then open the app
powershell -NoProfile -ExecutionPolicy Bypass -File "tools\make_shortcut.ps1" -Quiet >nul 2>&1
start "" "app\MusicHub.exe"
