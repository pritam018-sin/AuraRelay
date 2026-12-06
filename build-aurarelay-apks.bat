@echo off
title AuraRelay - Build Main & Spare Release APKs
echo ============================================================
echo        AuraRelay APK Builder (Main + Spare Release)
echo ============================================================
echo.

cd /d "%~dp0"

findstr /C:"aurarelay-placeholder-replace-me" "app\google-services.json" >nul
if %ERRORLEVEL% EQU 0 (
    echo [WARNING] Abhi app\google-services.json me PLACEHOLDER file hai!
    echo           Cloud sync/Login tabhi chalega jab aap Firebase se apna
    echo           real google-services.json download karke replace karenge:
    echo           Target: %~dp0app\google-services.json
    echo.
    choice /M "Kya phir bhi build continue karna hai"
    if errorlevel 2 exit /b
)

set "JAVA_HOME=C:\Program Files\Microsoft\jdk-17.0.21.21-hotspot"
echo [*] Building signed Receiver (Main Phone) & Spare Phone APKs...
call .\gradlew.bat assembleReceiverRelease assembleSpareRelease --no-daemon

if %ERRORLEVEL% NEQ 0 (
    echo.
    echo [ERROR] Build fail hua. Upar error message dekhein.
    pause
    exit /b 1
)

if not exist "..\APKs-For-Release" mkdir "..\APKs-For-Release"
copy /Y "app\build\outputs\apk\receiver\release\app-receiver-release.apk" "..\APKs-For-Release\AuraRelay-Main-v1.0.0.apk" >nul
copy /Y "app\build\outputs\apk\spare\release\app-spare-release.apk" "..\APKs-For-Release\AuraRelay-Spare-v1.0.0.apk" >nul

echo.
echo ============================================================
echo [SUCCESS] Dono APKs ban kar ready hain:
echo  1) APKs-For-Release\AuraRelay-Main-v1.0.0.apk   (Daily Main Phone - No SMS perms)
echo  2) APKs-For-Release\AuraRelay-Spare-v1.0.0.apk  (Spare SIM Phone - Full SMS Relay)
echo ============================================================
pause
