#!/usr/bin/env bash
# Drives the debug build on an emulator and records what actually happens:
# screenshots, a pass/fail report, crash logs and notification state.
set -u
PKG=com.forge.app
OUT=smoke-out
mkdir -p "$OUT"
REPORT="$OUT/report.txt"
: > "$REPORT"

note()  { echo "$*" | tee -a "$REPORT"; }
shot()  { adb exec-out screencap -p > "$OUT/$1.png"; }
dump()  {
  for i in 1 2 3; do
    adb shell am broadcast -a android.intent.action.CLOSE_SYSTEM_DIALOGS >/dev/null 2>&1
    adb shell rm -f /sdcard/ui.xml
    adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1
    adb exec-out cat /sdcard/ui.xml > "$OUT/ui.xml" 2>/dev/null
    grep -q "<hierarchy" "$OUT/ui.xml" && return 0
    sleep 3
  done
}
find()  { dump; python3 scripts/find_node.py "$OUT/ui.xml" "$1" "$2" "${3:-0}"; }
tap()   {
  local xy; xy=$(find "$1" "$2" "${3:-0}")
  if [ -z "$xy" ]; then note "MISSING  $1=$2"; return 1; fi
  adb shell input tap $xy; sleep 2; return 0
}
has()   { [ -n "$(find "$1" "$2")" ]; }
alive() {
  if [ -n "$(adb shell pidof $PKG | tr -d '\r')" ]; then note "ALIVE    after: $1"; else note "CRASHED  after: $1"; adb logcat -d -b crash > "$OUT/crash_after_${2}.txt"; adb shell am start -n $PKG/.SplashActivity >/dev/null; sleep 6; fi
}
text_of() { dump; python3 - "$OUT/ui.xml" "$1" <<'PY'
import sys, xml.etree.ElementTree as ET
try:
    for n in ET.parse(sys.argv[1]).getroot().iter("node"):
        if n.get("resource-id", "").endswith(":id/" + sys.argv[2]):
            print(n.get("text", "")); break
except Exception:
    pass
PY
}


adb logcat -c
sleep 30
adb install -r -g android/app/build/outputs/apk/debug/app-debug.apk | tail -1 | tee -a "$REPORT"
adb shell am start -n $PKG/.SplashActivity >/dev/null; sleep 12
for i in 1 2 3; do tap text "Wait" >/dev/null 2>&1 || break; sleep 2; done
has id btn_onboarding_next && { tap id btn_onboarding_next; sleep 1; tap id btn_onboarding_skip; sleep 5; }
shot tt_00_today; alive "launch" launch
for i in 1 2 3 4; do has id card_plan_link && break; adb shell input swipe 500 1700 500 900 300; sleep 1; done
adb shell input swipe 500 1500 500 1100 300; sleep 1
shot tt_01_tiles
if has id card_alarm_link; then note "PASS     tiles drawn"; else note "FAIL     tiles"; fi
# Light the Focus tile: start a session, back to Today
tap id nav_focus; sleep 2
tap id btn_focus_start; sleep 3
tap id nav_today; sleep 2
for i in 1 2 3 4; do has id card_plan_link && break; adb shell input swipe 500 1700 500 900 300; sleep 1; done
adb shell input swipe 500 1500 500 1100 300; sleep 1
shot tt_02_tiles_live; alive "focus live" focuslive
# A running countdown keeps the screen from ever going idle, which stops uiautomator finding anything: end it
adb shell am force-stop $PKG; sleep 2
adb shell am start -n $PKG/.SplashActivity >/dev/null; sleep 10
for i in 1 2 3; do tap text "Wait" >/dev/null 2>&1 || break; sleep 2; done
# Rank: no sync or app cards at the bottom
tap id nav_progress; sleep 2
for i in 1 2 3 4 5 6 7 8; do adb shell input swipe 500 1800 500 500 300; sleep 1; done
shot tt_03_rank_bottom
if has id btn_check_update || has text "Sync across devices"; then note "FAIL     Rank still shows the sync and app cards"; else note "PASS     Rank no longer repeats the sync and app cards"; fi
# Settings has them
tap id nav_today; sleep 2; adb shell input swipe 500 600 500 1800 300; sleep 1
tap id btn_settings; sleep 2; shot tt_04_settings
for i in 1 2 3 4 5 6 7 8 9 10; do has id btn_check_update && break; adb shell input swipe 500 1800 500 500 300; sleep 1; done
shot tt_05_settings_app
if has id btn_check_update; then note "PASS     Settings has Check for updates"; else note "FAIL     no Check for updates in Settings"; fi
for i in 1 2 3; do has text "Lock screen Now Bar" && break; adb shell input swipe 500 1500 500 1150 300; sleep 1; done
if has text "Lock screen Now Bar"; then note "PASS     Settings has the Now Bar card"; else note "FAIL     no Now Bar card in Settings"; fi
adb shell input keyevent KEYCODE_BACK; sleep 2
# Form check is in the Gym
for i in 1 2 3 4; do has id card_gym_link && break; adb shell input swipe 500 1700 500 900 300; sleep 1; done
tap id card_gym_link; sleep 3; tap id tab_gym_train; sleep 2
if has id btn_form_check; then note "PASS     Gym has Check my form"; else note "FAIL     no Check my form"; fi
tap id btn_form_check; sleep 25; shot tt_06_form_check; alive "form check" formcheck
adb shell am force-stop $PKG
adb logcat -d -b crash > "$OUT/crash_all.txt"
echo "=== REPORT"; cat "$REPORT"
