#!/usr/bin/env python3
"""feed.py PACKAGE TRACE.csv OUT_DIR [START_ROW] [MAX_SECONDS]

Plays a scorecard GPS trace into the running emulator at one fix a second (no fixes inside tunnels), and while it
plays samples the app every 30 s: memory (PSS), CPU time used, and whether it is still running. A screenshot is
taken every 2 minutes. Writes OUT_DIR/feed.json with the samples and measured GPS delivery timing.
"""
import csv
import json
import os
import subprocess
import re
import sys
import time


def adb(*args, timeout=30):
    try:
        return subprocess.run(["adb", *args], capture_output=True, text=True, timeout=timeout).stdout
    except subprocess.TimeoutExpired:
        return ""


def pid(pkg):
    return adb("shell", "pidof", pkg).strip().split(" ")[0]


def cpu_seconds(p):
    """utime + stime of the process, in seconds (clock ticks are 100 a second on Android)."""
    stat = adb("shell", "cat", f"/proc/{p}/stat").split(")")[-1].split()
    return (int(stat[11]) + int(stat[12])) / 100.0 if len(stat) > 12 else None


def pss_kb(pkg):
    for line in adb("shell", "dumpsys", "meminfo", pkg, timeout=60).splitlines():
        if line.strip().startswith("TOTAL PSS:") or line.strip().startswith("TOTAL:"):
            parts = line.replace(":", " ").split()
            for k, w in enumerate(parts):
                if w.isdigit():
                    return int(w)
    return None


def main():
    pkg, trace, out = sys.argv[1:4]
    first = int(sys.argv[4]) if len(sys.argv) > 4 else 0
    limit = int(sys.argv[5]) if len(sys.argv) > 5 else 10 ** 9
    os.makedirs(out, exist_ok=True)
    rows = list(csv.DictReader(open(trace)))[first:]
    rows = rows[:limit]
    if not rows or any(int(r["t"]) != first+i or r["fix"] not in ("0", "1") for i, r in enumerate(rows)):
        raise ValueError("Expected a continuous 1 Hz trace")
    if adb("shell", "getprop", "ro.kernel.qemu").strip() != "1":
        raise RuntimeError("Replay only runs on an Android emulator")
    driver = "com.drivemate.scorecard"
    package = ["adb", "shell", "appops", "set", driver, "android:mock_location"]
    subprocess.run(["adb", "install", "-r", "-t", "gps.apk"], check=True)
    data = "".join(",".join(r[k] for k in ("t", "lat", "lon", "acc", "speed", "bearing", "fix")) + "\n" for r in rows)
    subprocess.run(["adb", "shell", "-T", f"run-as {driver} sh -c 'mkdir -p files && rm -f files/finished files/release && cat > files/trace.csv'"],
                   input=data, text=True, check=True)
    samples, shots = [], 0
    heap_at, dumped = float(os.environ.get("HEAP_AT", "240")), False
    last = next(row for row in reversed(rows) if row["fix"] == "1")
    returned = False
    p = pid(pkg)
    cpu0 = cpu_seconds(p) if p else None
    subprocess.run(package + ["allow"], check=True)
    t0 = time.monotonic()
    try:
        with subprocess.Popen(["adb", "shell", "am", "instrument", "-w", "-e", "limit", str(len(rows)),
                               driver + "/.GpsReplay"], stdout=subprocess.PIPE, stderr=subprocess.STDOUT,
                              text=True) as process:
            while process.poll() is None:
                elapsed = time.monotonic() - t0
                if elapsed > len(rows) * 1.5 + 90:
                    process.kill()
                    raise TimeoutError("Emulator GPS replay stalled")
                # Move the underlying emulator GPS while test fixes still mask it. Removing the
                # test provider must not send a driver who just arrived back to the origin.
                if elapsed >= len(rows) - 3 and not returned and "ready" in adb(
                        "shell", f"run-as {driver} cat files/finished"):
                    subprocess.run(["adb", "emu", "geo", "fix", last["lon"], last["lat"], "60", "12", "0"],
                                   timeout=15, check=True)
                    subprocess.run(["adb", "shell", f"run-as {driver} touch files/release"], check=True)
                    returned = True
                if elapsed >= len(samples)*30 and elapsed < len(rows):
                    now = pid(pkg)
                    samples.append({"s": round(elapsed, 1), "running": bool(now), "pid_changed": bool(now and now != p),
                                    "pss_kb": pss_kb(pkg) if now else None, "cpu_s": cpu_seconds(now) if now else None})
                if not dumped and elapsed >= heap_at and elapsed < len(rows) and pid(pkg):
                    # One heap picture mid-drive: what fills the Java heap when memory climbs.
                    adb("shell", "am", "dumpheap", pkg, "/data/local/tmp/app.hprof", timeout=120)
                    time.sleep(8)
                    adb("pull", "/data/local/tmp/app.hprof", os.path.join(out, "app.hprof"), timeout=300)
                    adb("shell", "rm", "-f", "/data/local/tmp/app.hprof")
                    dumped = True
                if elapsed >= shots*120 and elapsed < len(rows):
                    name = f"shot{shots:03d}.png"
                    adb("shell", "screencap", "-p", "/data/local/tmp/" + name)
                    adb("pull", "/data/local/tmp/" + name, os.path.join(out, name))
                    shots += 1
                time.sleep(0.5)
            output = process.stdout.read()
    finally:
        subprocess.run(package + ["default"], check=True)
    wall = time.monotonic() - t0
    print(output)
    m = re.search(r"replay=(\d+),(\d+),(\d+)", output)
    if not returned or not m or "INSTRUMENTATION_CODE: -1" not in output or int(m[1]) != len(rows) or int(m[2]) != sum(int(r["fix"]) for r in rows):
        raise RuntimeError("GPS delivery incomplete")
    end = pid(pkg)
    cpu1 = cpu_seconds(end) if end and end == p else None
    result = {"package": pkg, "trace": os.path.basename(trace), "seconds_played": len(rows),
              "delivered": int(m[2]), "max_lag_ms": int(m[3]), "wall_s": round(wall, 1),
              "start_pid": p, "end_pid": end, "samples": samples,
              "cpu_s": round(cpu1 - cpu0, 2) if cpu1 is not None and cpu0 is not None else None}
    with open(os.path.join(out, "feed.json"), "w") as f:
        json.dump(result, f)
    print(json.dumps({k: v for k, v in result.items() if k != "samples"}))


if __name__ == "__main__":
    main()
