#!/usr/bin/env python3
"""feed.py PACKAGE TRACE.csv OUT_DIR [START_ROW] [MAX_SECONDS]

Plays a scorecard GPS trace into the running emulator at one fix a second (no fixes inside tunnels), and while it
plays samples the app every 30 s: memory (PSS), CPU time used, and whether it is still running. A screenshot is
taken every 2 minutes. Writes OUT_DIR/feed.json with the samples and the wall-clock time each trace second was sent.
"""
import csv
import json
import os
import subprocess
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
    samples, sent, shots = [], [], 0
    p = pid(pkg)
    cpu0, t0 = (cpu_seconds(p) if p else None), time.time()
    for k, r in enumerate(rows):
        if k >= limit:
            break
        tick = time.time()
        if r["fix"] == "1":
            knots = float(r["speed"]) * 1.943844
            adb("emu", "geo", "fix", r["lon"], r["lat"], "60", "12", f"{knots:.2f}", timeout=10)
        sent.append([int(r["t"]), round(tick - t0, 2)])
        if k % 30 == 0:
            now = pid(pkg)
            samples.append({"s": round(tick - t0), "running": bool(now), "pid_changed": bool(p and now and now != p),
                            "pss_kb": pss_kb(pkg) if now else None, "cpu_s": cpu_seconds(now) if now else None})
            if not now:
                print(f"app not running at {round(tick - t0)} s")
        if k % 120 == 0:
            adb("shell", "screencap", "-p", f"/data/local/tmp/shot{shots:03d}.png")
            adb("pull", f"/data/local/tmp/shot{shots:03d}.png", os.path.join(out, f"shot{shots:03d}.png"))
            shots += 1
        time.sleep(max(0.0, 1.0 - (time.time() - tick)))
    end = pid(pkg)
    result = {"package": pkg, "trace": os.path.basename(trace), "seconds_played": len(sent),
              "wall_s": round(time.time() - t0, 1), "start_pid": p, "end_pid": end,
              "cpu_s": round(cpu_seconds(end) - cpu0, 2) if end and cpu0 is not None and end == p else None,
              "samples": samples, "sent": sent}
    json.dump(result, open(os.path.join(out, "feed.json"), "w"))
    print(json.dumps({k: v for k, v in result.items() if k not in ("samples", "sent")}))


if __name__ == "__main__":
    main()
