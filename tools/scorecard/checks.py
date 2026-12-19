"""Validate benchmark coverage before scoring, unpacking or writing a reference."""
import csv
import hashlib
import json
from pathlib import Path


HERE = Path(__file__).resolve().parent
ENGINES = ("osrm", "graphhopper", "valhalla")
COMPARISONS = ("organicmaps", "osmand")
ROUTES = tuple(r["id"] for r in json.loads((HERE / "test_routes.json").read_text())["routes"])
TRACES = tuple(f"{rid}-{v}" for rid in ROUTES for v in ("clean", "wrong1", "wrong2"))


def digest(text):
    return hashlib.sha256(text.replace("\r\n", "\n").encode()).hexdigest()


def require(ok, what):
    if not ok:
        raise ValueError(what)


def check_rows(rows, pairs, engine):
    ids = {r["id"] for r in pairs}
    require(len(pairs) == len(ids) == 1000, "Expected 1,000 distinct journeys")
    require(len(rows) == len(ids) and {r["id"] for r in rows} == ids, f"Incomplete journey set for {engine}")


def check_replay(v, app, name, text, meta):
    require(v.get("valid") is True and v.get("app") == app and v.get("trace") == name,
            f"Invalid replay for {app} {name}")
    require(v.get("trace_sha256") == digest(text) and v.get("delivered") == meta["fixes"]
            and v.get("seconds_played") == meta["seconds"], f"Stale or short replay for {app} {name}")


def validate(ref, require_apps=True):
    tag = json.loads((HERE.parent / "routing_core/snapshot.json").read_text())["source_tag"]
    require(ref["map"] == tag, "Scorecard map differs from pinned UK map")
    require(set(ref["engines"]) == set(ENGINES), "Missing or unexpected engine")
    for engine, data in ref["engines"].items():
        check_rows(data["rows"], ref["pairs"], engine)
        require(set(data["steps"]) == set(ROUTES), f"Incomplete steps for {engine}")
    meta = {t["trace"]: t for t in ref["traces"]}
    require(len(ref["traces"]) == len(TRACES) and set(meta) == set(ref["trace_csv"]) ==
            set(ref["matching_valhalla"]) == set(TRACES), "Missing or unexpected trace")
    shapes = set()
    for name, text in ref["trace_csv"].items():
        rows = list(csv.DictReader(text.splitlines()))
        m = meta[name]
        require(len(rows) == m["seconds"] and all(int(r["t"]) == i for i, r in enumerate(rows)),
                f"Discontinuous timeline for {name}")
        require(m["fixes"] == sum(r["fix"] == "1" for r in rows) == ref["matching_valhalla"][name]["fixes"] > 0,
                f"Fix count differs for {name}")
        shape = tuple((float(r["true_lat"]), float(r["true_lon"])) for r in rows)
        require(shape not in shapes, f"Duplicate drive for {name}")
        shapes.add(shape)
    for route in ROUTES:
        a, b = (meta[f"{route}-wrong{i}"]["wrong_turn"] for i in (1, 2))
        require(a and b and a["junction"] != b["junction"], f"Repeated wrong turn for {route}")
    if require_apps or ref.get("apps"):
        require(set(ref["apps"]) == {f"{a}-{t}" for a in COMPARISONS for t in TRACES},
                "Expected both comparison apps on all traces")
        for app in COMPARISONS:
            for t in TRACES:
                check_replay(ref["apps"][f"{app}-{t}"], app, t, ref["trace_csv"][t], meta[t])
