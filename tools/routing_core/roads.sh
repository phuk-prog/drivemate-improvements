#!/usr/bin/env bash
# The fixed UK map copy, reduced to roads, ferries, barriers, turn restrictions, enforcement relations and places: data/roads.osm.pbf
set -euo pipefail
python3 - <<'PY'
import hashlib, json, urllib.request
s = json.load(open("tools/routing_core/snapshot.json"))
base = f"https://github.com/{s['builder_repository']}/releases/download/{s['source_tag']}/"
m = json.load(urllib.request.urlopen(base + "manifest.json", timeout=60))
assert m["sha256"] == s["source_sha256"], "wrong map copy"
full = hashlib.sha256()
with open("uk.osm.pbf", "wb") as out:
    for part in m["parts"]:
        with urllib.request.urlopen(base + part["name"], timeout=300) as r:
            while chunk := r.read(4 << 20):
                full.update(chunk)
                out.write(chunk)
assert full.hexdigest() == s["source_sha256"], "map copy damaged"
PY
mkdir -p data
osmium tags-filter uk.osm.pbf w/highway w/route=ferry r/type=restriction n/barrier r/type=enforcement n/place -o data/roads.osm.pbf --overwrite
rm uk.osm.pbf
ls -l data
