#!/usr/bin/env python3
"""match_traces.py VALHALLA_URL TRACE_DIR OUT.json

Valhalla's map matching on every scorecard trace, as the baseline for "is the car on the right road". A fix counts as
placed correctly when the matched point is within 7 m of where the car really was; worst_m is the largest miss.
"""
import csv
import json
import math
import os
import sys
import urllib.request

PLACED_M = 7.0


def dist(a, b):
    la1, lo1, la2, lo2 = map(math.radians, (a[0], a[1], b[0], b[1]))
    h = math.sin((la2 - la1) / 2) ** 2 + math.cos(la1) * math.cos(la2) * math.sin((lo2 - lo1) / 2) ** 2
    return 12742018 * math.asin(min(1, math.sqrt(h)))


def score(rows, matched):
    misses = [dist((float(r["true_lat"]), float(r["true_lon"])), m) for r, m in zip(rows, matched) if m]
    return {"fixes": len(rows), "matched": len(misses),
            "placed_pct": round(100 * sum(d <= PLACED_M for d in misses) / max(1, len(rows)), 2),
            "median_m": round(sorted(misses)[len(misses) // 2], 2) if misses else None,
            "worst_m": round(max(misses), 1) if misses else None}


def main():
    url, trace_dir, out = sys.argv[1:4]
    result = {}
    for name in sorted(f[:-4] for f in os.listdir(trace_dir) if f.endswith(".csv")):
        rows = [r for r in csv.DictReader(open(os.path.join(trace_dir, name + ".csv"))) if r["fix"] == "1"]
        matched = []
        for start in range(0, len(rows), 3000):       # under Valhalla's shape limit
            part = rows[start:start + 3000]
            body = {"shape": [{"lat": float(r["lat"]), "lon": float(r["lon"]), "time": int(r["t"])} for r in part],
                    "costing": "auto", "shape_match": "map_snap",
                    "trace_options": {"search_radius": 50, "gps_accuracy": max(float(r["acc"]) for r in part)},
                    "filters": {"attributes": ["matched.point", "matched.type"], "action": "include"}}
            req = urllib.request.Request(f"{url}/trace_attributes", json.dumps(body).encode(),
                                         {"Content-Type": "application/json"})
            try:
                with urllib.request.urlopen(req, timeout=300) as r:
                    pts = json.load(r).get("matched_points", [])
            except Exception as e:  # noqa: BLE001
                print(f"{name}: match failed: {e}")
                pts = []
            got = [(p["lat"], p["lon"]) if p.get("type") != "unmatched" else None for p in pts]
            matched += (got + [None] * len(part))[: len(part)]
        result[name] = score(rows, matched)
        print(name, result[name])
    json.dump(result, open(out, "w"), indent=1)


if __name__ == "__main__":
    main()
