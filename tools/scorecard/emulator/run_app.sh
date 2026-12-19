#!/usr/bin/env bash
# run_app.sh APP TRACE.csv OUT_DIR: one app driven along one scorecard trace on the running emulator.
# APP is drivemate, osmand or organicmaps. Measures cold start, memory, CPU, crashes and closes; for DriveMate also
# pulls its drive trace (matched positions, spoken prompts) for emulator_score.py.
# Needs: drivemate.apk and core/ (DriveMate), or the comparison app's APK in apps/, in the working directory.
set -euo pipefail
app="$1"; trace="$2"; out="$3"
here="$(cd "$(dirname "$0")" && pwd)"
mkdir -p "$out"
[ "$(adb shell getprop ro.kernel.qemu | tr -d '\r')" = 1 ] || { echo "Use a disposable emulator"; exit 1; }
# The launcher raises its own ANR on slower CI hosts. No launcher is needed for explicit intents.
if adb shell pm path com.google.android.apps.nexuslauncher | grep -q '^package:'; then
  adb shell pm disable-user --user 0 com.google.android.apps.nexuslauncher || adb shell am force-stop com.google.android.apps.nexuslauncher
fi
case "$app" in
  drivemate)   pkg=com.drivemate.android.mapzoom; activity=com.drivemate.app.MainActivity ;;
  osmand)      pkg=net.osmand.plus;               activity= ;;
  organicmaps) pkg=app.organicmaps;               activity= ;;
  *) echo "unknown app $app"; exit 2 ;;
esac
read -r lat0 lon0 <<<"$(python3 -c "import csv,sys;r=next(x for x in csv.DictReader(open(sys.argv[1])) if x['fix']=='1');print(r['lat'],r['lon'])" "$trace")"
read -r lat1 lon1 <<<"$(python3 -c "import csv,sys;r=list(csv.DictReader(open(sys.argv[1])))[-1];print(r['true_lat'],r['true_lon'])" "$trace")"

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
    test -s "$(find apps -name '*.obf' -print -quit)"
    adb shell mkdir -p /sdcard/Android/data/$pkg/files
    for f in apps/*.obf; do [ -f "$f" ] && adb push "$f" /sdcard/Android/data/$pkg/files/ >/dev/null; done
    ;;
  organicmaps)
    adb install -r apps/organicmaps.apk
    ;;
esac
for perm in ACCESS_COARSE_LOCATION ACCESS_FINE_LOCATION POST_NOTIFICATIONS; do adb shell pm grant "$pkg" android.permission.$perm 2>/dev/null || echo "$perm unavailable"; done
adb emu geo fix "$lon0" "$lat0" 60 12 0
adb logcat -c

# --- cold start ---------------------------------------------------------------------------------------------------
if [ -n "$activity" ]; then
  adb shell am start -W -n "$pkg/$activity" | tee "$out/start.txt"
else
  launcher="$(adb shell cmd package resolve-activity --brief "$pkg" | tail -1)"
  adb shell am start -W -n "$launcher" | tee "$out/start.txt"
fi
python3 "$here/navigation.py" "$app" "$out" "$lat0" "$lon0" "$lat1" "$lon1"
adb shell dumpsys gfxinfo "$pkg" reset >/dev/null

# --- the drive ----------------------------------------------------------------------------------------------------
python3 "$here/feed.py" "$pkg" "$trace" "$out" 0 "${MAX_SECONDS:-5400}"
sleep 20
adb exec-out screencap -p > "$out/99-end.png"

# --- collect ------------------------------------------------------------------------------------------------------
adb shell dumpsys gfxinfo "$pkg" > "$out/gfxinfo.txt"
adb shell dumpsys meminfo "$pkg" > "$out/meminfo-end.txt"
adb logcat -d -b all > "$out/logcat.txt"
if [ "$app" = drivemate ]; then
  adb shell "run-as $pkg cat files/drive-trace.csv" > "$out/drive-trace.csv" 2>/dev/null
  adb shell "run-as $pkg sh -c 'ls files; cat files/*exit* files/crash* 2>/dev/null'" > "$out/app-files.txt" 2>/dev/null || true
  # Heap picture written by the app itself when it ran out of memory (test builds only).
  if adb shell "run-as $pkg ls files/oom.hprof" >/dev/null 2>&1; then
    adb exec-out "run-as $pkg cat files/oom.hprof" > "$out/oom.hprof" 2>/dev/null || true
    python3 tools/hprof_histogram.py "$out/oom.hprof" 40 > "$out/oom-histogram.txt" 2>&1 || true
    python3 tools/hprof_holders.py "$out/oom.hprof" 'com.drivemate.app.NativeMapScene$Shape' 6 > "$out/oom-holders.txt" 2>&1 || true
    gzip -f "$out/oom.hprof" || true
  fi
fi
if adb shell pidof "$pkg" >/dev/null; then echo running > "$out/state.txt"; else echo closed > "$out/state.txt"; fi
grep -A60 "FATAL EXCEPTION" "$out/logcat.txt" > "$out/fatal-trace.txt" || true
grep -E "Process $pkg|$pkg.*(died|kill|lowmemory)|lmkd|OutOfMemory" "$out/logcat.txt" | head -80 > "$out/deaths.txt" || true
if [ -f "$out/app.hprof" ]; then python3 tools/hprof_histogram.py "$out/app.hprof" 40 > "$out/histogram.txt" 2>&1 || true; python3 tools/hprof_holders.py "$out/app.hprof" 'com.drivemate.app.NativeMapScene$Shape' 6 > "$out/holders.txt" 2>&1 || true; rm -f "$out/app.hprof"; fi
grep -A3 "FATAL EXCEPTION" "$out/logcat.txt" | grep -Fc "Process: $pkg," > "$out/fatal.txt" || true
cat "$out/state.txt"
exit 0
