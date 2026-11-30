@echo off
cd /d "%~dp0"
set "PS=powershell -NoProfile -ExecutionPolicy Bypass -File tools\deploy.ps1"
%PS% -AskVersion
if errorlevel 1 (
    pause
    exit /b 1
)
echo [1/4] gradlew build ...
call gradlew.bat build
if errorlevel 1 (
    %PS% -BuildFailed
    pause
    exit /b 1
)
%PS%
pause
