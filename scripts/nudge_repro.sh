#!/usr/bin/env bash
# Runs on push to nudge/** (see .github/workflows/nudge-test.yml).
# Pill-only check: does the time-nudge pill appear over another app, and how long does it stay up?
# Clock stands in for TikTok. The tracker is set up through the debug build's own settings file.
set -u
PKG=com.forge.app
CLOCK=com.google.android.deskclock
OUT=nudge-out
mkdir -p "$OUT"
REPORT="$OUT/report-api$(adb shell getprop ro.build.version.sdk | tr -d '\r').txt"
note() { echo "$*" | tee -a "$REPORT"; }

note "Android $(adb shell getprop ro.build.version.release | tr -d '\r') (API $(adb shell getprop ro.build.version.sdk | tr -d '\r'))"
adb install -r -g android/app/build/outputs/apk/debug/app-debug.apk >/dev/null
adb shell appops set $PKG GET_USAGE_STATS allow
adb shell appops set $PKG SYSTEM_ALERT_WINDOW allow
adb shell pm grant $PKG android.permission.POST_NOTIFICATIONS 2>/dev/null
adb shell settings put global window_animation_scale 1
adb shell settings put global transition_animation_scale 1
adb shell settings put global animator_duration_scale 1

# Tracker on, Clock is the distracting app, test timings (a pill every minute, the stop screen at 2 min)
adb shell run-as $PKG mkdir -p shared_prefs
adb shell "run-as $PKG sh -c 'cat > shared_prefs/forge_distraction.xml'" <<EOF
<?xml version='1.0' encoding='utf-8' standalone='yes' ?>
<map>
    <boolean name="enabled" value="true" />
    <boolean name="customized" value="true" />
    <set name="apps"><string>$CLOCK</string></set>
    <int name="stop_after_min" value="2" />
</map>
EOF

note "prefs: $(adb shell run-as $PKG cat shared_prefs/forge_distraction.xml | tr -d '\r\n' | cut -c1-300)"
note "usage access: $(adb shell appops get $PKG GET_USAGE_STATS | tr -d '\r') / overlay: $(adb shell appops get $PKG SYSTEM_ALERT_WINDOW | tr -d '\r')"
adb logcat -c
adb shell am start -n $PKG/.MainActivity >/dev/null
sleep 8
svc() { adb shell dumpsys activity services $PKG | grep -c "DistractionService"; }
note "tracker running after opening Forge: $(svc)"
if [ "$(svc)" = "0" ]; then
  adb root >/dev/null 2>&1; sleep 3
  adb shell am start-foreground-service -n $PKG/.focus.DistractionService 2>&1 | tr -d '\r' | head -2 | tee -a "$REPORT"
  sleep 3; note "tracker running after starting it directly: $(svc)"
  note "prefs now: $(adb shell run-as $PKG cat shared_prefs/forge_distraction.xml | tr -d '\r\n' | cut -c1-300)"
fi
adb shell input keyevent KEYCODE_HOME; sleep 2
adb shell am start -n $CLOCK/com.android.deskclock.DeskClock >/dev/null
sleep 2
note "front: $(adb shell dumpsys activity activities | grep -m1 topResumedActivity | tr -d '\r' | cut -c1-140)"

# Watch for 100 s: is the pill window there, and is it actually on screen?
up=0; first=""; last=""
for i in $(seq 1 100); do
  w="$(adb shell dumpsys window windows 2>/dev/null | grep -A12 'ForgeNudgePill' | tr -d '\r')"
  if [ -n "$w" ]; then
    up=$((up+1)); [ -z "$first" ] && first=$i && {
      adb shell screencap -p /sdcard/pill.png; adb pull -q /sdcard/pill.png "$OUT/pill-api$(adb shell getprop ro.build.version.sdk | tr -d '\r').png"
      echo "$w" | grep -E "mHasSurface|isOnScreen|isVisible|mViewVisibility|Frames|mAttrs|hidden|mLegacyPolicyVisibility" | head -12 > "$OUT/pill-window.txt"
    }
    last=$i
  fi
  sleep 1
done
if [ -n "$first" ]; then note "PILL     window up for about ${up}s (from ${first}s to ${last}s)"; else note "PILL     never appeared"; fi
note "CHECK    $(adb logcat -d -s ForgeDistraction | grep -m1 'nudge pill on screen' | sed 's/.*ForgeDistraction: //')"
loops=$(adb logcat -d -s ForgeDistraction | grep 'front=' | awk '{print $2}' | cut -c1-8 | uniq -c | awk '$1>1' | wc -l)
note "LOOPS    seconds with two ticks: $loops (expected 0)"
cat "$OUT/pill-window.txt" 2>/dev/null | cut -c1-200 >> "$REPORT"
adb logcat -d -s ForgeDistraction | grep -E "nudge|front=" | tail -40 | cut -c1-200 >> "$REPORT"
note "--- app errors"
adb logcat -d -b crash | tail -20 | cut -c1-200 >> "$REPORT"
adb logcat -d | grep -E "com.forge.app|ForgeDistraction|AndroidRuntime" | grep -E " [EW] |FATAL" | tail -20 | cut -c1-220 >> "$REPORT"
cat "$REPORT"
