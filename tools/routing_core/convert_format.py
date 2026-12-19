#!/usr/bin/env python3
"""convert_format.py IN.dmcore OUT.dmcore 3|4: rewrite a routing core between format 3 and format 4.
Format 4: 12-byte arcs (target, weight, then (middle state + 1) in the low 25 bits and the avoid flags in the top 7)
and 12-byte points (latitude and longitude as 24-bit offsets from a base stored after the counts, then a 48-bit node id).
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
        base = struct.unpack("<2i", f.read(8)) if have == 4 else None
        flags = struct.unpack("<I", f.read(4))[0] if have == 4 else 0   # format 4: bit 0 = map order in segments

        def copy(n):
            while n:
                b = f.read(min(n, 1 << 24))
                if not b:
                    sys.exit("file ends early")
                o.write(b)
                n -= len(b)

        point_bytes = 16 if have == 3 else 12
        start = f.tell() + (seg + 1) * 20
        lat_lon_id = []
        def points():
            f.seek(start)
            left = pts
            while left:
                n = min(left, CHUNK)
                left -= n
                if have == 3:
                    a = np.frombuffer(f.read(16 * n), dtype="<u4").reshape(n, 4)
                    lat, lon = a[:, 0].view("<i4").astype(np.int64), a[:, 1].view("<i4").astype(np.int64)
                    nid = a[:, 2].astype(np.uint64) | (a[:, 3].astype(np.uint64) << np.uint64(32))
                else:
                    a = np.frombuffer(f.read(12 * n), dtype=np.uint8).reshape(n, 12)
                    lo = a[:, :8].copy().view("<u8").ravel()
                    hi = a[:, 8:].copy().view("<u4").ravel().astype(np.uint64)
                    lat = (lo & np.uint64(0xFFFFFF)).astype(np.int64) + base[0]
                    lon = ((lo >> np.uint64(24)) & np.uint64(0xFFFFFF)).astype(np.int64) + base[1]
                    nid = (lo >> np.uint64(48)) | (hi << np.uint64(16))
                yield lat, lon, nid
        if want == 4:
            lo_lat = lo_lon = 1 << 40
            hi_lat = hi_lon = -(1 << 40)
            for lat, lon, nid in points():
                lo_lat, hi_lat = min(lo_lat, int(lat.min())), max(hi_lat, int(lat.max()))
                lo_lon, hi_lon = min(lo_lon, int(lon.min())), max(hi_lon, int(lon.max()))
                if (nid >= np.uint64(1 << 48)).any():
                    sys.exit("node id does not fit format 4")
            if hi_lat - lo_lat >= 1 << 24 or hi_lon - lo_lon >= 1 << 24:
                sys.exit("area too large for format 4")
        o.write(("DMCORE0%d" % want).encode() + head[8:])
        if want == 4:
            o.write(struct.pack("<2i", lo_lat, lo_lon))
            o.write(struct.pack("<I", flags))   # from format 3 the map order is not known
        f.seek(start - (seg + 1) * 20)
        if want == 3 and flags & 1:
            # Format 3 has no map-order bit: clear it so old readers see the same segment flags as before.
            raw = bytearray(f.read((seg + 1) * 20))
            for i in range(seg + 1):
                raw[i * 20 + 16] &= 0xFB
            o.write(bytes(raw))
        else:
            copy((seg + 1) * 20)
        for lat, lon, nid in points():
            if want == 3:
                out = np.empty((len(lat), 4), dtype="<u4")
                out[:, 0] = lat.astype("<i4").view("<u4")
                out[:, 1] = lon.astype("<i4").view("<u4")
                out[:, 2] = (nid & np.uint64(0xFFFFFFFF)).astype("<u4")
                out[:, 3] = (nid >> np.uint64(32)).astype("<u4")
            else:
                lo = ((lat - lo_lat).astype(np.uint64) | ((lon - lo_lon).astype(np.uint64) << np.uint64(24))
                      | (nid << np.uint64(48)))
                out = np.empty((len(lat), 12), dtype=np.uint8)
                out[:, :8] = lo.astype("<u8").view(np.uint8).reshape(-1, 8)
                out[:, 8:] = (nid >> np.uint64(16)).astype("<u4").view(np.uint8).reshape(-1, 4)
            o.write(out.tobytes())
        f.seek(start + pts * point_bytes)
        copy(ways * 8 + copies * 4 + states * 4)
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
