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
import json, urllib.request, urllib.error
body = json.dumps({"contents": [{"role": "user", "parts": [{"text": "Reply with the single word ok"}]}]}).encode()
for model in ["gemini-3.8-flash", "gemini-3.5-flash", "gemini-flash-lite-latest"]:
    req = urllib.request.Request(
        "https://idyllic-buttercream-e7f30a.netlify.app/api/gemini?model=%s" % model,
        data=body, headers={"Content-Type": "application/json"})
    try:
        with urllib.request.urlopen(req, timeout=12) as r:
            print("GEMINI   %s -> %s" % (model, r.status))
    except urllib.error.HTTPError as e:
        try:
            msg = json.loads(e.read().decode()).get("error", {}).get("message", "")
        except Exception:
            msg = ""
        print("GEMINI   %s -> %s %s" % (model, e.code, msg[:220]))
    except Exception as e:
        print("GEMINI   %s -> %s" % (model, type(e).__name__))
PY

adb logcat -c
# Let the freshly booted emulator settle before driving it
sleep 40
adb shell am broadcast -a android.intent.action.CLOSE_SYSTEM_DIALOGS >/dev/null 2>&1

# --- Upgrade from the previous release: data must survive
if [ -f old-debug.apk ]; then
  adb install -g old-debug.apk | tail -1 | tee -a "$REPORT"
  adb shell am start -n $PKG/.SplashActivity >/dev/null; sleep 12
  for i in 1 2 3; do tap text "Wait" >/dev/null 2>&1 || break; sleep 2; done
  tap id iv_labor_check 0; sleep 2
  old_count=$(text_of tv_labor_count)
  note "UPGRADE  old version count='$old_count'"
  adb shell am force-stop $PKG
fi
adb install -r -g android/app/build/outputs/apk/debug/app-debug.apk | tail -1 | tee -a "$REPORT"
adb shell pm grant $PKG android.permission.POST_NOTIFICATIONS 2>/dev/null
adb shell am start -n $PKG/.SplashActivity >/dev/null
sleep 1; shot 00_splash
sleep 11
# The emulator's launcher sometimes shows "isn't responding" over the app; dismiss it
for i in 1 2 3; do tap text "Wait" >/dev/null 2>&1 || break; sleep 2; done
# First run: the onboarding (welcome, then sign-in). Look at both, then skip into the app.
shot 00b_onboarding_welcome
if has id btn_onboarding_next; then
  note "PASS     onboarding shows on first launch"
  tap id btn_onboarding_next; sleep 1; shot 00c_onboarding_second
  if has id btn_onboarding_sign_in || has text "Let Forge reach you"; then note "PASS     onboarding's second step is there"; else note "FAIL     onboarding's second step missing"; fi
  tap id btn_onboarding_skip; sleep 5
else
  note "FAIL     no onboarding on first launch"
fi
shot 01_today; alive "launch" launch
# Settings from Today's gear: everything in one place
if tap id btn_settings; then
  sleep 2; shot 01b_settings
  # Section headings are drawn in capitals, so look for a row title instead
  if has text "Time tracker" || has text "Your devices"; then note "PASS     Settings opens from Today"; else note "FAIL     Settings didn't open"; fi
  adb shell input swipe 540 1700 540 500 300; sleep 1; shot 01c_settings_more
  adb shell input keyevent KEYCODE_BACK; sleep 2
else
  note "FAIL     no Settings button on Today"
fi
# Lock-screen plan card
adb shell dumpsys notification --noredact > "$OUT/notifications_plan.txt" 2>/dev/null
if grep -q "|$PKG|2200|" "$OUT/notifications_plan.txt"; then note "PASS     Today's plan card is posted"; else note "FAIL     Today's plan card missing"; fi
grep -A40 "|$PKG|2200|" "$OUT/notifications_plan.txt" | grep -E "android.title=|android.subText=|android.bigText=|requestPromoted" | head -5 >> "$REPORT"
adb shell input keyevent KEYCODE_SLEEP; sleep 2; adb shell input keyevent KEYCODE_WAKEUP; sleep 2
shot 01b_lockscreen_plan
adb shell wm dismiss-keyguard; sleep 2
adb shell monkey -p $PKG -c android.intent.category.LAUNCHER 1 >/dev/null 2>&1; sleep 3
if [ -n "${old_count:-}" ]; then
  new_count=$(text_of tv_labor_count)
  [ "$new_count" = "$old_count" ] && note "PASS     upgrade kept today's labors ($new_count)" || note "FAIL     upgrade lost data: before='$old_count' after='$new_count'"
fi

# --- Tick a labor
before=$(text_of tv_labor_count)
tap id iv_labor_check 0; sleep 2
after=$(text_of tv_labor_count)
shot 02_labor_ticked; alive "tick labor" tick
note "LABORS   count before='$before' after='$after'"
[ "$before" != "$after" ] && note "PASS     ticking a labor changes the count" || note "FAIL     ticking a labor did not change the count"

