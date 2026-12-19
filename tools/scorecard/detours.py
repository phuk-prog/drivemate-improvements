"""Choose two different legal exits on the clean OSRM path. Verify the returned geometry before splicing."""
import math
import urllib.error


def angle(a, b):
    return abs((a - b + 180) % 360 - 180)


def candidates(route, pts, fraction, used):
    from make_traces import dist
    along, index = [0.0], {}
    for i, p in enumerate(pts):
        index.setdefault(tuple(p), []).append(i)
        if i:
            along.append(along[-1] + dist(pts[i-1], p))
    total = along[-1]
    options = []
    cursor = 0
    for leg in route["legs"]:
        for step in leg["steps"]:
            for x in step.get("intersections", []):
                loc = x["location"][::-1]
                pos = next((i for i in index.get(tuple(loc), ()) if i >= cursor), None)
                if pos is None:
                    continue
                cursor = pos
                if "out" not in x or "in" not in x or not 100 < along[pos] < total-100:
                    continue
                if any(abs(along[pos]-w["at_m"]) < 150 or dist(loc, w["junction"]) < 100 for w in used):
                    continue
                for k, b in enumerate(x["bearings"]):
                    if not x["entry"][k] or k in (x["out"], x["in"]):
                        continue
                    # A missed motorway exit can mean continuing straight at a small fork angle.
                    if angle(b, x["bearings"][x["out"]]) < 10:
                        continue
                    options.append({"junction": loc, "wrong_bearing": b, "at_m": round(along[pos]), "cut": pos})
    yield from sorted(options, key=lambda w: abs(w["at_m"] - fraction*total))


def departure_ok(w, detour, original):
    from make_traces import dist, bearing
    if len(detour) < 2 or dist(detour[0], w["junction"]) > 3:
        return False
    first = next((p for p in detour if dist(p, detour[0]) > 3), None)
    if not first or angle(bearing(detour[0], first), w["wrong_bearing"]) > 35:
        return False
    # Reject snaps to the planned route and turns that immediately return to it.
    kx = math.cos(math.radians(w["junction"][0])) * 111320
    def xy(p):
        return p[1]*kx, p[0]*110540
    line = list(map(xy, original))
    def away(p):
        x, y = xy(p)
        for (a, b), (c, d) in zip(line, line[1:]):
            dx, dy = c-a, d-b
            t = max(0, min(1, ((x-a)*dx + (y-b)*dy) / (dx*dx + dy*dy or 1)))
            if math.hypot(x-a-t*dx, y-b-t*dy) <= 50:
                return False
        return True
    return any(away(p) for p in detour[1:80] if dist(p, detour[0]) < 1200)


def compose(url, t, clean, fraction, used):
    from make_traces import osrm, move, path_of
    pts, speeds, tunnel = path_of(clean)
    for w in candidates(clean, pts, fraction, used):
        b = w["wrong_bearing"]
        target = move(w["junction"], b, 220)
        try:
            detour = osrm(url, [w["junction"], target, t["to"]], [b, None, None])
        except urllib.error.HTTPError as e:
            if e.code != 400:
                raise
            continue
        dp, ds, dt = path_of(detour)
        if not departure_ok(w, dp, pts):
            continue
        cut = w.pop("cut")
        return (pts[:cut] + dp, speeds[:cut] + ds, tunnel[:cut] + dt), w
    raise ValueError(f"{t['id']}: no distinct, connected wrong turn near {fraction}")


def generate():
    import json, os, sys
    from make_traces import osrm, path_of, walk, write
    url, routes_path, out_dir = sys.argv[1:4]
    os.makedirs(out_dir, exist_ok=True)
    summary = []
    for n, t in enumerate(json.load(open(routes_path))["routes"]):
        clean = osrm(url, [t["from"], t["to"]])
        pts, speeds, tunnel = path_of(clean)
        variants = [("clean", (pts, speeds, tunnel), None)]
        used = []
        for k, frac in ((1, 0.35), (2, 0.70)):
            path, w = compose(url, t, clean, frac, used)
            used.append(w)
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
    generate()
