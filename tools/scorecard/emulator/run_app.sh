#!/usr/bin/env bash
# run_app.sh APP TRACE.csv OUT_DIR: one app driven along one scorecard trace on the running emulator.
# APP is drivemate, osmand or organicmaps. Measures cold start, memory, CPU, crashes and closes; for DriveMate also
# pulls its drive trace (matched positions, spoken prompts) for emulator_score.py.
# Needs: drivemate.apk and core/ (DriveMate), or the comparison app's APK in apps/, in the working directory.
set -uo pipefail
app="$1"; trace="$2"; out="$3"
here="$(cd "$(dirname "$0")" && pwd)"
mkdir -p "$out"
case "$app" in
  drivemate)   pkg=com.drivemate.android.mapzoom; activity=com.drivemate.app.MainActivity ;;
  osmand)      pkg=net.osmand.plus;               activity= ;;
  organicmaps) pkg=app.organicmaps;               activity= ;;
  *) echo "unknown app $app"; exit 2 ;;
esac
read -r lat0 lon0 <<<"$(python3 -c "import csv,sys;r=next(x for x in csv.DictReader(open(sys.argv[1])) if x['fix']=='1');print(r['lat'],r['lon'])" "$trace")"
read -r lat1 lon1 <<<"$(python3 -c "import csv,sys;r=list(csv.DictReader(open(sys.argv[1])))[-1];print(r['true_lat'],r['true_lon'])" "$trace")"

# Tap the first on-screen button whose text is one of the given words (dialogs, permission prompts, Start).
tap_text() {
  adb shell uiautomator dump /data/local/tmp/ui.xml >/dev/null 2>&1 || return 1
  adb shell cat /data/local/tmp/ui.xml > "$out/ui.xml" 2>/dev/null
  python3 - "$out/ui.xml" "$@" <<'PY'
import re, sys, subprocess
xml = open(sys.argv[1], errors="replace").read()
for word in sys.argv[2:]:
    for m in re.finditer(r'<node [^>]*?text="([^"]*)"[^>]*?bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', xml):
        if m.group(1).strip().lower() == word.lower():
            x = (int(m.group(2)) + int(m.group(4))) // 2
            y = (int(m.group(3)) + int(m.group(5))) // 2
            subprocess.run(["adb", "shell", "input", "tap", str(x), str(y)])
            print("tapped", m.group(1))
            sys.exit(0)
sys.exit(1)
PY
}
dismiss() { for i in 1 2 3 4; do tap_text "Allow" "While using the app" "Only this time" "OK" "Got it" "Continue" "Accept" "Agree" "Skip" "Not now" "No thanks" "Later" "$@" || break; sleep 2; done; }

