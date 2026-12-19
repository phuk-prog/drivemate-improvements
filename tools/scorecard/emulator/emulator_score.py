#!/usr/bin/env python3
"""emulator_score.py APP TRACE.csv RUN_DIR OUT.json

Turns one emulator replay (run_app.sh) into scorecard numbers: cold start, closes and crashes, memory, CPU time per
hour, UI frames, and for DriveMate also how well it placed the car, how fast it rerouted after the wrong turn, and
how far before each manoeuvre it spoke.
"""
import csv
import hashlib
from pathlib import Path
import json
import math
import os
import re
import sys


def dist(a, b):
    la1, lo1, la2, lo2 = map(math.radians, (a[0], a[1], b[0], b[1]))
    h = math.sin((la2 - la1) / 2) ** 2 + math.cos(la1) * math.cos(la2) * math.sin((lo2 - lo1) / 2) ** 2
    return 12742018 * math.asin(min(1, math.sqrt(h)))


def read(path):
    return open(path, errors="replace").read() if os.path.exists(path) else ""


def number(pattern, text, cast=float):
    m = re.search(pattern, text)
    return cast(m.group(1)) if m else None


def point_along(route, metres):
    for (a, da), (b, db) in zip(route, route[1:]):
        if db >= metres:
            t = 0 if db == da else (metres - da) / (db - da)
            return [a[0] + (b[0] - a[0]) * t, a[1] + (b[1] - a[1]) * t]
    return route[-1][0] if route else None


def off_line(p, route):
    # DriveTrace thins long roads. A car midway along a 500 m straight is still on that road.
    kx = 111320.0 * math.cos(math.radians(p[0]))
    best = float("inf")
    for (a, _), (b, _) in zip(route, route[1:]):
        x, y = (p[1]-a[1])*kx, (p[0]-a[0])*110540
        dx, dy = (b[1]-a[1])*kx, (b[0]-a[0])*110540
        t = max(0, min(1, (x*dx + y*dy) / (dx*dx + dy*dy or 1)))
        best = min(best, (x-dx*t)**2 + (y-dy*t)**2)
    return math.sqrt(best)


def problems(app, nav, feed, seconds, fixes):
    errors = []
    if nav.get("app") != app or nav.get("verified") is not True:
        errors.append("unverified navigation")
    if feed.get("seconds_played") != seconds or feed.get("delivered") != fixes or not fixes:
        errors.append("incomplete GPS replay")
    if not feed.get("start_pid") or not feed.get("samples"):
        errors.append("missing process evidence")
    if feed.get("max_lag_ms", 1000) >= 1000:
        errors.append("GPS delivery missed a full tick")
    return errors


