#!/usr/bin/env python3
"""make_traces.py OSRM_URL ROUTES.json OUT_DIR

Makes repeatable 1 Hz phone-GPS traces for each scorecard test route, from OSRM's route on the pinned UK map:
  <id>-clean   the planned route
  <id>-wrong1  a wrong turn at about 35% of the way, then on to the destination
  <id>-wrong2  the same at about 70%
GPS error is a slowly wandering offset (as real receivers show), sized by the route's gps_sigma_m. There are no fixes
inside tunnels, and the first fixes after a tunnel are poor. Each trace is a CSV with the true position beside the
reported one, plus a GPX of the reported fixes for the emulator, and traces.json describes them all.
"""
import csv
import json
import math
import os
import random
import sys
import urllib.request

R = 6371008.8


def dist(a, b):
    la1, lo1, la2, lo2 = map(math.radians, (a[0], a[1], b[0], b[1]))
    h = math.sin((la2 - la1) / 2) ** 2 + math.cos(la1) * math.cos(la2) * math.sin((lo2 - lo1) / 2) ** 2
    return 2 * R * math.asin(min(1, math.sqrt(h)))


def bearing(a, b):
    la1, la2, dl = math.radians(a[0]), math.radians(b[0]), math.radians(b[1] - a[1])
    y = math.sin(dl) * math.cos(la2)
    x = math.cos(la1) * math.sin(la2) - math.sin(la1) * math.cos(la2) * math.cos(dl)
    return (math.degrees(math.atan2(y, x)) + 360) % 360


def move(p, brg, metres):
    la, lo, b, d = math.radians(p[0]), math.radians(p[1]), math.radians(brg), metres / R
    la2 = math.asin(math.sin(la) * math.cos(d) + math.cos(la) * math.sin(d) * math.cos(b))
    lo2 = lo + math.atan2(math.sin(b) * math.sin(d) * math.cos(la), math.cos(d) - math.sin(la) * math.sin(la2))
    return [math.degrees(la2), math.degrees(lo2)]


def osrm(url, points, bearings=None):
    coords = ";".join(f"{lon:.6f},{lat:.6f}" for lat, lon in points)
    q = "overview=full&geometries=geojson&steps=true&annotations=duration,distance"
    if bearings:
        q += "&bearings=" + ";".join(f"{round(b)},25" if b is not None else "" for b in bearings)
    with urllib.request.urlopen(f"{url}/route/v1/driving/{coords}?{q}", timeout=120) as r:
        res = json.load(r)
    if res.get("code") != "Ok":
        raise RuntimeError(res.get("code"))
    return res["routes"][0]


def path_of(route):
    """Points with the speed of the segment that leaves them and whether that segment is in a tunnel."""
    pts = [[c[1], c[0]] for c in route["geometry"]["coordinates"]]
    speeds = []
    for leg in route["legs"]:
        a = leg["annotation"]
        speeds += [d / t if t > 0 else 1.0 for d, t in zip(a["distance"], a["duration"])]
    speeds = (speeds + [speeds[-1] if speeds else 10.0] * len(pts))[: len(pts)]
    along = [0.0]
    for i in range(1, len(pts)):
        along.append(along[-1] + dist(pts[i - 1], pts[i]))
    tunnel = [False] * len(pts)
    for leg in route["legs"]:
        for s in leg["steps"]:
            xs = s.get("intersections", [])
            for k, x in enumerate(xs):
                if "tunnel" not in (x.get("classes") or []):
                    continue
                start = nearest(pts, along, [x["location"][1], x["location"][0]])
                end_loc = xs[k + 1]["location"] if k + 1 < len(xs) else s["geometry"]["coordinates"][-1] if "geometry" in s else None
                end = nearest(pts, along, [end_loc[1], end_loc[0]]) if end_loc else start
                for i in range(start, max(start, end)):
                    tunnel[i] = True
    return pts, speeds, tunnel


def nearest(pts, along, p):
    return min(range(len(pts)), key=lambda i: dist(pts[i], p))


def wrong_turn(url, route, fraction):
    """The first junction past the fraction with a legal exit other than the route's; the trace takes that exit."""
    total = route["distance"]
    at = 0.0
    for leg in route["legs"]:
        for s in leg["steps"]:
            if at >= total * fraction and s["maneuver"]["type"] not in ("arrive", "depart"):
                for x in s.get("intersections", []):
                    if "motorway" in (x.get("classes") or []):
                        continue
                    out = x["bearings"][x["out"]] if "out" in x else None
                    inn = x["bearings"][x["in"]] if "in" in x else None
                    for k, b in enumerate(x["bearings"]):
                        if not x["entry"][k] or k == x.get("out") or k == x.get("in"):
                            continue
                        if out is not None and abs((b - out + 180) % 360 - 180) < 30:
                            continue
                        loc = [x["location"][1], x["location"][0]]
                        before = move(loc, ((inn if inn is not None else b) + 180) % 360, 40) if inn is not None else loc
                        return {"junction": loc, "before": before, "wrong_bearing": b,
                                "arrive_bearing": ((inn + 180) % 360) if inn is not None else None, "at_m": round(at)}
            at += s["distance"]
    return None