# --- install and prepare ------------------------------------------------------------------------------------------
case "$app" in
  drivemate)
    adb install -r drivemate.apk
    adb shell mkdir -p /data/local/tmp/core
    adb push core/uk.dmcore core/uk.dmcore.ways /data/local/tmp/core/ >/dev/null
    adb shell chmod 644 /data/local/tmp/core/uk.dmcore /data/local/tmp/core/uk.dmcore.ways
    marker="$(grep -o 'MANIFEST_SHA256 = "[0-9a-f]*"' app/src/main/java/com/drivemate/app/CoreDownload.java | cut -d'"' -f2)"
    adb shell "run-as $pkg sh -c 'mkdir -p files/routing-core shared_prefs && cp /data/local/tmp/core/uk.dmcore /data/local/tmp/core/uk.dmcore.ways files/routing-core/ && printf %s $marker > files/routing-core/installed.txt'"
    adb shell rm -rf /data/local/tmp/core
    printf '<?xml version="1.0" encoding="utf-8" standalone="yes" ?>\n<map>\n    <boolean name="drive_trace_enabled" value="true" />\n</map>\n' > "$out/prefs.xml"
    adb push "$out/prefs.xml" /data/local/tmp/prefs.xml >/dev/null && adb shell chmod 644 /data/local/tmp/prefs.xml
    adb shell "run-as $pkg cp /data/local/tmp/prefs.xml shared_prefs/drivemate_settings.xml"
    adb shell "run-as $pkg ls -l files/routing-core" | tee "$out/core.txt"
    ;;
  osmand)
    adb install -r apps/osmand.apk
    adb shell mkdir -p /sdcard/Android/data/$pkg/files
    for f in apps/*.obf; do [ -f "$f" ] && adb push "$f" /sdcard/Android/data/$pkg/files/ >/dev/null; done
    ;;
  organicmaps)
    adb install -r apps/organicmaps.apk
    ;;
esac
for perm in ACCESS_FINE_LOCATION ACCESS_COARSE_LOCATION POST_NOTIFICATIONS; do adb shell pm grant "$pkg" android.permission.$perm 2>/dev/null; done
adb emu geo fix "$lon0" "$lat0" 60 12 0
adb logcat -c

# --- cold start ---------------------------------------------------------------------------------------------------
if [ -n "$activity" ]; then
  adb shell am start -W -n "$pkg/$activity" | tee "$out/start.txt"
else
  launcher="$(adb shell cmd package resolve-activity --brief "$pkg" | tail -1)"
  adb shell am start -W -n "$launcher" | tee "$out/start.txt"
fi
for i in $(seq 1 10); do adb emu geo fix "$lon0" "$lat0" 60 12 0; sleep 2; done
dismiss "Close"
adb exec-out screencap -p > "$out/00-started.png"
adb shell uiautomator dump /data/local/tmp/ui-home.xml >/dev/null 2>&1 && adb shell cat /data/local/tmp/ui-home.xml > "$out/ui-home.xml"

# --- start navigation to the end of the trace ---------------------------------------------------------------------
case "$app" in
  drivemate)   adb shell am start -a android.intent.action.VIEW -d "geo:$lat1,$lon1" -p "$pkg" ;;
  osmand)      adb shell am start -a android.intent.action.VIEW -d "google.navigation:q=$lat1,$lon1" -p "$pkg" ;;
  organicmaps) adb shell am start -a android.intent.action.VIEW -d "om://route?sll=$lat0,$lon0&saddr=Start&dll=$lat1,$lon1&daddr=End&type=vehicle" -p "$pkg" ;;
esac
for i in $(seq 1 4); do adb emu geo fix "$lon0" "$lat0" 60 12 0; sleep 2; done
adb exec-out screencap -p > "$out/00-preview.png"
adb shell uiautomator dump /data/local/tmp/ui-preview.xml >/dev/null 2>&1 && adb shell cat /data/local/tmp/ui-preview.xml > "$out/ui-preview.xml"
for i in $(seq 1 6); do adb emu geo fix "$lon0" "$lat0" 60 12 0; sleep 2; done
dismiss
tap_text "Start" "Go" "Drive" "Start navigation" || true
sleep 5
adb exec-out screencap -p > "$out/01-navigating.png"
adb shell uiautomator dump /data/local/tmp/ui-driving.xml >/dev/null 2>&1 && adb shell cat /data/local/tmp/ui-driving.xml > "$out/ui-driving.xml"
adb shell dumpsys gfxinfo "$pkg" reset >/dev/null

# --- the drive ----------------------------------------------------------------------------------------------------
python3 "$here/feed.py" "$pkg" "$trace" "$out" 0 "${MAX_SECONDS:-2700}"
sleep 20
adb exec-out screencap -p > "$out/99-end.png"

# --- collect ------------------------------------------------------------------------------------------------------
adb shell dumpsys gfxinfo "$pkg" > "$out/gfxinfo.txt"
adb shell dumpsys meminfo "$pkg" > "$out/meminfo-end.txt"
adb logcat -d -b all > "$out/logcat.txt"
if [ "$app" = drivemate ]; then
  adb shell "run-as $pkg cat files/drive-trace.csv" > "$out/drive-trace.csv" 2>/dev/null
  adb shell "run-as $pkg sh -c 'ls files; cat files/*exit* files/crash* 2>/dev/null'" > "$out/app-files.txt" 2>/dev/null
fi
if adb shell pidof "$pkg" >/dev/null; then echo running > "$out/state.txt"; else echo closed > "$out/state.txt"; fi
grep -c "FATAL EXCEPTION" "$out/logcat.txt" > "$out/fatal.txt" || true
cat "$out/state.txt"
exit 0