# --- Add a labor: its name says morning, so it should land under # MORNING
for i in 1 2 3; do has id btn_add_labor && break; adb shell input swipe 500 1700 500 900 300; sleep 1; done
if tap id btn_add_labor; then
  adb shell input text "Morning%sstretch"; sleep 1
  shot 02b_add_labor
  if has id chip_part_morning; then note "PASS     Add labor asks for the part of the day"; else note "FAIL     no part-of-day choice in Add labor"; fi
  { tap text "Add" || tap text "ADD"; } && sleep 2
  adb shell input swipe 500 600 500 1800 300; sleep 1; shot 02c_labor_added
  dump; python3 - "$OUT/ui.xml" >> "$REPORT" <<'PY'
import sys, xml.etree.ElementTree as ET
try:
    texts = [n.get("text", "") for n in ET.parse(sys.argv[1]).getroot().iter("node")]
    i = texts.index("Morning stretch")
    heads = [t for t in texts[:i] if t.startswith("# ")]
    print("PASS     new labor filed under " + heads[-1] if heads and heads[-1] == "# MORNING" else "FAIL     new labor filed under " + (heads[-1] if heads else "nothing"))
except Exception as e:
    print("INFO     couldn't read where the new labor went", e)
PY
else
  note "FAIL     no Add labor button"
fi

# --- Focus session and nudge
tap id nav_focus; shot 03_focus; alive "open Focus" focus
tap id btn_focus_start; sleep 3; shot 04_focus_running; alive "start focus" focusstart
if adb shell dumpsys notification --noredact | grep -q "|$PKG|2200|"; then note "FAIL     plan card should hide during focus"; else note "PASS     plan card hides while the focus timer runs"; fi
note "FOCUS    label='$(text_of tv_focus_label)' time='$(text_of tv_focus_time)' (expect REMAINING)"
adb shell input keyevent KEYCODE_HOME; sleep 28
adb shell dumpsys notification --noredact > "$OUT/notifications.txt" 2>/dev/null
# Posted notifications show up as records keyed by package and id (2001 session, 2002 nudge)
if grep -q "|$PKG|2002|" "$OUT/notifications.txt"; then note "PASS     a nudge notification was posted while away"; else note "FAIL     no nudge notification after 28s away"; fi
if grep -q "|$PKG|2001|" "$OUT/notifications.txt"; then note "PASS     the session notification is showing"; else note "FAIL     no session notification"; fi
grep -E "\|$PKG\|200[0-9]\|" "$OUT/notifications.txt" | head -5 >> "$REPORT"
adb shell cmd statusbar expand-notifications; sleep 2; shot 05_notifications_while_away
adb shell cmd statusbar collapse; sleep 1
adb shell am start -n $PKG/.MainActivity >/dev/null 2>&1 || adb shell monkey -p $PKG -c android.intent.category.LAUNCHER 1 >/dev/null 2>&1
sleep 5
tap id nav_focus; sleep 2; shot 06_focus_after_return; alive "return to Focus" focusreturn
note "NUDGES   count='$(text_of tv_nudge_count)' drifts='$(text_of tv_drift_count)' away='$(text_of tv_away_time)'"
tap id btn_focus_stop; sleep 2; alive "end focus" focusend
sleep 2
if adb shell dumpsys notification --noredact | grep -q "|$PKG|2200|"; then note "PASS     plan card is back after the session"; else note "FAIL     plan card did not come back"; fi

# --- Distraction watch: Clock stands in for a distracting app (Settings hides other apps' overlays)
adb shell appops set $PKG GET_USAGE_STATS allow
tap id nav_focus; sleep 1
adb shell input swipe 500 1600 500 700 300; sleep 1
tap id btn_distraction_toggle; sleep 3
tap id tv_distraction_settings; sleep 1
# Scroll until a control is on screen (the settings run top to bottom, so only ever scroll down)
reveal() { for i in 1 2 3 4 5; do [ -n "$(find "$1" "$2")" ] && return 0; adb shell input swipe 500 1500 500 1100 300; sleep 1; done; return 1; }
reveal id chip_stop_test
if [ -z "$(find id chip_nudge_1)" ]; then note "PASS     nothing to pick for the pill: it runs on its own"; else note "FAIL     the old Nudge after choice is still there"; fi

# --- Time nudge: the pill and the stop screen drawn over the distracting app
stop_up() { adb shell dumpsys window windows 2>/dev/null | grep -q ForgeNudgeStop; }
adb shell appops set $PKG SYSTEM_ALERT_WINDOW allow
reveal id chip_stop_test; tap id chip_stop_test; sleep 1
note "STOP     hint='$(text_of tv_stop_hint)'"
reveal id btn_goals; tap id btn_goals; sleep 1
adb shell input text "Run%sa%s10K"; adb shell input keyevent KEYCODE_ENTER; adb shell input text "Pass%smy%sfinals"; sleep 1
tap text "SAVE" || tap text "Save"; sleep 1
if [ "$(text_of btn_goals)" = "Your goals · 2" ]; then note "PASS     two goals saved"; else note "FAIL     goals: '$(text_of btn_goals)'"; fi
reveal id btn_choose_apps; tap id btn_choose_apps; sleep 2
tap text "Clock" || tap text "Contacts"; sleep 1
tap text "SAVE" || tap text "Save"; sleep 1
reveal id btn_preview_nudge
shot 18a_nudge_settings
tap id btn_preview_nudge; sleep 1
shot 18b_nudge_pill_preview
if adb shell dumpsys window windows 2>/dev/null | grep -q ForgeNudgePill; then note "PASS     preview: the pill slides down over the screen"; else note "FAIL     preview: no pill window"; fi
sleep 5
shot 18c_nudge_stop_preview
if stop_up; then note "PASS     preview: the stop screen covers the screen"; else note "FAIL     preview: no stop screen window"; fi
LEAVE_XY=$(find id btn_stop_leave)
xy=$(find id btn_stop_hold)
if [ -n "$xy" ]; then
  adb shell input tap $xy; sleep 2
  if stop_up; then note "PASS     a quick tap on Hold does not close it"; else note "FAIL     a quick tap closed the stop screen"; fi
  adb shell input swipe $xy $xy 3200; sleep 2
  if stop_up; then note "FAIL     a full hold did not close the stop screen"; else note "PASS     a full hold closes the stop screen"; fi
