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

# --- Ask Gemini through Forge's proxy, the way the app does, to separate app faults from key or quota faults
python3 - >> "$REPORT" 2>&1 <<'PY'

adb logcat -c
sleep 30
adb install -r -g android/app/build/outputs/apk/debug/app-debug.apk | tail -1 | tee -a "$REPORT"
adb shell am start -n $PKG/.SplashActivity >/dev/null; sleep 12
for i in 1 2 3; do tap text "Wait" >/dev/null 2>&1 || break; sleep 2; done
has id btn_onboarding_next && { tap id btn_onboarding_next; sleep 1; tap id btn_onboarding_skip; sleep 5; }
adb shell input swipe 500 1800 500 400 300; sleep 1
adb shell input swipe 500 1800 500 400 300; sleep 1
tap id card_gym_link; sleep 3
tap id tab_gym_train; sleep 2
shot fc_00_gym
if has id btn_form_check; then note "PASS     Gym has Check my form"; else note "FAIL     no Check my form button"; fi
tap id btn_form_check; sleep 30
shot fc_01_open; alive "open Form check" fcopen
if has text "Form check"; then note "PASS     Form check screen opened"; else note "FAIL     Form check screen"; fi
dump; if grep -qi "Grade my reps\|Rep grader" "$OUT/ui.xml"; then note "PASS     Rep grader loaded in the app"; else note "FAIL     Rep grader page not readable"; fi
# The video box asks Forge for a video: record or choose
tap text "Drop your workout video here" || { adb shell input swipe 500 1600 500 700 300; sleep 1; tap text "Drop your workout video here"; }
sleep 3; shot fc_02_video_choice
if has text "Record a set" && has text "Choose a video"; then note "PASS     the video box offers Record a set / Choose a video"; else note "FAIL     no video choice"; fi
tap text "Choose a video"; sleep 4; shot fc_03_picker; alive "picker" fcpicker
adb shell input keyevent KEYCODE_BACK; sleep 3
# The page's box must still work after a cancelled pick
tap text "Drop your workout video here" || true; sleep 3
if has text "Record a set"; then note "PASS     the video box works again after a cancel"; else note "FAIL     video box dead after cancel"; fi
adb shell input keyevent KEYCODE_BACK; sleep 2
shot fc_04_after_dialog
adb shell input keyevent KEYCODE_BACK; sleep 3
if has id btn_form_check; then note "PASS     Back returns to Gym"; else note "FAIL     Back didn't return to Gym"; fi
# A workout: the Form check chip on a squat
tap id btn_start_workout; sleep 2
tap id btn_add_exercise; sleep 2
tap id et_exercise_search; adb shell input text "barbell%ssquat"; sleep 3
tap text "Barbell Squat"; sleep 3
shot fc_05_workout
if has id chip_form_check; then note "PASS     a squat in a workout has the Form check chip"; else note "FAIL     no Form check chip on the squat"; fi
tap id chip_form_check; sleep 20
shot fc_06_from_workout; alive "Form check from a workout" fcworkout
if has text "Barbell Squat · Rep grader"; then note "PASS     it opens for Barbell Squat"; else note "FAIL     subtitle"; fi
adb shell am force-stop $PKG
adb logcat -d -b crash > "$OUT/crash_all.txt"
echo "=== REPORT"; cat "$REPORT"
