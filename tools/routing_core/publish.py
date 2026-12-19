#!/usr/bin/env python3
"""publish.py OUT_DIR MAP_TAG MAP_SHA256 CORE WAYS: the two routing files as compressed parts and their manifest.

The app (CoreDownload.java) pins the manifest's SHA-256, checks every part against it and joins the parts."""
import gzip
import hashlib
import json
import sys
from pathlib import Path

CHUNK = 100 * 1024 * 1024
BLOCK = 4 * 1024 * 1024


def pack(out, name, source):
    whole, parts = hashlib.sha256(), []
    size = 0
    with open(source, "rb") as stream:
        while True:
            chunk = stream.read(CHUNK)
            if not chunk:
                break
            size += len(chunk)
            whole.update(chunk)
            data = gzip.compress(chunk, 6, mtime=0)
            part = "%s.%03d.gz" % (name, len(parts))
            (out / part).write_bytes(data)
            parts.append({"name": part, "bytes": len(data), "raw": len(chunk),
                          "sha256": hashlib.sha256(data).hexdigest()})
    return {"name": name, "bytes": size, "sha256": whole.hexdigest(), "parts": parts}


def main(out_dir, map_tag, map_sha, core, ways):
    out = Path(out_dir)
    out.mkdir(parents=True, exist_ok=True)
    manifest = {"format": 1, "map_tag": map_tag, "map_sha256": map_sha,
                "files": [pack(out, "uk.dmcore", core), pack(out, "uk.dmcore.ways", ways)]}
    text = json.dumps(manifest, indent=1, sort_keys=True).encode()
    (out / "routing-core.json").write_bytes(text)
    for f in manifest["files"]:
        print(f["name"], f["bytes"], "bytes,", len(f["parts"]), "parts,",
              sum(p["bytes"] for p in f["parts"]), "to download")
    print("manifest sha256", hashlib.sha256(text).hexdigest())


if __name__ == "__main__":
    main(*sys.argv[1:6])