else
  note "MISSING  id=btn_stop_hold (the stop screen isn't in the UI dump)"
  adb shell input keyevent KEYCODE_BACK; sleep 2
fi
alive "time nudge preview" nudgepreview

adb logcat -c
clock() { adb shell am start -a android.intent.action.SHOW_ALARMS >/dev/null 2>&1 || adb shell am start -a android.intent.action.MAIN -c android.intent.category.APP_CONTACTS >/dev/null 2>&1; }
clock; sleep 30
# a quick trip out (here to Settings, not a distracting app) mustn't restart the count
adb shell am start -a android.settings.SETTINGS >/dev/null 2>&1; sleep 15
clock; sleep 45
adb shell dumpsys notification --noredact > "$OUT/notifications_distraction.txt" 2>/dev/null
adb logcat -d -s ForgeDistraction > "$OUT/distraction_log.txt"
grep -E "nudge" "$OUT/distraction_log.txt" | tail -4 | cut -c1-240 >> "$REPORT"
# The 2-minute test stop screen runs the pill on a 1-minute clock: one pill at the first minute of the day in Clock
if grep -q "nudge pill shown for" "$OUT/distraction_log.txt"; then note "PASS     a minute in a distracting app today, split by a trip out, brings the pill by itself"; else note "FAIL     no pill after a minute in the app today"; fi
if grep -q "|$PKG|2100|" "$OUT/notifications_distraction.txt"; then note "PASS     distraction watch is running"; else note "FAIL     distraction watch notification missing"; fi
sleep 60
shot 18_distraction_nudge
adb logcat -d -s ForgeDistraction > "$OUT/distraction_log.txt"
grep -E "nudge (pill|stop) shown" "$OUT/distraction_log.txt" | cut -c1-240 >> "$REPORT"
pills=$(grep -c "nudge pill shown for" "$OUT/distraction_log.txt")
if [ "$pills" = "1" ]; then note "PASS     one pill per mark, no repeats in between"; else note "FAIL     $pills pills in two minutes (expected 1)"; fi
if stop_up && grep -q "nudge stop shown for" "$OUT/distraction_log.txt"; then
  note "PASS     past the stop-screen time in the app today: the stop screen covers it"
else
  note "FAIL     no stop screen once the app passed its stop-screen time"; tail -8 "$OUT/distraction_log.txt" | cut -c1-200 >> "$REPORT"
fi
# Another app's overlay isn't always in the UI dump, so fall back to where Leave sat in the preview
tap id btn_stop_leave || { [ -n "${LEAVE_XY:-}" ] && adb shell input tap $LEAVE_XY; }
sleep 3
front=$(adb shell dumpsys activity activities 2>/dev/null | grep -E "topResumedActivity|mResumedActivity" | head -1)
if echo "$front" | grep -qi "launcher"; then note "PASS     Leave goes to the home screen"; else note "FAIL     Leave didn't go home: $front"; fi
if stop_up; then note "FAIL     the stop screen is still up after leaving"; else note "PASS     the stop screen is gone after leaving"; fi
shot 18d_after_leave
adb shell monkey -p $PKG -c android.intent.category.LAUNCHER 1 >/dev/null 2>&1; sleep 7
tap id nav_focus; sleep 2
adb shell input swipe 500 1600 500 700 300; sleep 2
shot 19_focus_distraction_card
note "DISTRACT total='$(text_of tv_distracted_total)' nudges='$(text_of tv_distraction_nudges)' walked_away='$(text_of tv_distraction_left)'"
live="$(text_of tv_distraction_live)"; note "LIVE     '$live'"
if echo "$live" | grep -q "Watching now" && echo "$live" | grep -q "last nudge"; then note "PASS     the card says the tracker is watching and what the last nudge was"; else note "FAIL     live line: '$live'"; fi
if [ "$(text_of tv_distraction_left)" = "1" ]; then note "PASS     walking away is counted"; else note "FAIL     walked away count isn't 1"; fi

