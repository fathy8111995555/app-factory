#!/usr/bin/env bash
# Nova emulator audit v2 (discovery round). Emulator only.
cd "$GITHUB_WORKSPACE" || exit 0
mkdir -p shots
PKG=com.fathyoman.aiagent
ACT="$PKG/com.builder.htmlapp.MainActivity"
R=shots/report.txt
: > "$R"
say() { echo "$*" | tee -a "$R"; }
shot() { adb exec-out screencap -p > "shots/$1.png" 2>/dev/null; }
dump() { adb shell uiautomator dump /sdcard/u.xml >/dev/null 2>&1; adb pull /sdcard/u.xml "shots/$1.xml" >/dev/null 2>&1; }
texts() { python3 - "shots/$1.xml" <<'PY'
import re,sys
try:
    s=open(sys.argv[1],encoding='utf8').read()
except Exception:
    s=''
out=[]
for m in re.finditer(r'<node [^>]*>',s):
    n=m.group(0)
    t=re.search(r' text="([^"]*)"',n); d=re.search(r'content-desc="([^"]*)"',n); b=re.search(r'bounds="([^"]*)"',n)
    v=(t.group(1) if t and t.group(1) else '') or (d.group(1) if d and d.group(1) else '')
    if v: out.append(v+' '+(b.group(1) if b else ''))
print(len(out),'nodes with text:', ' | '.join(out[:70]))
PY
}
launch() { adb shell am force-stop $PKG; adb shell am start -W -n "$ACT" >/dev/null 2>&1; sleep "${1:-14}"; }
fatal() { adb logcat -d 2>/dev/null | grep -c "FATAL EXCEPTION"; }
tap() { adb shell input tap "$1" "$2"; sleep "${3:-2}"; }

for i in $(seq 1 60); do [ "$(adb shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" = "1" ] && break; sleep 3; done
adb shell wm size 720x1600; adb shell wm density 280
adb shell settings put global hide_error_dialogs 1
adb install -r qa/new.apk >/dev/null 2>&1; say "install new exit=$?"
adb shell settings put secure enabled_accessibility_services "$PKG/com.builder.htmlapp.NovaAccessibilityService"
adb shell settings put secure accessibility_enabled 1
adb logcat -c
launch 16; shot 10-launch; dump 10; say "launch: $(texts 10)"
tap 666 92 3; shot 11-after-hamburger; dump 11; say "after hamburger: $(texts 11)"
adb shell input keyevent KEYCODE_BACK; sleep 2
tap 36 86 3; shot 12-after-speaker; dump 12; say "after speaker icon: $(texts 12)"
say "fatals=$(fatal)"

# 480x854 re-check with a long wait
adb shell wm size 480x854; adb shell wm density 240
adb shell am force-stop $PKG; adb shell am start -W -n "$ACT" > shots/start480.txt 2>&1
sleep 30; shot 13-small-480x854; say "480x854 pid=$(adb shell pidof $PKG | tr -d '\r') fatals=$(fatal)"
cat shots/start480.txt | head -8 | tee -a "$R"
adb shell wm size reset; adb shell wm density reset
adb logcat -d > shots/logcat.txt 2>&1
say "stage=done"
exit 0
