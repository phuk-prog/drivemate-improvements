#!/usr/bin/env python3
"""convert_format.py IN.dmcore OUT.dmcore 3|4: rewrite a routing core between format 3 (16-byte arcs) and format 4
(12-byte arcs: target, weight, then (middle state + 1) in the low 25 bits and the avoid flags in the top 7 bits).
Every other byte is copied unchanged, so a 3 -> 4 -> 3 round trip gives back the identical file."""
import struct
import sys

import numpy as np

CHUNK = 1 << 20  # arcs per step


def main(src, dst, want):
    want = int(want)
    with open(src, "rb") as f, open(dst, "wb") as o:
        head = f.read(44)
        magic = head[:8].decode("ascii")
        have = {"DMCORE03": 3, "DMCORE04": 4}[magic]
        seg, pts, ways, up, down, cells, entries, _size, copies = struct.unpack_from("<9I", head, 8)
        states = seg * 2 + copies
        if want == 4 and states + 1 >= 1 << 25:
            sys.exit("too many states for format 4")
        o.write(("DMCORE0%d" % want).encode() + head[8:])

        def copy(n):
            while n:
                b = f.read(min(n, 1 << 24))
                if not b:
                    sys.exit("file ends early")
                o.write(b)
                n -= len(b)

        copy((seg + 1) * 20 + pts * 16 + ways * 8 + copies * 4 + states * 4)
        part_count_raw = f.read(4)
        o.write(part_count_raw)
        copy(struct.unpack("<I", part_count_raw)[0] * 4)
        for count in (up, down):
            copy((states + 1) * 4)  # first-arc index per state
            left = count
            while left:
                n = min(left, CHUNK)
                left -= n
                if have == 3:
                    a = np.frombuffer(f.read(16 * n), dtype="<u4").reshape(n, 4)
                    to, w, flags = a[:, 0], a[:, 1], a[:, 3]
                    mid1 = np.where(a[:, 2] == 0xFFFFFFFF, 0, a[:, 2].astype(np.uint64) + 1).astype(np.uint32)
                else:
                    a = np.frombuffer(f.read(12 * n), dtype="<u4").reshape(n, 3)
                    to, w = a[:, 0], a[:, 1]
                    mid1, flags = a[:, 2] & 0x1FFFFFF, a[:, 2] >> 25
                if want == 3:
                    mid = np.where(mid1 == 0, 0xFFFFFFFF, mid1 - 1).astype("<u4")
                    out = np.stack([to, w, mid, flags], axis=1).astype("<u4")
                else:
                    if (flags >= 128).any() or (mid1 >= 1 << 25).any():
                        sys.exit("arcs do not fit format 4")
                    out = np.stack([to, w, mid1 | (flags << 25)], axis=1).astype("<u4")
                o.write(out.tobytes())
        move_first = f.read((states + 1) * 4)
        o.write(move_first)
        moves = struct.unpack_from("<I", move_first, states * 4)[0]
        copy(moves * 8 + cells * 8 + (cells + 1) * 4 + entries * 4)
        if f.read(1):
            sys.exit("unexpected bytes after the grid")


if __name__ == "__main__":
    main(*sys.argv[1:4])
