#!/usr/bin/env bash
# The 3D exercise view on an Android 14 emulator: download, draw, a mistake, the other body.
set -u
PKG=com.forge.app
OUT=smoke-out; mkdir -p "$OUT"; REPORT="$OUT/report.txt"; : > "$REPORT"
note() { echo "$*" | tee -a "$REPORT"; }
shot() { adb exec-out screencap -p > "$OUT/$1.png"; }
dump() { adb shell rm -f /sdcard/ui.xml; adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1; adb exec-out cat /sdcard/ui.xml > "$OUT/ui.xml" 2>/dev/null; }
find() { dump; python3 scripts/find_node.py "$OUT/ui.xml" "$1" "$2" "${3:-0}"; }
# The emulator's launcher sometimes says it isn't responding over the app: wait for it
calm() { for i in 1 2 3; do dump; grep -q "isn't responding" "$OUT/ui.xml" || return 0; xy=$(python3 scripts/find_node.py "$OUT/ui.xml" text "Wait" 0); [ -n "$xy" ] && adb shell input tap $xy; sleep 2; done; }
tap() { calm; local xy; xy=$(find "$1" "$2" "${3:-0}"); if [ -z "$xy" ]; then note "MISSING  $1=$2"; return 1; fi; adb shell input tap $xy; sleep 2; }
has() { [ -n "$(find "$1" "$2")" ]; }

adb shell settings put global hide_error_dialogs 1 2>/dev/null
sleep 45
adb install -r -g android/app/build/outputs/apk/debug/app-debug.apk | tail -1 | tee -a "$REPORT"
adb logcat -c
(adb logcat -v time > "$OUT/logcat.txt" 2>/dev/null &)
adb shell am start -n $PKG/.SplashActivity >/dev/null; sleep 12
for i in 1 2 3; do tap text "Wait" >/dev/null 2>&1 || break; sleep 2; done
if has id btn_onboarding_next; then tap id btn_onboarding_next; tap id btn_onboarding_skip; sleep 5; fi
# Gym opens from its tile on Today
for i in 1 2 3 4 5 6; do calm; has id card_gym_link && break; adb shell input swipe 540 1800 540 700 300; sleep 1; done
tap id card_gym_link; sleep 3
tap id tab_gym_explore; sleep 2
sleep 6; shot 00_explore_list
tap id et_explore_search && adb shell input text "bench%spress"; sleep 8
adb shell input keyevent KEYCODE_BACK; sleep 6
shot 01_search_thumbs
tap id et_explore_search; adb shell input keyevent KEYCODE_MOVE_END; for i in $(seq 1 20); do adb shell input keyevent KEYCODE_DEL; done
adb shell input text "dumbbell%sincline%sbench%spress"; sleep 4
tap text "Dumbbell Incline Bench Press"; sleep 3
for i in $(seq 1 12); do sleep 5; has text "Loading the 3D model…" || break; done
sleep 4; shot 02_summary_3d
tap text "How to"; sleep 3
for i in $(seq 1 12); do sleep 5; has text "Loading the 3D model…" || break; done
sleep 4; shot 03_howto_3d
has text "Drag to turn, pinch to zoom. Summary has the muscles and the common mistakes." && note "PASS     How to plays the 3D model" || note "FAIL     How to has no 3D"
adb shell input swipe 540 1600 540 700 300; sleep 2; shot 04_howto_scrolled
adb logcat -d | grep -i "ExercisePlayer\|GLES\|AndroidRuntime\|FATAL" | head -40 >> "$REPORT"
adb logcat -d -b crash > "$OUT/crash.txt"
[ -s "$OUT/crash.txt" ] && note "CRASH    see crash.txt" || note "PASS     no crashes"
