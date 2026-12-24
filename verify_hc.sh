#!/usr/bin/env bash
# Health Connect and Fuel on an Android 14 emulator: the permission screens, the export read back, Fuel's speed.
set -u
PKG=com.forge.app
OUT=smoke-out; mkdir -p "$OUT"; REPORT="$OUT/report.txt"; : > "$REPORT"
note() { echo "$*" | tee -a "$REPORT"; }
shot() { adb exec-out screencap -p > "$OUT/$1.png"; }
dump() { adb shell rm -f /sdcard/ui.xml; adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1; adb exec-out cat /sdcard/ui.xml > "$OUT/ui.xml" 2>/dev/null; }
find() { dump; python3 scripts/find_node.py "$OUT/ui.xml" "$1" "$2" "${3:-0}"; }
tap() { local xy; xy=$(find "$1" "$2" "${3:-0}"); if [ -z "$xy" ]; then note "MISSING  $1=$2"; return 1; fi; adb shell input tap $xy; sleep 2; }
has() { [ -n "$(find "$1" "$2")" ]; }

sleep 30
adb install -r android/app/build/outputs/apk/debug/app-debug.apk
adb shell pm grant $PKG android.permission.POST_NOTIFICATIONS 2>/dev/null | tail -1 | tee -a "$REPORT"
adb install -r -g android/app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk | tail -1 | tee -a "$REPORT"
adb logcat -c

# 1. Forge's own Health Connect screen, then Health Connect's permission sheet
adb shell am start -n $PKG/.health.HealthConnectActivity >/dev/null; sleep 4; shot 01_forge_hc_screen
has text "Allow in Health Connect" && note "PASS     Forge's Health Connect screen" || note "FAIL     Forge's Health Connect screen"
tap text "Allow in Health Connect"; sleep 4; shot 02a_hc_first_screen
# Health Connect's own first-run screen on a fresh phone
if has text "Get started"; then tap text "Get started"; sleep 3; fi
shot 02_hc_permission_sheet
dump; grep -o 'text="[^"]*"' "$OUT/ui.xml" | head -30 >> "$REPORT"
if grep -q -i "nutrition" "$OUT/ui.xml"; then note "PASS     Health Connect's permission sheet lists nutrition"; else note "FAIL     no permission sheet"; fi
tap text "Allow all"; sleep 2; shot 02b_allow_all
tap text "Allow"; sleep 4; shot 03_after_allow
note "toast/after: $(adb shell dumpsys package $PKG | grep -c 'health.WRITE.*granted=true') write permissions granted by the sheet"
adb shell dumpsys package $PKG | grep -i "health" | head -20 >> "$REPORT"

# 2. Make sure everything is granted for the export test (read permissions exist only in this debug build)
for p in WRITE_NUTRITION WRITE_EXERCISE WRITE_WEIGHT READ_NUTRITION READ_EXERCISE READ_WEIGHT; do
  adb shell pm grant $PKG android.permission.health.$p 2>&1 | tee -a "$REPORT"
done
adb shell am force-stop $PKG

# 3. The export, read back from Health Connect, and Fuel against the real models
KEYARG=""
if [ -n "${GEMINI_KEY:-}" ]; then KEYARG="-e geminiKey $GEMINI_KEY"; note "KEY      present (${#GEMINI_KEY} chars)"; else note "KEY      none: Fuel timing skipped"; fi
adb shell am instrument -w -e class com.forge.app.HealthExportTest $KEYARG \
  $PKG.test/androidx.test.runner.AndroidJUnitRunner > "$OUT/instrument.txt" 2>&1
grep -v -i "key" "$OUT/instrument.txt" | tail -40 >> "$REPORT"
adb logcat -d -s HCTEST:I | tee -a "$REPORT" > /dev/null
grep -q "OK (" "$OUT/instrument.txt" && note "PASS     export test" || note "FAIL     export test"

# 4. Settings shows the card
adb shell am start -n $PKG/.SplashActivity >/dev/null; sleep 10
if has id btn_onboarding_next; then tap id btn_onboarding_next; tap id btn_onboarding_skip; sleep 5; fi
if tap id btn_settings; then
  for i in 1 2 3 4 5 6 7 8; do has text "Send to Health Connect" && break; adb shell input swipe 540 1700 540 900 300; sleep 1; done
  shot 04_settings_hc
  has text "Send to Health Connect" && note "PASS     Settings card" || note "FAIL     Settings card"
  tap text "Send now"; sleep 3; shot 05_send_now
fi
adb logcat -d -b crash > "$OUT/crash.txt"
[ -s "$OUT/crash.txt" ] && note "CRASH    see crash.txt" || note "PASS     no crashes"