def drive_trace(run, truth):
    """Matched positions, reroute time and prompt distances from DriveMate's own drive trace."""
    with open(os.path.join(run, "drive-trace.csv"), errors="replace") as f:
        rows = list(csv.reader(l for l in f if not l.startswith("#")))
    rows = [r for r in rows if len(r) >= 12 and r[0] != "seconds"]
    route = [([float(r[2]), float(r[3])], float(r[9])) for r in rows if r[1] == "ROUTE"]
    instr = sorted(float(r[9]) for r in rows if r[1] == "ROUTE_INSTRUCTIONS")
    fixes = []
    joined = set()
    for r in rows:
        if r[1] != "FIX":
            continue
        key = (round(float(r[2]), 5), round(float(r[3]), 5))
        # Ignore repeated callbacks for the same one-second input.
        if key not in truth or key in joined:
            continue
        joined.add(key)
        fixes.append({"confident": r[8] == "yes", "s": float(r[0]), "p": [float(r[2]), float(r[3])], "truth": truth.get(key),
                      "along": float(r[9]) if r[9] not in ("", "NaN") else None,
                      "off": float(r[10]) if r[10] not in ("", "NaN") else None, "match": r[7]})
    out = {"route_points": len(route), "fixes_traced": sum(r[1] == "FIX" for r in rows), "fixes_joined": sum(1 for f in fixes if f["truth"])}
    # Only one route snapshot is recorded. Measure the original route until the first departure.
    left = next((f for f in fixes if route and off_line(f["truth"], route) > 40), None)
    original = [f for f in fixes if left is None or f["s"] < left["s"]]
    # Placed: the matched point (the route at along_m) within 7 m of the truth, while the car is on the planned route.
    placed = [dist(point_along(route, f["along"]), f["truth"]) for f in original
              if f["confident"] and f["truth"] and f["along"] is not None and f["off"] is not None and f["off"] < 30 and route
              and off_line(f["truth"], route) < 15]
    out["placed_samples"] = len(placed)
    out["placed_pct"] = round(100 * sum(d <= 7 for d in placed) / len(placed), 2) if placed else None
    out["placed_median_m"] = round(sorted(placed)[len(placed) // 2], 1) if placed else None
    # Reroute: from the truth leaving the planned route to the app showing the car back on a route.
    if left:
        back = next((f for f in fixes if f["s"] > left["s"] and f["confident"] and f["off"] is not None and f["off"] < 15
                     and f["truth"] and off_line(f["truth"], route) > 40), None)
        out["reroute_s"] = round(back["s"] - left["s"], 1) if back else None
        out["rerouted"] = bool(back)
    # The speech request carries text and an ID. Playback is confirmed by VOICE:START with that ID.
    requests, prompts = {}, []
    for r in rows:
        if r[1].startswith("VOICE:SPEAK "):
            requests[r[1].split(" ", 1)[1]] = r[11]
        if r[1] != "VOICE:START" or r[11] not in requests:
            continue
        sec = float(r[0])
        before = [f for f in original if 0 <= sec-f["s"] <= 3 and f["confident"] and f["along"] is not None]
        metres = None
        if before and (not left or sec < left["s"]):
            along = before[-1]["along"]
            nxt = next((a for a in instr if a > along + 5), None)
            metres = round(nxt - along) if nxt else None
        prompts.append({"s": sec, "text": requests.pop(r[11])[:120], "metres_before": metres})
    out["prompts"] = prompts
    out["prompt_count"] = len(prompts)
    return out


def main():
    app, trace, run, out_path = sys.argv[1:5]
    t = list(csv.DictReader(Path(trace).read_text().splitlines()))
    truth = {(round(round(float(r["lat"]), 6), 5), round(round(float(r["lon"]), 6), 5)): [float(r["true_lat"]), float(r["true_lon"])]
             for r in t if r["fix"] == "1"}
    feed = json.load(open(os.path.join(run, "feed.json"))) if os.path.exists(os.path.join(run, "feed.json")) else {}
    nav = json.loads(read(os.path.join(run, "navigation.json")) or "{}")
    errors = problems(app, nav, feed, len(t), sum(r["fix"] == "1" for r in t))
    samples = feed.get("samples", [])
    pss = [s["pss_kb"] for s in samples if s.get("pss_kb")]
    gfx = read(os.path.join(run, "gfxinfo.txt"))
    res = {"app": app, "trace": os.path.basename(trace)[:-4],
           "cold_start_ms": number(r"TotalTime:\s*(\d+)", read(os.path.join(run, "start.txt")), int),
           "seconds_played": feed.get("seconds_played"),
           "closed": read(os.path.join(run, "state.txt")).strip() != "running" or any(not s["running"] for s in samples),
           "restarted": feed.get("start_pid") != feed.get("end_pid") or any(s.get("pid_changed") for s in samples),
           "fatal_exceptions": number(r"(\d+)", read(os.path.join(run, "fatal.txt")), int),
           "pss_start_mb": round(pss[0] / 1024, 1) if pss else None,
           "pss_max_mb": round(max(pss) / 1024, 1) if pss else None,
           "pss_end_mb": round(pss[-1] / 1024, 1) if pss else None,
           "cpu_s_per_hour": round(feed["cpu_s"] / feed["wall_s"] * 3600, 1) if feed.get("cpu_s") and feed.get("wall_s") else None,
           "ui_frames": number(r"Total frames rendered:\s*(\d+)", gfx, int),
           "ui_janky_pct": number(r"Janky frames:\s*\d+\s*\(([\d.]+)%\)", gfx),
           "ui_frame_p90_ms": number(r"90th percentile:\s*(\d+)ms", gfx, int)}
    if not res["ui_frames"]:
        res["ui_janky_pct"] = res["ui_frame_p90_ms"] = None
    if app != "drivemate" and Path("apps/version.txt").exists():
        res["build"] = Path("apps/version.txt").read_text().splitlines()
    if app == "drivemate" and os.path.exists(os.path.join(run, "drive-trace.csv")):
        try:
            res["drive"] = drive_trace(run, truth)
        except Exception as e:  # noqa: BLE001 - a damaged trace is a finding, not a crash of the scorer
            res["drive"] = {"error": str(e)[:200]}
    if app == "drivemate":
        drive = res.get("drive", {})
        if drive.get("route_points", 0) < 2 or drive.get("fixes_joined", 0) < 2:
            errors.append("no usable DriveMate route and GPS trace")
    if res["fatal_exceptions"] is None or not read(os.path.join(run, "state.txt")).strip():
        errors.append("missing exit evidence")
    res.update(valid=not errors, problems=errors, trace_sha256=hashlib.sha256(Path(trace).read_text().encode()).hexdigest(),
               max_lag_ms=feed.get("max_lag_ms"), delivered=feed.get("delivered"))
    Path(out_path).write_text(json.dumps(res, indent=1))
    print(json.dumps({k: v for k, v in res.items() if k != "drive"}))
    if "drive" in res:
        print(json.dumps({k: v for k, v in res["drive"].items() if k != "prompts"}))


    if errors:
        raise SystemExit("Invalid simulation: " + ", ".join(errors))


if __name__ == "__main__":
    main()
