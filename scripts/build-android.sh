#!/usr/bin/env bash
set -euo pipefail

./gradlew :app:testDebugUnitTest :app:assembleDebug
echo "Android APK generated at app/build/outputs/apk/debug/app-debug.apk"