# --- Gym log
tap id nav_today; sleep 2
adb shell input swipe 500 1800 500 400 300; sleep 1
adb shell input swipe 500 1800 500 400 300; sleep 1
before_gym=$(text_of tv_labor_count)
tap id card_gym_link && {
  sleep 3; shot 20_gym_idle; alive "open Gym" gymopen
  # Exercises: browse on Forge's own muscle map, by muscle and by equipment
  tap id tab_gym_explore; sleep 2; shot 20a_gym_explore
  if has id tile_muscle_chest; then note "PASS     Exercises tab shows the muscle tiles"; else note "FAIL     no muscle tiles on the Exercises tab"; fi
  adb shell input swipe 500 1800 500 500 300; sleep 1
  adb shell input swipe 500 1800 500 500 300; sleep 1; shot 20b_gym_equipment
  if has desc "Barbell" || has text "Barbell" || has text "Foam roller"; then note "PASS     equipment tiles are there"; else note "FAIL     no equipment tiles"; fi
  adb shell input swipe 500 500 500 1800 300; sleep 1; adb shell input swipe 500 500 500 1800 300; sleep 1
  tap id tile_muscle_chest; sleep 3; shot 20c_gym_chest_list; alive "chest list" gymchest
  tap id et_exercise_search; adb shell input text "barbell%sbench"; sleep 3
  tap text "Barbell Bench Press - Medium Grip"; sleep 3; shot 20d_exercise_page
  if has id mm_exercise; then note "PASS     the exercise page shows the muscles it works"; else note "FAIL     no muscle map on the exercise page"; fi
  tap id tab_ex_history; sleep 2; shot 20f_exercise_history
  tap id tab_ex_howto; sleep 3; shot 20e_exercise_howto; alive "exercise how-to" gymhowto
  # The how-to photos flip non-stop, which keeps uiautomator from reading the screen: leave with Back,
  # then close the exercise list (Back there would only hide its keyboard)
  adb shell input keyevent KEYCODE_BACK; sleep 2
  has text "Close" && { tap text "Close"; sleep 2; }
  # Back to the top of the Gym page, where the tabs are
  adb shell input swipe 500 600 500 1800 300; sleep 1; adb shell input swipe 500 600 500 1800 300; sleep 1
  # Train: a top set with RPE, then a superset
  tap id tab_gym_train; sleep 2
  tap id btn_start_workout; sleep 2
  tap id btn_add_exercise; sleep 2
  tap id et_exercise_search; adb shell input text "barbell%sbench"; sleep 3
  shot 21_gym_picker
  tap text "Barbell Bench Press"; sleep 3
  tap id et_set_kg; adb shell input text "60"
  tap id et_set_reps; adb shell input text "8"; sleep 1
  tap id btn_set_type; sleep 1; shot 21b_set_types
  tap desc "Top set"; sleep 2
  dump; if grep -q 'text="T"' "$OUT/ui.xml"; then note "PASS     the set is a top set (T)"; else note "FAIL     set type didn't change to top set"; fi
  if [ "$(text_of et_set_kg)" = "60" ]; then note "PASS     typed weight survives the redraw"; else note "FAIL     weight lost after changing type: '$(text_of et_set_kg)'"; fi
  tap id btn_set_rpe; sleep 1; tap text "8   ·   Two more left"; sleep 2
  if [ "$(text_of btn_set_rpe)" = "8" ]; then note "PASS     RPE 8 saved on the set"; else note "FAIL     RPE: '$(text_of btn_set_rpe)'"; fi
  # Rest off for this one, so the ticking rest timer doesn't keep the screen too busy to read
  tap id chip_rest; sleep 1; tap text "Off"; sleep 2
  if [ "$(text_of chip_rest)" = "Rest off" ]; then note "PASS     rest timer can be set per exercise"; else note "FAIL     rest chip: '$(text_of chip_rest)'"; fi
  tap id btn_set_done; sleep 2
  dump; grep -q 'content-desc="Set done"' "$OUT/ui.xml" && note "PASS     the set stays ticked" || note "FAIL     the set didn't stay ticked"
  tap id chip_plates; sleep 2; shot 21c_plates
  if has text "Each side: 20" ; then note "PASS     plate calculator: 60 kg is 20 a side"; else note "FAIL     plate calculator"; fi
  tap text "Close" || tap text "CLOSE"; sleep 1
  reveal id btn_add_exercise; tap id btn_add_exercise; sleep 2
  tap id et_exercise_search; adb shell input text "dumbbell%sflyes"; sleep 3
  tap text "Dumbbell Flyes"; sleep 3
  reveal desc "More for Dumbbell Flyes"; tap desc "More for Dumbbell Flyes"; sleep 1
  tap text "Superset with…"; sleep 1; tap text "Barbell Bench Press"; sleep 3
  adb shell input swipe 500 600 500 1800 300; sleep 1; adb shell input swipe 500 600 500 1800 300; sleep 1
  shot 22_gym_active; alive "log a set" gymset
  dump; if grep -qi "Superset A" "$OUT/ui.xml"; then note "PASS     two exercises linked as a superset"; else note "FAIL     no superset after linking"; fi
  reveal id btn_finish_workout; tap id btn_finish_workout || tap text "Finish workout"; sleep 3
  { tap text "Finish" || tap text "FINISH"; } && sleep 3
  shot 23_gym_finished; alive "finish workout" gymfinish
  dump; grep -qi "Workout saved" "$OUT/ui.xml" && note "PASS     the workout is saved" || note "FAIL     no saved-workout summary"
  if has id mm_workout; then note "PASS     the summary shows the muscles worked"; else note "FAIL     no heat map on the summary"; fi
  adb shell input swipe 500 1800 500 500 300; sleep 1; shot 23b_gym_summary_lower
  reveal id btn_summary_done; tap id btn_summary_done; sleep 2
  dump; grep -q "Barbell Bench Press" "$OUT/ui.xml" && note "PASS     the workout shows on the Gym page" || note "FAIL     finished workout not shown"
  shot 24_gym_after
  adb shell input swipe 500 600 500 1800 300; sleep 1; adb shell input swipe 500 600 500 1800 300; sleep 1
  tap id tab_gym_progress; sleep 2; shot 25_gym_progress
  if has id mm_recovery; then note "PASS     Progress shows the recovery map"; else note "FAIL     no recovery map"; fi
  alive "gym progress" gymprogress
  adb shell input keyevent KEYCODE_BACK; sleep 2
}
# Leave any sheet still open so the rest of the run isn't stuck behind it
for i in 1 2; do has text "Close" && { tap text "Close"; sleep 1; }; done
has id nav_today || { adb shell input keyevent KEYCODE_BACK; sleep 1; adb shell input keyevent KEYCODE_BACK; sleep 1; }
tap id nav_today; sleep 2
note "GYM      labors before='$before_gym' after='$(text_of tv_labor_count)' (Exercise labor should tick)"

