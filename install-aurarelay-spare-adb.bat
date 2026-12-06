@echo off
title AuraRelay Spare - Clean USB ADB Installer (Unlocks SMS Permission)
echo ============================================================
echo   AuraRelay SPARE APK - Clean USB ADB Installer
echo ============================================================
echo.
set ADB="C:\Users\DELL\AppData\Local\Android\Sdk\platform-tools\adb.exe"
set APK="C:\Users\DELL\WebDevPractice\chrome\APKs-For-Release\AuraRelay-Spare-v1.0.0.apk"

if not exist %APK% (
    echo [!] APK nahi mila: %APK%
    pause
    exit /b 1
)

echo [*] Checking connected USB Android phone...
%ADB% devices
%ADB% get-state >nul 2>&1
if %ERRORLEVEL% NEQ 0 (
    echo.
    echo [!] Koi Android phone USB Debugging ke sath connected nahi mila.
    echo.
    echo Steps:
    echo  1. Spare Phone ko USB cable se PC me lagayein.
    echo  2. Settings - About Phone - Build Number par 7 baar tap karein.
    echo  3. Settings - Developer Options - USB Debugging ON karein.
    echo     (Xiaomi/MIUI par "Install via USB" aur "USB debugging (Security settings)" bhi ON karein.)
    echo  4. Phone screen par "Allow USB debugging?" me Allow dabayein.
    echo  5. Phir is file ko dubara double-click karein.
    echo.
    pause
    exit /b 1
)

echo.
echo [*] Purani restricted install hata kar fresh ADB install kar rahe hain...
%ADB% uninstall com.aura.relay >nul 2>&1
%ADB% install %APK%

if %ERRORLEVEL% EQU 0 (
    echo.
    echo [SUCCESS] AuraRelay Spare fresh install ho gaya!
    echo Ab phone par app khol kar Sign In karein aur Grant button dabayein.
    echo SMS permission popup bina Restricted Settings block ke aayega!
) else (
    echo.
    echo [!] Install fail hua.
    echo Xiaomi/MIUI par Developer Options me "Install via USB" ON karke dubara chalayein.
)
echo.
pause
