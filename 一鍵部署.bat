@echo off
chcp 65001 >nul
cd /d "%~dp0"
setlocal

set "AUTO_MODE=0"
if /i "%~1"=="--auto" set "AUTO_MODE=1"
if /i "%~1"=="-Auto" set "AUTO_MODE=1"

set "PS=powershell -NoProfile -ExecutionPolicy Bypass -File tools\deploy.ps1"

if "%AUTO_MODE%"=="0" (
    %PS% -AskVersion
    if errorlevel 1 (
        pause
        exit /b 1
    )
)

echo [1/4] 編譯 v0.49.0+ 獨立模組 (gradlew.bat build) ...
call gradlew.bat build
if errorlevel 1 (
    %PS% -BuildFailed
    if "%AUTO_MODE%"=="0" pause
    exit /b 1
)

echo [清理] 移除桌面舊版本部署產物（保留 .lnk 捷徑、1.20.1 與 backups）...
del /q /f "%USERPROFILE%\Desktop\ProvingGrounds_26.3_Client_*.zip" >nul 2>nul
del /q /f "%USERPROFILE%\Desktop\ProvingGrounds_26.3_Client-*.zip" >nul 2>nul
del /q /f "%USERPROFILE%\Desktop\provinggrounds-*.zip" >nul 2>nul
del /q /f "%USERPROFILE%\Desktop\provinggrounds-*.jar" >nul 2>nul
del /q /f "%USERPROFILE%\Desktop\ProvingGrounds_*更新內容*.txt" >nul 2>nul

if "%AUTO_MODE%"=="1" (
    %PS% -SkipServer
    exit /b %errorlevel%
)

%PS%
if errorlevel 1 (
    pause
    exit /b 1
)
pause