# --- Fuel
adb shell input swipe 500 1800 500 400 300; sleep 1
adb shell input swipe 500 1800 500 400 300; sleep 1
tap id card_fuel_link && {
  sleep 3; shot 30_fuel_goal_first; alive "open Fuel" fuelopen
  for i in 1 2 3; do has text "Save goal" && break; adb shell input swipe 500 1700 500 600 300; sleep 1; done
  tap text "Save goal" && note "PASS     first-time Fuel goal saved" || note "INFO     no goal sheet on first open"
  sleep 2; shot 31_fuel_day
  tap id btn_fuel_describe; sleep 2
  tap id et_fuel_describe; adb shell input text "2%sroti%scanai%swith%sdhal%sand%steh%starik"; sleep 1
  tap text "Estimate" || tap text "ESTIMATE"; sleep 35
  shot 32_fuel_result; alive "estimate a meal" fuelest
  for i in 1 2 3; do has id btn_fuel_save && break; adb shell input swipe 500 1700 500 600 300; sleep 1; done
  tap id btn_fuel_save && note "PASS     the meal estimate opened and was logged" || note "FAIL     no meal estimate to log"
  sleep 2; shot 33_fuel_logged
  note "FUEL     ring='$(text_of tv_fuel_left)'"
  adb shell input keyevent KEYCODE_BACK; sleep 2
}
tap id nav_today; sleep 2
adb shell input swipe 500 1800 500 400 300; sleep 1
adb shell input swipe 500 1800 500 400 300; sleep 1
note "TODAY    fuel='$(text_of tv_fuel_link)' verdict='$(text_of tv_verdict_link)' alarm='$(text_of tv_alarm_link)'"
shot 34_today_links

# --- Hercules' verdict
tap id card_verdict_link && {
  sleep 2; shot 35_verdict_empty
  tap id btn_verdict_run; sleep 40
  shot 36_verdict; alive "judge the day" verdict
  has id tv_verdict_score && note "PASS     the day has a verdict and score" || note "FAIL     no verdict score"
  adb shell input swipe 500 1700 500 600 300; sleep 1; shot 37_verdict_lower
  adb shell input keyevent KEYCODE_BACK; sleep 2
}

# --- Wake-up challenge
tap id card_alarm_link && {
  sleep 2; shot 40_alarms_empty; alive "open alarms" alarms
  tap id btn_new_alarm || tap text "New alarm"; sleep 2; shot 41_alarm_editor
  adb shell input swipe 500 1700 500 600 300; sleep 1; shot 41b_alarm_editor_sound
  adb shell input swipe 500 1700 500 600 300; sleep 1; shot 41c_alarm_editor_snooze
  if has id sb_alarm_volume || has id btn_alarm_sound; then note "PASS     the editor has sound and volume"; else note "FAIL     no sound settings in the editor"; fi
  for i in 1 2 3 4 5 6; do has id btn_save_alarm && break; adb shell input swipe 500 1700 500 600 300; sleep 1; done
  tap id btn_save_alarm || tap text "Save alarm"; sleep 2
  # Camera permission prompt for counting reps
  tap text "While using the app" || tap text "WHILE USING THE APP" || tap text "Allow" || true
  sleep 2; shot 42_alarm_list
  dump; grep -q "push-ups" "$OUT/ui.xml" && note "PASS     the alarm is saved" || note "FAIL     alarm not in the list"
  if [ -n "$(text_of tv_alarm_next)" ]; then note "PASS     next alarm shows: $(text_of tv_alarm_next)"; else note "FAIL     no next-alarm card"; fi
  reveal id chip_bedtime; tap id chip_bedtime; sleep 2
  tap text "Allow" || true; sleep 1
  reveal id chip_bedtime; shot 42b_bedtime
  if has text "Remind me before"; then note "PASS     bedtime reminder turns on"; else note "FAIL     bedtime settings didn't show"; fi
  # Practice the typing mission: read the line off the screen and type it
  for i in 1 2 3; do has text "Type it" && break; adb shell input swipe 500 1700 500 900 300; sleep 1; done
  tap text "Type it"; sleep 3; shot 42c_type_mission
  line=$(dump; python3 - "$OUT/ui.xml" <<'PY'
import re, sys, xml.etree.ElementTree as ET
try:
    for n in ET.parse(sys.argv[1]).getroot().iter("node"):
        t = n.get("text", "")
        if t.endswith(".") and len(t) > 18 and n.get("class", "").endswith("TextView"):
            print(re.sub(r"\s+", "%s", re.sub(r"[^a-z0-9 ]", "", t.lower()).strip())); break
except Exception:
    pass
PY
)
  if [ -n "$line" ]; then
    tap id et_alarm_type; adb shell input text "$line"; sleep 1; shot 42d_type_done
    # The practice closes itself 1.8 s after "Typed it", so either is a pass
    dump; if grep -q "Typed it" "$OUT/ui.xml" || ! grep -q "et_alarm_type" "$OUT/ui.xml"; then note "PASS     typing the line ends the mission"; else note "FAIL     typed '$line' but the mission didn't end"; fi
  else note "FAIL     couldn't read the line to type"; fi
  sleep 3
  for i in 1 2 3; do has text "Memory" && break; adb shell input swipe 500 1700 500 900 300; sleep 1; done
  tap text "Memory"; sleep 2; shot 42e_memory_mission; alive "memory mission" memory
  tap text "Close practice"; sleep 2
  adb shell input keyevent KEYCODE_BACK; sleep 2
}
note "TODAY    alarm card='$(text_of tv_alarm_link)'"

