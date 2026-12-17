# Installation Guide

## Android Smartphone (Android 10+)
1. Build or install the APK:
   ```bash
   ./gradlew :app:assembleDebug
   ```
   Output: `app/build/outputs/apk/debug/app-debug.apk`.
2. Launch **AuraCast** on your phone.
3. Optional Remote Control: In **Home -> Enable Remote Control Access**, enable **AuraCast** in Android Accessibility Settings to allow authorized mouse/keyboard gestures from Windows.

## Windows 10 / 11 Desktop
1. On a Windows machine with **.NET 10 SDK** installed, run:
   ```powershell
   powershell -ExecutionPolicy Bypass -File scripts/build-windows.ps1
   ```
2. To build an end-user installer without requiring .NET SDK on target PCs, open `scripts/auracast-setup.iss` in **Inno Setup 6** and compile `AuraCast-Setup-1.0.0-win-x64.exe`.
3. For USB mode, install Android Platform Tools (`adb.exe`) and ensure **USB Debugging** is enabled in Android Developer Options.
