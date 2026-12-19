#!/usr/bin/env python3
"""fetch_core.py OUT_DIR: the published routing core that phones download today (release 5), both files, each part
and each whole file checked against its published hash."""
import gzip
import hashlib
import json
import os
import sys
import urllib.request

BASE = "https://github.com/phuk-prog/Drivemate-map/releases/download/routing-core-5-20261202T105716Z-7d3fb1d7c0d7/"

out_dir = sys.argv[1]
os.makedirs(out_dir, exist_ok=True)
files = json.load(urllib.request.urlopen(BASE + "routing-core.json", timeout=60))["files"]
for f in files:
    h = hashlib.sha256()
    with open(os.path.join(out_dir, f["name"]), "wb") as out:
        for part in f["parts"]:
            raw = urllib.request.urlopen(BASE + part["name"], timeout=300).read()
            assert hashlib.sha256(raw).hexdigest() == part["sha256"], part["name"]
            data = gzip.decompress(raw) if raw[:2] == b"\x1f\x8b" else raw
            h.update(data)
            out.write(data)
    assert h.hexdigest() == f["sha256"], f["name"] + " damaged"
    print("verified", f["name"], f["bytes"], "bytes")
