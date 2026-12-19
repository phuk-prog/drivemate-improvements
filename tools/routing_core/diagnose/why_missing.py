#!/usr/bin/env python3
"""Check a sample in the full map, road cut and exporter. Isolate way filtering from turn restrictions."""
from collections import Counter
import hashlib
import json
from pathlib import Path
import sqlite3
import subprocess
import sys
import tempfile
import urllib.request

import osmium

CORE = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(CORE))
import export


def extract(source, ids, target):
    subprocess.run(["osmium", "getid", "-r", str(source), *[f"w{i}" for i in sorted(ids)],
                    "-o", str(target)], check=True)


class Look(osmium.SimpleHandler):
    def __init__(self):
        super().__init__()
        self.seen = {}

    def way(self, w):
        self.seen[w.id] = (len(w.nodes), sum(n.location.valid() for n in w.nodes), dict(w.tags))


def inspect(path):
    reader = Look()
    reader.apply_file(str(path), locations=True, idx="flex_mem")
    return reader.seen


def diagnose(cut, full, ids, work):
    # Run exactly the pinned map builder used by the full workflow, on the selected ways and their nodes.
    snap = json.loads((CORE / "snapshot.json").read_text())
    url = f"https://raw.githubusercontent.com/{snap['builder_repository']}/{snap['builder_ref']}/tools/build_uk_roads.py"
    with urllib.request.urlopen(url, timeout=60) as r:
        source = r.read()
    if hashlib.sha256(source).hexdigest() != "314c9cc9cbdc848f76f96d4d60463fe8610a5107af2cfd00a983dc3d283f515c":
        raise ValueError("The pinned builder changed. Review it before repeating this diagnostic.")
    (work / "tools").mkdir()
    (work / "tools/build_uk_roads.py").write_bytes(source)
    sample = work / "cut.osm.pbf"
    extract(cut, ids, sample)
    extract(full, ids, work / "full.osm.pbf")
    a, b = inspect(sample), inspect(work / "full.osm.pbf")
    db = work / "roads.sqlite"
    try:
        export.main(str(sample), str(work), str(db))
    except ValueError as exc:
        # The whole sample may be excluded. The builder raises before committing in this case.
        if str(exc) != "Routable graph empty/incomplete":
            raise
        print("All sampled roads excluded before turn rules or connectivity analysis.")
        accepted = set()
    else:
        with sqlite3.connect(db) as con:
            accepted = {w for w, in con.execute("SELECT way FROM wayinfo")}
    counts = Counter()
    for wid in sorted(ids):
        n, located, tags = a.get(wid, (0, 0, {}))
        state = ("missing from source" if wid not in b else "lost in cut" if wid not in a else
                 "missing coordinates" if n != located else "exported" if wid in accepted else "excluded in export")
        counts[state] += 1
        relevant = {k: v for k, v in tags.items() if k.endswith(":conditional") or k in
                    (*export.ACCESS_KEYS, "highway", "service", "area", "oneway", "name", "maxspeed", "toll", "toll:motorcar")}
        print(wid, state, f"{located}/{n}", json.dumps(relevant, sort_keys=True))
    print("Sample (without turn relations):", dict(counts))


if __name__ == "__main__":
    from conditions import candidates
    with tempfile.TemporaryDirectory() as tmp:
        sample = set(map(int, Path(sys.argv[3]).read_text().split()))
        ids = sample | candidates(sys.argv[1], export.weather_only)
        diagnose(sys.argv[1], sys.argv[2], ids, Path(tmp))
