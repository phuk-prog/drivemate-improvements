#!/usr/bin/env python3
"""make_test_ways.py OUT_DIR: the two small road-facts files the CoreWays unit tests read (ways01.bin in the old
format, ways02.bin from export.write_ways). Re-run after changing the format."""
import json
import struct
import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent.parent))
import export  # noqa: E402  (only the writer is used; it needs no map tools)

SHA = "ab" * 32
WAYS = {101: {"highway": "motorway", "lanes": "2", "ref": "M1"}, 102: {"highway": "motorway", "lanes": "3"},
        103: {"highway": "primary", "name": "High Street"}}
NODES = {5: {"highway": "speed_camera"}, 6: {"highway": "traffic_signals"}}


def write01(path):
    sets, texts = {}, []
    def set_of(tags):
        text = json.dumps(tags, sort_keys=True, separators=(",", ":")).encode()
        if text not in sets:
            sets[text] = len(texts)
            texts.append(text)
        return sets[text]
    tables = [(sorted(t), [set_of(t[i]) for i in sorted(t)]) for t in (WAYS, NODES)]
    starts = [0]
    for t in texts:
        starts.append(starts[-1] + len(t))
    with open(path, "wb") as out:
        out.write(b"DMWAYS01" + SHA.encode() + struct.pack("<3i", len(WAYS), len(NODES), len(texts)))
        for ids, numbers in tables:
            out.write(struct.pack("<%dq" % len(ids), *ids) + struct.pack("<%di" % len(ids), *numbers))
        out.write(struct.pack("<%di" % len(starts), *starts) + b"".join(texts))


def main(out_dir):
    out = Path(out_dir)
    out.mkdir(parents=True, exist_ok=True)
    write01(out / "ways01.bin")
    relations = [[900, {"type": "enforcement", "enforcement": "average_speed", "maxspeed": "50 mph"},
                  [["from", "n", 5], ["to", "n", 7], ["device", "n", 5], ["device", "n", 7], ["section", "w", 102]]]]
    ends = {11: (2, 101), 12: (0, -1)}
    places = [["Fixtureton", 51_312_000, -2_690_000, "village"], ["High Street", 51_300_100, -2_700_100, "street"],
              ["Faraway", 55_000_000, -3_000_000, "town"]]
    export.write_ways(str(out / "ways02.bin"), SHA, WAYS, NODES, relations, ends, places)


if __name__ == "__main__":
    main(sys.argv[1])
