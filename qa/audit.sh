#!/usr/bin/env bash
# Nova emulator audit v1.2. Emulator only. Writes shots/report.txt and screenshots.
cd "$GITHUB_WORKSPACE" || exit 0
mkdir -p shots
PKG=com.fathyoman.aiagent
ACT="$PKG/com.builder.htmlapp.MainActivity"
R=shots/report.txt
: > "$R"
say() { echo "$*" | tee -a "$R"; }
shot() { adb exec-out screencap -p > "shots/$1.png" 2>/dev/null; }
dump() { adb shell uiautomator dump /sdcard/u.xml >/dev/null 2>&1; adb pull /sdcard/u.xml "shots/$1.xml" >/dev/null 2>&1; }
texts() { grep -o '\(text\|content-desc\)="[^"]\+"' "shots/$1.xml" 2>/dev/null | sed 's/^[a-z-]*="//;s/"$//' | head -${2:-60} | tr '\n' '|'; }
launch() { adb shell am force-stop $PKG; adb shell am start -W -n "$ACT" >/dev/null 2>&1; sleep "${1:-12}"; }
fatal() { adb logcat -d 2>/dev/null | grep -c "FATAL EXCEPTION"; }

for i in $(seq 1 60); do [ "$(adb shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" = "1" ] && break; sleep 3; done
adb shell wm size 720x1600; adb shell wm density 280
adb shell settings put global hide_error_dialogs 1

adb install -r qa/old.apk >/dev/null 2>&1; say "old install exit=$?"
launch 10; shot 00-old; say "old pid=$(adb shell pidof $PKG | tr -d '\r')"
adb logcat -c
adb install -r qa/new.apk >/dev/null 2>&1; say "UPDATE install over old: exit=$?"
say "versionCode now: $(adb shell dumpsys package $PKG | grep -m1 versionCode | tr -s ' ')"

say "LAUNCHER entries for $PKG (expect exactly 1):"
adb shell cmd package query-activities --brief -a android.intent.action.MAIN -c android.intent.category.LAUNCHER | grep "$PKG" | tee -a "$R"
say "launcher_count=$(adb shell cmd package query-activities --brief -a android.intent.action.MAIN -c android.intent.category.LAUNCHER | grep -c "$PKG")"

launch 14; shot 01-launch-dark; dump 01; say "launch pid=$(adb shell pidof $PKG | tr -d '\r') fatals=$(fatal)"
say "ui01 texts: $(texts 01)"

adb shell cmd uimode night no; sleep 4; launch 12; shot 02-light-mode; dump 02; say "light: texts $(texts 02 25)"
adb shell cmd uimode night yes; sleep 3

for s in "480 854 240" "360 640 160"; do
  set -- $s
  adb shell wm size ${1}x${2}; adb shell wm density $3
  launch 12; shot "03-small-${1}x${2}"; say "small ${1}x${2}: pid=$(adb shell pidof $PKG | tr -d '\r') fatals=$(fatal)"
done
adb shell wm size 720x1600; adb shell wm density 280
launch 12

# direct activity checks
adb shell am start -W -n "$PKG/com.builder.htmlapp.NovaControlActivity" 2>&1 | tee -a "$R" | head -5
sleep 4; shot 04-control-direct-start; dump 04; say "control (direct start; exported=false so adb may refuse): $(texts 04 12)"

adb logcat -d > shots/logcat.txt 2>&1
say "FATAL count total: $(fatal)"
adb shell dumpsys activity top > shots/activity-top.txt 2>&1
say "stage=done"
exit 0