# Make the alarm ring in a minute (edit its time the way the app stores it), lock the
# screen, and let Android fire it for real. Then switch it off with sums.
adb shell run-as $PKG cat shared_prefs/forge_alarms.xml > "$OUT/alarms_before.xml" 2>/dev/null
python3 - "$OUT/alarms_before.xml" "$(adb shell date +%H:%M:%S | tr -d '\r')" > "$OUT/alarms_soon.xml" <<'PY'
import html, json, re, sys
xml = open(sys.argv[1]).read()
h, m, s = map(int, sys.argv[2].split(":"))
m += 2 if s > 40 else 1
h, m = (h + m // 60) % 24, m % 60
def fix(match):
    alarms = json.loads(html.unescape(match.group(1)))
    for a in alarms:
        a.update(hour=h, minute=m, days=[], enabled=True, snoozeMin=5, snoozeMax=2)
    return '<string name="alarms">' + html.escape(json.dumps(alarms), quote=True) + '</string>'
print(re.sub(r'<string name="alarms">(.*?)</string>', fix, xml, flags=re.S))
PY
if grep -q '"hour' "$OUT/alarms_soon.xml" || grep -q 'hour&quot;' "$OUT/alarms_soon.xml"; then
  adb shell am force-stop $PKG
  adb shell "run-as $PKG sh -c 'cat > shared_prefs/forge_alarms.xml'" < "$OUT/alarms_soon.xml"
  adb shell am start -n $PKG/.SplashActivity >/dev/null; sleep 10
  note "ALARM    next alarm clock: $(adb shell dumpsys alarm | grep -m1 -A2 'nextAlarmClock\|Next alarm clock' | tr -d '\r' | tr '\n' ' ' | cut -c1-160)"
  adb shell input keyevent KEYCODE_HOME; sleep 1
  adb shell input keyevent KEYCODE_SLEEP
  for i in $(seq 1 30); do
    sleep 5
    adb shell dumpsys activity services $PKG/.alarm.AlarmService | grep -q "ServiceRecord" && break
  done
  sleep 5; shot 43_alarm_ringing
  alive "alarm rings" alarmring
  adb shell dumpsys activity services $PKG/.alarm.AlarmService | grep -q "ServiceRecord" && note "PASS     the alarm rang on time" || note "FAIL     the alarm didn't ring"
  dump; grep -qi "Wake-up challenge" "$OUT/ui.xml" && note "PASS     the challenge opened over the lock screen" || note "FAIL     the challenge screen didn't open"
  if has id btn_alarm_snooze; then note "PASS     snooze is offered: $(text_of btn_alarm_snooze)"; else note "FAIL     no snooze button"; fi
  tap text "Camera not working? Do 5 sums instead"; sleep 2
  for i in 1 2 3 4 5 6; do
    q=$(dump; python3 - "$OUT/ui.xml" <<'PY'
import re, sys, xml.etree.ElementTree as ET
try:
    for n in ET.parse(sys.argv[1]).getroot().iter("node"):
        m = re.fullmatch(r"(\d+) ([+×]) (\d+)", n.get("text", ""))
        if m:
            a, op, b = int(m.group(1)), m.group(2), int(m.group(3))
            print(a + b if op == "+" else a * b); break
except Exception:
    pass
PY
)
    [ -z "$q" ] && break
    tap text "Answer"; adb shell input text "$q"; sleep 1
    tap text "Check" || tap text "CHECK"; sleep 2
  done
  shot 44_alarm_done; sleep 4
  adb shell dumpsys activity services $PKG/.alarm.AlarmService | grep -q "ServiceRecord" && note "FAIL     the alarm kept ringing after the sums" || note "PASS     the sums switched the alarm off"
  adb shell input keyevent KEYCODE_WAKEUP; adb shell wm dismiss-keyguard; sleep 2
  adb shell am start -n $PKG/.SplashActivity >/dev/null; sleep 6
else
  note "FAIL     couldn't read the saved alarm to move it"
fi

# --- Coach
tap id nav_coach; shot 07_coach; alive "open Coach" coach
tap id et_coach_input; adb shell input text "What%sshould%sI%sdo%snext"; sleep 1
tap id btn_coach_send; sleep 60
shot 08_coach_reply; alive "send coach message" coachsend
dump; grep -o 'resource-id="com.forge.app:id/tv_ai_text"' "$OUT/ui.xml" | wc -l | xargs -I{} echo "COACH    ai replies on screen: {}" | tee -a "$REPORT"
python3 - "$OUT/ui.xml" >> "$REPORT" <<'PY'
import sys, xml.etree.ElementTree as ET
try:
    for n in ET.parse(sys.argv[1]).getroot().iter("node"):
        if n.get("resource-id", "").endswith(":id/tv_ai_text"):
            print("COACH    reply: " + n.get("text", "")[:300].replace("\n", " "))
except Exception as e:
    print("COACH    could not read reply", e)
PY

# --- Reflect
tap id nav_reflect; shot 09_reflect; alive "open Reflect" reflect
if has id row_reflect_reminder; then note "PASS     Reflect shows the daily reminder: $(text_of tv_reflect_reminder)"; else note "FAIL     no reminder on Reflect"; fi
adb shell dumpsys alarm > "$OUT/alarms.txt" 2>/dev/null
grep -q "com.forge.app.reflect.REMIND" "$OUT/alarms.txt" && note "PASS     the reflection reminder is booked" || note "INFO     the reflection reminder didn't show in dumpsys alarm"
tap id et_reflection; adb shell input text "Stayed%son%stask%sbut%sstarted%slate"; sleep 1
tap id btn_submit_reflection; sleep 60
shot 10_reflect_saved; alive "save reflection" reflectsave
if has id tv_ref_text; then note "PASS     the reflection appears under past entries"; else note "FAIL     saved reflection not listed"; fi
if has id tv_ref_ai_response; then note "PASS     the reflection has a coach insight"; else note "INFO     no coach insight on the reflection"; fi

# --- Rank, Plan
tap id nav_progress; sleep 1; shot 11_rank; alive "open Rank" rank
note "RANK     $(text_of tv_rank_title) · $(text_of tv_xp_current) XP · $(text_of tv_xp_next)"
note "RANK     quests $(text_of tv_quests_count) · badges $(text_of tv_badges_count)"
has text "Daily quests" || has text "DAILY QUESTS" && note "PASS     Rank shows the daily quests" || note "FAIL     no daily quests on Rank"
adb shell input swipe 500 1700 500 700 400; sleep 1; shot 11b_rank_quests
adb shell input swipe 500 1700 500 700 400; sleep 1; shot 11c_rank_road
adb shell input swipe 500 1700 500 700 400; sleep 1; shot 11d_rank_badges
adb shell input swipe 500 1700 500 700 400; sleep 1; shot 11e_rank_week
tap id nav_progress; sleep 1
for i in 1 2 3 4; do has text "Sign in with Google" && break; adb shell input swipe 500 1800 500 500 300; sleep 1; done
shot 12_rank_sync
has text "Sign in with Google" && note "PASS     the sync card offers Google sign-in" || note "FAIL     no sync card on Rank"
tap text "Sign in with Google" && { sleep 6; shot 12b_sign_in; alive "tap Google sign-in" signin; adb shell input keyevent KEYCODE_BACK; sleep 2; }
# --- Updates and the Now Bar card: in Settings only (Rank no longer repeats them)
tap id nav_progress; sleep 2
for i in 1 2 3 4 5 6 7 8; do adb shell input swipe 500 1800 500 500 300; sleep 1; done
if has id btn_check_update || has text "Sync across devices"; then note "FAIL     Rank still shows the sync and app cards"; else note "PASS     Rank no longer repeats the sync and app cards"; fi
tap id nav_today; sleep 2
adb shell input swipe 500 600 500 1800 300; sleep 1
tap id btn_settings; sleep 2
for i in 1 2 3 4 5 6 7 8 9 10; do has id btn_check_update && break; adb shell input swipe 500 1800 500 500 300; sleep 1; done
shot 12c_settings_app
# The Now Bar line sits just under Check for updates: nudge down to it, then back so the button is on screen
for i in 1 2 3; do has text "Lock screen Now Bar" && break; adb shell input swipe 500 1500 500 1150 300; sleep 1; done
if has text "Lock screen Now Bar"; then note "PASS     Settings explains how to get Forge into the Now Bar"; else note "FAIL     no Now Bar card"; fi
for i in 1 2 3; do has id btn_check_update && break; adb shell input swipe 500 1150 500 1500 300; sleep 1; done
tap id btn_check_update; sleep 6; shot 12d_update_checked; alive "check for updates" updatecheck
st=$(text_of tv_update_status); if [ -n "$st" ]; then note "PASS     update check: $st"; else note "FAIL     no update status"; fi
# A pretend newer Forge (the real release APK, numbered 99) taken up to Android's install prompt.
# The debug build has a different key, so Android refuses the last step here; that part is expected.
latest=$(curl -sL --max-time 30 https://raw.githubusercontent.com/taranidhran1206-a11y/Forge-/updates/latest.json || true)
if echo "$latest" | grep -q versionCode; then
  python3 - "$OUT/update_prefs.xml" "$latest" <<'PY'
import html, json, sys, time
d = json.loads(sys.argv[2]); d["versionCode"] = 99; d["versionName"] = "9.9-test"
open(sys.argv[1], "w").write('<?xml version="1.0" encoding="utf-8" standalone="yes" ?>\n<map>\n'
    '<string name="latest">%s</string>\n<long name="checked_at" value="%d" />\n</map>\n' % (html.escape(json.dumps(d)), int(time.time() * 1000)))
PY
  adb shell am force-stop $PKG
  adb shell "run-as $PKG sh -c 'cat > shared_prefs/forge_update.xml'" < "$OUT/update_prefs.xml"
  adb shell appops set $PKG REQUEST_INSTALL_PACKAGES allow
  adb shell am start -n $PKG/.SplashActivity >/dev/null; sleep 9
  shot 12e_update_prompt
  if has text "Forge 9.9-test is ready"; then note "PASS     a newer release is offered on launch"; else note "FAIL     no update prompt for a newer release"; fi
  tap text "Update now" || tap text "UPDATE NOW"; sleep 40
  shot 12f_update_installer
  dump; note "UPDATE   installer screen: $(python3 -c 'import sys,re; t=open(sys.argv[1]).read(); print(" | ".join(re.findall(r"text=\"([^\"]{3,60})\"", t)[:6]))' "$OUT/ui.xml" 2>/dev/null)"
  if grep -qiE "update this app|want to update|want to install|Install|Update" "$OUT/ui.xml"; then note "PASS     the download reached Android's installer"; else note "FAIL     Android's installer didn't open"; fi
  { tap text "Update" || tap text "UPDATE" || tap text "Install" || tap text "INSTALL"; } && sleep 8
  shot 12g_update_result; alive "update handoff" updatehandoff
  adb shell input keyevent KEYCODE_BACK; sleep 1
  adb shell am force-stop $PKG
  adb shell "run-as $PKG rm -f shared_prefs/forge_update.xml"
  adb shell am start -n $PKG/.SplashActivity >/dev/null; sleep 8
