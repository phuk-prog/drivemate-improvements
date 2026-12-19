#!/usr/bin/env bash
# fetch_map.sh [roads]: the pinned UK map copy (tools/routing_core/snapshot.json) as data/uk.osm.pbf, checked against
# its pinned hash. With "roads" it also writes data/roads.osm.pbf, cut exactly as tools/routing_core/roads.sh cuts it,
# so the scorecard's journeys are the same 1,000 as the routing-core run's.
set -euo pipefail
mkdir -p data
python3 - <<'PY'
import hashlib, json, urllib.request
s = json.load(open("tools/routing_core/snapshot.json"))
base = f"https://github.com/{s['builder_repository']}/releases/download/{s['source_tag']}/"
m = json.load(urllib.request.urlopen(base + "manifest.json", timeout=60))
assert m["sha256"] == s["source_sha256"], "wrong map copy"
full = hashlib.sha256()
with open("data/uk.osm.pbf", "wb") as out:
    for part in m["parts"]:
        with urllib.request.urlopen(base + part["name"], timeout=300) as r:
            while chunk := r.read(4 << 20):
                full.update(chunk)
                out.write(chunk)
assert full.hexdigest() == s["source_sha256"], "map copy damaged"
print("map copy verified", s["source_tag"])
PY
if [ "${1:-}" = "roads" ]; then
  osmium tags-filter data/uk.osm.pbf w/highway w/route=ferry r/type=restriction n/barrier -o data/roads.osm.pbf --overwrite
fi
ls -l data
