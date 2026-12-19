"""Find conditional ways for ordinary cars in the pinned release. Only download the parts containing the way IDs."""
import array
import bisect
import gzip
import hashlib
import json
import struct
import sys
import urllib.request

BASE = "https://github.com/phuk-prog/Drivemate-map/releases/download/routing-core-5-20261202T105716Z-7d3fb1d7c0d7/"
MANIFEST_SHA = "6ef47a7f273ebd48084c4b84d1efd41b4729451410e2c3091939f76b236a139d"


def fetch(name, sha):
    with urllib.request.urlopen(BASE + name, timeout=180) as response:
        data = response.read()
    if hashlib.sha256(data).hexdigest() != sha:
        raise ValueError(f"Unexpected content for {name}")
    return data


def way_ids():
    meta = json.loads(fetch("routing-core.json", MANIFEST_SHA))
    parts = next(f["parts"] for f in meta["files"] if f["name"] == "uk.dmcore")
    offset, begin, end = 0, 0, 1
    table = bytearray()
    for part in parts:
        if offset >= end:
            break
        if offset + part["raw"] > begin:
            data = gzip.decompress(fetch(part["name"], part["sha256"]))
            if offset == 0:
                if data[:8] != b"DMCORE03":
                    raise ValueError("Expected format 3")
                seg, pts, count = struct.unpack_from("<3I", data, 8)
                begin = 44 + (seg + 1)*20 + pts*16
                end = begin + count*8
            table.extend(data[max(0, begin-offset):end-offset])
        offset += part["raw"]
    ids = array.array("q", table)
    if sys.byteorder != "little":
        ids.byteswap()
    if len(ids) != count or not all(ids[i-1] < ids[i] for i in range(1, count)):
        raise ValueError("Invalid release 5 way table")
    return ids


def candidates(path, weather_only):
    import osmium
    ids = way_ids()
    found = set()

    class Reader(osmium.SimpleHandler):
        def way(self, way):
            if not any(k.endswith(":conditional") and k.split(":")[0] in
                       ("motorcar", "motor_vehicle", "vehicle", "access", "oneway") and not weather_only(v)
                       for k, v in dict(way.tags).items()):
                return
            i = bisect.bisect_left(ids, way.id)
            if i < len(ids) and ids[i] == way.id:
                found.add(way.id)

    Reader().apply_file(str(path))
    print("Release 5 ways carrying car conditions other than weather:", len(found))
    return found
