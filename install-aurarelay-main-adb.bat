@echo off
title AuraRelay Main - USB ADB Installer
echo ============================================================
echo     AuraRelay MAIN (Receiver) APK - USB ADB Installer
echo ============================================================
echo.
set ADB="C:\Users\DELL\AppData\Local\Android\Sdk\platform-tools\adb.exe"
set APK="C:\Users\DELL\WebDevPractice\chrome\APKs-For-Release\AuraRelay-Main-v1.0.0.apk"

if not exist %APK% (
    echo [!] APK nahi mila: %APK%
    pause
    exit /b 1
)

%ADB% devices
%ADB% get-state >nul 2>&1
if %ERRORLEVEL% NEQ 0 (
    echo [!] USB Debugging ke sath phone connect karein aur Allow dabayein.
    pause
    exit /b 1
)

echo [*] Installing AuraRelay-Main-v1.0.0.apk...
%ADB% install -r %APK%

if %ERRORLEVEL% EQU 0 (
    echo [SUCCESS] AuraRelay Main Receiver install ho gaya!
) else (
    echo [!] Install fail hua. Purana version uninstall karke dubara try karein.
)
pause