def compose(url, t, clean, fraction):
    w = wrong_turn(url, clean, fraction)
    if not w:
        return None, None
    pts, speeds, tunnel = path_of(clean)
    along = [0.0]
    for i in range(1, len(pts)):
        along.append(along[-1] + dist(pts[i - 1], pts[i]))
    cut = nearest(pts, along, w["before"])
    target = move(w["junction"], w["wrong_bearing"], 220)
    detour = osrm(url, [w["before"], target, t["to"]], [w["arrive_bearing"], None, None])
    dp, ds, dt = path_of(detour)
    return (pts[:cut] + dp, speeds[:cut] + ds, tunnel[:cut] + dt), w


def walk(pts, speeds, tunnel, sigma, seed):
    """Truth at 1 Hz along the path, and what a phone would report."""
    rng = random.Random(seed)
    rows, t, i, frac, ex, ey, poor = [], 0, 0, 0.0, 0.0, 0.0, 0
    rho = 0.92
    pos = pts[0]
    while i < len(pts) - 1:
        seg = dist(pts[i], pts[i + 1])
        v = max(1.5, speeds[i])
        step = v
        while step > 0 and i < len(pts) - 1:
            seg = dist(pts[i], pts[i + 1]) or 1e-6
            left = seg * (1 - frac)
            if step < left:
                frac += step / seg
                step = 0
            else:
                step -= left
                i += 1
                frac = 0.0
        if i >= len(pts) - 1:
            pos, head = pts[-1], bearing(pts[-2], pts[-1])
        else:
            a, b = pts[i], pts[i + 1]
            pos = [a[0] + (b[0] - a[0]) * frac, a[1] + (b[1] - a[1]) * frac]
            head = bearing(a, b)
        inside = tunnel[min(i, len(tunnel) - 1)]
        if inside:
            poor = 4                      # the first three fixes after a tunnel are poor
        elif poor:
            poor -= 1
        s = sigma * (4 if poor and not inside else 1)
        ex = rho * ex + math.sqrt(1 - rho * rho) * rng.gauss(0, s)
        ey = rho * ey + math.sqrt(1 - rho * rho) * rng.gauss(0, s)
        rep = move(move(pos, 90, ex), 0, ey)
        rows.append({"t": t, "lat": round(rep[0], 7), "lon": round(rep[1], 7), "acc": round(1.5 * s, 1),
                     "speed": round(max(0.0, v + rng.gauss(0, 0.3)), 2), "bearing": round(head, 1), "fix": 0 if inside else 1,
                     "true_lat": round(pos[0], 7), "true_lon": round(pos[1], 7), "tunnel": int(inside)})
        t += 1
    return rows


def write(out_dir, name, rows):
    with open(os.path.join(out_dir, name + ".csv"), "w", newline="") as f:
        w = csv.DictWriter(f, fieldnames=list(rows[0]))
        w.writeheader()
        w.writerows(rows)
    with open(os.path.join(out_dir, name + ".gpx"), "w") as f:
        f.write('<?xml version="1.0"?>\n<gpx version="1.1" creator="DriveMate scorecard"><trk><trkseg>\n')
        for r in rows:
            if r["fix"]:
                f.write(f'<trkpt lat="{r["lat"]}" lon="{r["lon"]}"><time>2026-01-01T{r["t"] // 3600:02d}:{r["t"] // 60 % 60:02d}:{r["t"] % 60:02d}Z</time></trkpt>\n')
        f.write("</trkseg></trk></gpx>\n")


def main():
    url, routes_path, out_dir = sys.argv[1:4]
    os.makedirs(out_dir, exist_ok=True)
    summary = []
    for n, t in enumerate(json.load(open(routes_path))["routes"]):
        clean = osrm(url, [t["from"], t["to"]])
        pts, speeds, tunnel = path_of(clean)
        variants = [("clean", (pts, speeds, tunnel), None)]
        for k, frac in ((1, 0.35), (2, 0.70)):
            path, w = compose(url, t, clean, frac)
            if path:
                variants.append((f"wrong{k}", path, w))
        for v, (p, s, tu), w in variants:
            rows = walk(p, s, tu, t["gps_sigma_m"], seed=1000 * n + len(v) + (w["at_m"] if w else 0))
            name = f"{t['id']}-{v}"
            write(out_dir, name, rows)
            summary.append({"trace": name, "route": t["id"], "seconds": len(rows),
                            "fixes": sum(r["fix"] for r in rows), "tunnel_seconds": sum(r["tunnel"] for r in rows),
                            "wrong_turn": w})
            print(f"{name}: {len(rows)} s, {sum(r['tunnel'] for r in rows)} s in tunnel" + (f", wrong turn at {w['at_m']} m" if w else ""))
    json.dump(summary, open(os.path.join(out_dir, "traces.json"), "w"), indent=1)


if __name__ == "__main__":
    main()
