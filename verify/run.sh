#!/bin/bash
# Installs the signed release on the emulator, starts it, and checks it stays up.
APK=verify/Forge-v2.5.0.apk
adb install -r "$APK" && echo "PASS install" || { echo "FAIL install"; exit 1; }
adb shell dumpsys package com.forge.app | grep -E "versionName|versionCode" | head -2
adb shell am start -n com.forge.app/.SplashActivity || adb shell monkey -p com.forge.app -c android.intent.category.LAUNCHER 1
sleep 15
pid=$(adb shell pidof com.forge.app | tr -d '\r')
[ -n "$pid" ] && echo "PASS running pid $pid" || echo "FAIL not running"
adb exec-out screencap -p > verify/launched.png
adb logcat -d -b crash | tail -20
