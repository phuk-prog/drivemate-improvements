#!/usr/bin/env python3
"""reference.py pack IN_DIR OUT.json.gz | reference.py unpack REF.json.gz OUT_DIR

The comparison engines' and apps' answers change only when the pinned UK map changes, so they are built once (the
Scorecard reference workflow) and kept as one small file in tools/scorecard/reference/. The quick scorecard unpacks
it beside DriveMate's own results instead of rebuilding OSRM, GraphHopper, Valhalla or running other apps.
pack keeps every number and simplifies route lines to within 10 m, which is far inside the 20 m the scorer allows.
"""
import glob
import gzip
import json
import math
import os
import sys

from checks import ENGINES, validate


def simplify(points, tol_m=10.0):
    import numpy as np
    import shapely
    if len(points) < 3:
        return points
    lat0 = points[0][0]
    k = math.cos(math.radians(lat0)) * 111320.0
    p = np.asarray(points, dtype=float)
    line = shapely.simplify(shapely.linestrings(np.column_stack((p[:, 1] * k, p[:, 0] * 110540.0))), tol_m)
    xy = shapely.get_coordinates(line)
    return [[round(y / 110540.0, 5), round(x / k, 5)] for x, y in xy]


def pack(src, out):
    ref = {"map": json.load(open("tools/routing_core/snapshot.json"))["source_tag"],
           "pairs": json.load(open(os.path.join(src, "pairs.json"))), "engines": {}}
    for e in ENGINES:
        rows = os.path.join(src, f"{e}.json")
        if not os.path.exists(rows):
            continue
        data = json.load(open(rows))["rows"]
        for r in data:
            r.pop("node_ids", None)
            if r.get("geometry"):
                r["geometry"] = simplify(r["geometry"])
        steps = os.path.join(src, f"{e}_steps.json")
        ref["engines"][e] = {"rows": data, "steps": json.load(open(steps)) if os.path.exists(steps) else {}}
    for name in ("matching_valhalla.json", "traces.json", "engine_builds.json"):
        p = os.path.join(src, name)
        if os.path.exists(p):
            ref[name[:-5]] = json.load(open(p))
    ref["trace_csv"] = {os.path.basename(f)[:-4]: open(f).read() for f in sorted(glob.glob(os.path.join(src, "traces", "*.csv")))}
    ref["apps"] = {os.path.basename(f)[:-5]: json.load(open(f)) for f in sorted(glob.glob(os.path.join(src, "emulator", "*.json")))}
    validate(ref)
    with gzip.open(out, "wt") as f:
        json.dump(ref, f, separators=(",", ":"))
    print(f"{out}: {os.path.getsize(out)} bytes, engines {list(ref['engines'])}, {len(ref['trace_csv'])} traces, apps {list(ref['apps'])}")


def unpack(path, dst):
    with gzip.open(path, "rt") as f:
        ref = json.load(f)
    validate(ref, require_apps=False)
    os.makedirs(os.path.join(dst, "traces"), exist_ok=True)
    os.makedirs(os.path.join(dst, "emulator"), exist_ok=True)
    json.dump(ref["pairs"], open(os.path.join(dst, "pairs.json"), "w"))
    for e, v in ref["engines"].items():
        json.dump({"engine": e, "rows": v["rows"]}, open(os.path.join(dst, f"{e}.json"), "w"))
        json.dump(v["steps"], open(os.path.join(dst, f"{e}_steps.json"), "w"))
    for name in ("matching_valhalla", "traces", "engine_builds"):
        if name in ref:
            json.dump(ref[name], open(os.path.join(dst, name + ".json"), "w"))
    for name, text in ref.get("trace_csv", {}).items():
        open(os.path.join(dst, "traces", name + ".csv"), "w").write(text)
    for name, v in ref.get("apps", {}).items():
        json.dump(v, open(os.path.join(dst, "emulator", name + ".json"), "w"))
    print(f"reference for {ref['map']}: engines {list(ref['engines'])}, {len(ref.get('trace_csv', {}))} traces")


if __name__ == "__main__":
    {"pack": pack, "unpack": unpack}[sys.argv[1]](*sys.argv[2:4])