else
  note "INFO     no published release with latest.json yet; skipped the install hand-off"
  adb shell input keyevent KEYCODE_BACK; sleep 1
fi
tap id nav_today; sleep 1
adb shell input swipe 500 1800 500 500 300; sleep 1; shot 12_today_lower
tap id card_plan_link && { shot 13_plan; alive "open Plan" plan; adb shell input keyevent KEYCODE_BACK; sleep 1; }

# --- Widget tap, sent the way the launcher sends it
adb shell am broadcast -n $PKG/.widget.TodayPlanWidget -a com.forge.app.widget.TOGGLE_LABOR --el labor_id 2 >/dev/null
sleep 4
adb shell run-as $PKG cat shared_prefs/forge_widget_prefs.xml > "$OUT/widget_prefs.xml" 2>/dev/null
alive "widget tick broadcast" widget
tap id nav_today; sleep 1; adb shell input swipe 500 600 500 1800 300; sleep 1; shot 14_today_after_widget_tick
note "LABORS   count after widget tick='$(text_of tv_labor_count)'"

# --- Widgets refresh with the app closed: tick through the widget, then read what it shows
adb shell am force-stop $PKG
adb shell am broadcast -n $PKG/.widget.TodayPlanWidget -a com.forge.app.widget.TOGGLE_LABOR --el labor_id 4 >/dev/null
sleep 5
adb shell run-as $PKG cat shared_prefs/forge_widget_prefs.xml > "$OUT/widget_prefs_closed.xml" 2>/dev/null
grep -o 'todayDone" value="[0-9]*"' "$OUT/widget_prefs_closed.xml" | tee -a "$REPORT"
adb shell am start -n $PKG/.SplashActivity >/dev/null; sleep 8

