#!/usr/bin/env python3
"""emulator_score.py APP TRACE.csv RUN_DIR OUT.json

Turns one emulator replay (run_app.sh) into scorecard numbers: cold start, closes and crashes, memory, CPU time per
hour, UI frames, and for DriveMate also how well it placed the car, how fast it rerouted after the wrong turn, and
how far before each manoeuvre it spoke.
"""
import csv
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
    return min(dist(p, q) for q, _ in route) if route else None


def drive_trace(run, truth):
    """Matched positions, reroute time and prompt distances from DriveMate's own drive trace."""
    rows = [r for r in csv.reader(l for l in open(os.path.join(run, "drive-trace.csv"), errors="replace") if not l.startswith("#"))]
    rows = [r for r in rows if len(r) >= 12 and r[0] != "seconds"]
    route = [([float(r[2]), float(r[3])], float(r[9])) for r in rows if r[1] == "ROUTE"]
    instr = sorted(float(r[9]) for r in rows if r[1] == "ROUTE_INSTRUCTIONS")
    fixes = []
    for r in rows:
        if r[1] != "FIX":
            continue
        key = (round(float(r[2]), 5), round(float(r[3]), 5))
        fixes.append({"s": float(r[0]), "p": [float(r[2]), float(r[3])], "truth": truth.get(key),
                      "along": float(r[9]) if r[9] not in ("", "NaN") else None,
                      "off": float(r[10]) if r[10] not in ("", "NaN") else None, "match": r[7]})
    out = {"route_points": len(route), "fixes_traced": len(fixes), "fixes_joined": sum(1 for f in fixes if f["truth"])}
    # Placed: the matched point (the route at along_m) within 7 m of the truth, while the car is on the planned route.
    placed = [dist(point_along(route, f["along"]), f["truth"]) for f in fixes
              if f["truth"] and f["along"] is not None and f["off"] is not None and f["off"] < 30 and route
              and off_line(f["truth"], route) < 15]
    out["placed_pct"] = round(100 * sum(d <= 7 for d in placed) / len(placed), 2) if placed else None
    out["placed_median_m"] = round(sorted(placed)[len(placed) // 2], 1) if placed else None
    # Reroute: from the truth leaving the planned route to the app showing the car back on a route.
    left = next((f for f in fixes if f["truth"] and route and off_line(f["truth"], route) > 40), None)
    if left:
        back = next((f for f in fixes if f["s"] > left["s"] and f["off"] is not None and f["off"] < 15
                     and f["truth"] and off_line(f["truth"], route) > 40), None)
        out["reroute_s"] = round(back["s"] - left["s"], 1) if back else None
        out["rerouted"] = bool(back)
    # Prompts: distance to the next manoeuvre when each instruction was spoken.
    prompts = []
    for r in rows:
        if r[1] == "VOICE:SPEAK":
            s = float(r[0])
            before = [f for f in fixes if f["s"] <= s and f["along"] is not None]
            if before:
                along = before[-1]["along"]
                nxt = next((a for a in instr if a > along + 5), None)
                prompts.append({"s": s, "text": r[11][:120], "metres_before": round(nxt - along) if nxt else None})
    out["prompts"] = prompts
    out["prompt_count"] = len(prompts)
    return out


def main():
    app, trace, run, out_path = sys.argv[1:5]
    t = list(csv.DictReader(open(trace)))
    truth = {(round(float(r["lat"]), 5), round(float(r["lon"]), 5)): [float(r["true_lat"]), float(r["true_lon"])]
             for r in t if r["fix"] == "1"}
    feed = json.load(open(os.path.join(run, "feed.json"))) if os.path.exists(os.path.join(run, "feed.json")) else {}
    samples = feed.get("samples", [])
    pss = [s["pss_kb"] for s in samples if s.get("pss_kb")]
    gfx = read(os.path.join(run, "gfxinfo.txt"))
    res = {"app": app, "trace": os.path.basename(trace)[:-4],
           "cold_start_ms": number(r"TotalTime:\s*(\d+)", read(os.path.join(run, "start.txt")), int),
           "seconds_played": feed.get("seconds_played"),
           "closed": read(os.path.join(run, "state.txt")).strip() != "running" or any(not s["running"] for s in samples),
           "restarted": any(s.get("pid_changed") for s in samples),
           "fatal_exceptions": number(r"(\d+)", read(os.path.join(run, "fatal.txt")), int),
           "pss_start_mb": round(pss[0] / 1024, 1) if pss else None,
           "pss_max_mb": round(max(pss) / 1024, 1) if pss else None,
           "pss_end_mb": round(pss[-1] / 1024, 1) if pss else None,
           "cpu_s_per_hour": round(feed["cpu_s"] / feed["wall_s"] * 3600, 1) if feed.get("cpu_s") and feed.get("wall_s") else None,
           "ui_frames": number(r"Total frames rendered:\s*(\d+)", gfx, int),
           "ui_janky_pct": number(r"Janky frames:\s*\d+\s*\(([\d.]+)%\)", gfx),
           "ui_frame_p90_ms": number(r"90th percentile:\s*(\d+)ms", gfx, int)}
    if app == "drivemate" and os.path.exists(os.path.join(run, "drive-trace.csv")):
        try:
            res["drive"] = drive_trace(run, truth)
        except Exception as e:  # noqa: BLE001 - a damaged trace is a finding, not a crash of the scorer
            res["drive"] = {"error": str(e)[:200]}
    json.dump(res, open(out_path, "w"), indent=1)
    print(json.dumps({k: v for k, v in res.items() if k != "drive"}))
    if "drive" in res:
        print(json.dumps({k: v for k, v in res["drive"].items() if k != "prompts"}))


if __name__ == "__main__":
    main()
