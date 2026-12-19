#!/usr/bin/env python3
"""journeys.py ROADS.osm.pbf OUT.json [tune|held|proof]: repeatable UK journeys between points on public car roads.

The tune set is used while fixing. The held-back set is only run to prove a result."""
import json
import math
import random
import sys

SEEDS = {"tune": 20261212, "held": 77031}
# band: (number of journeys, straight-line km from, to). "vlong" is about 200 road miles and more.
BANDS = {"short": (400, 1, 12), "medium": (300, 12, 50), "long": (200, 50, 150), "vlong": (100, 300, 650)}
ROADS = {"motorway", "trunk", "primary", "secondary", "tertiary", "unclassified", "residential", "living_street"}
CLOSED = {"no", "private", "agricultural", "forestry", "delivery", "customers", "permit", "military", "emergency"}

# The proof run: sets of 1,000 journeys never used while fixing. The first ten are scored in full; all thirty are
# checked for law-breaking. Seeds 910001-960030 were fixed against, so they are tuning data now.
PROOF_SEEDS = range(970001, 970031)

def public(tags):
    if tags.get("highway") not in ROADS:
        return False
    for key in ("motorcar", "motor_vehicle", "vehicle", "access"):
        if tags.get(key):
            return tags.get(key) not in CLOSED
    return True

def km(a, b):
    la1, lo1, la2, lo2 = map(math.radians, (a[0], a[1], b[0], b[1]))
    h = math.sin((la2 - la1) / 2) ** 2 + math.cos(la1) * math.cos(la2) * math.sin((lo2 - lo1) / 2) ** 2
    return 12742 * math.asin(math.sqrt(h))

def ireland(p):
    return 54.0 <= p[0] <= 55.35 and p[1] <= -5.4

def build(points, seed, bands=BANDS):
    """Start points are spread like the roads are. Both ends are on the same island."""
    rng = random.Random(seed)
    grid = {}
    for p in points:
        grid.setdefault((int(p[0] * 5), int(p[1] * 5)), []).append(p)
    cells = sorted(grid)

    def near(p, limit):
        reach_lat, reach_lon = int(limit / 22) + 1, int(limit / 12) + 1
        y, x = int(p[0] * 5), int(p[1] * 5)
        return [c for c in cells if abs(c[0] - y) <= reach_lat and abs(c[1] - x) <= reach_lon]

    out = []
    for band, (count, low, high) in bands.items():
        made, tries = 0, 0
        while made < count:
            tries += 1
            if tries > count * 500:
                raise SystemExit(f"could not fill {band}: {made}")
            a = rng.choice(points)
            close = near(a, high) if high <= 150 else None
            b = rng.choice(grid[rng.choice(close)]) if close else rng.choice(points)
            d = km(a, b)
            if not low <= d < high or ireland(a) != ireland(b):
                continue
            middle = ((a[0] + b[0]) / 2, (a[1] + b[1]) / 2)
            around = near(middle, max(5, d / 10))
            stops = [p for c in around for p in grid[c] if km(p, middle) <= max(5, d / 10)]
            out.append({"id": f"{band}-{made:03d}", "set": "uk", "band": band, "o": list(a), "d": list(b),
                        "via": list(rng.choice(stops) if stops else a), "crow_m": round(d * 1000)})
            made += 1
    return out

def road_points(pbf, seed, wanted=200_000):
    import osmium
    rng = random.Random(seed)
    kept, seen = [], 0

    class Sample(osmium.SimpleHandler):
        def way(self, w):
            nonlocal seen
            if not public(w.tags):
                return
            nodes = list(w.nodes)
            node = nodes[rng.randrange(len(nodes))]
            if not node.location.valid():
                return
            point = (round(node.location.lat, 6), round(node.location.lon, 6))
            seen += 1
            if len(kept) < wanted:
                kept.append(point)
            elif rng.randrange(seen) < wanted:
                kept[rng.randrange(wanted)] = point

    Sample().apply_file(pbf, locations=True)
    return kept

if __name__ == "__main__":
    pbf, out = sys.argv[1:3]
    name = sys.argv[3] if len(sys.argv) > 3 else "tune"
    if name == "proof":   # OUT0.json ... OUT29.json
        points = road_points(pbf, PROOF_SEEDS[0])
        for n, seed in enumerate(PROOF_SEEDS):
            with open(f"{out}{n}.json", "w") as f:
                json.dump(build(points, seed), f)
        sys.exit(print(f"{len(PROOF_SEEDS)} x 1000 journeys"))
    seed = SEEDS[name]
    pairs = build(road_points(pbf, seed), seed)
    with open(out, "w") as f:
        json.dump(pairs, f)
    print(f"{len(pairs)} journeys")