# --- Landscape
adb shell settings put system accelerometer_rotation 0
adb shell settings put system user_rotation 1; sleep 4
shot 15_today_landscape; alive "rotate to landscape" landscape
tap id nav_focus; shot 16_focus_landscape; alive "Focus in landscape" focusland
tap id nav_progress; shot 17_rank_landscape
adb shell settings put system user_rotation 0; sleep 3

adb logcat -d -b crash > "$OUT/crash_all.txt"
adb logcat -d '*:E' | grep -i -E "forge|AndroidRuntime" | tail -150 > "$OUT/errors.txt"

# --- Device tests (widget inflation, widget tick, day carry-over)
( cd android && ./gradlew connectedDebugAndroidTest -Pandroid.injected.androidTest.leaveApksInstalledAfterRun=true --no-daemon -q > "../$OUT/device_tests.log" 2>&1 ) \
  && note "PASS     device tests" || note "FAIL     device tests (see device_tests.log)"
# The widgets, drawn by the device test at their home screen sizes
for w in widget_today widget_focus widget_fuel widget_rank; do
  adb exec-out run-as $PKG cat files/widgets/$w.png > "$OUT/$w.png" 2>/dev/null
  [ -s "$OUT/$w.png" ] && note "PASS     drew $w" || { rm -f "$OUT/$w.png"; note "FAIL     couldn't draw $w"; }
done
mkdir -p "$OUT/test-results" && cp -r android/app/build/outputs/androidTest-results/connected/* "$OUT/test-results/" 2>/dev/null

echo "===== REPORT ====="; cat "$REPORT"
exit 0
