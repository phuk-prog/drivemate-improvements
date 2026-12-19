#!/usr/bin/env python3
"""why_missing.py ROADS.pbf FULL.pbf IDS.txt: for each way the published core has and the new build does not, say
whether it is in the road cut, what its tags are, and whether every node has a location (export.py skips a way
whose nodes are not all located)."""
import sys
import osmium

roads, full, ids_path = sys.argv[1:4]
wanted = {int(x) for x in open(ids_path).read().split()}


class Look(osmium.SimpleHandler):
    def __init__(self):
        super().__init__()
        self.seen = {}

    def way(self, w):
        if w.id not in wanted:
            return
        located = 0
        for n in w.nodes:
            try:
                n.location.lat
                located += n.location.valid()
            except Exception:  # noqa: BLE001
                pass
        self.seen[w.id] = {"nodes": len(w.nodes), "located": located, "tags": dict(w.tags)}


print("pyosmium", osmium.version.pyosmium_release if hasattr(osmium, "version") else "?")
a, b = Look(), Look()
a.apply_file(roads, locations=True, idx="flex_mem")
b.apply_file(full, locations=True, idx="flex_mem")
for wid in sorted(wanted):
    r, f = a.seen.get(wid), b.seen.get(wid)
    print(wid, "| in road cut:", bool(r), "| in full map:", bool(f),
          "| located in cut:", f"{r['located']}/{r['nodes']}" if r else "-",
          "| located in full:", f"{f['located']}/{f['nodes']}" if f else "-",
          "|", {k: v for k, v in (f or r or {"tags": {}})["tags"].items() if k in ("highway", "access", "motor_vehicle", "motorcar", "vehicle", "service", "area", "oneway", "name")})
