#!/usr/bin/env python3
"""Who holds the objects of one class in an Android/Java HPROF heap dump.

Usage: python3 tools/hprof_holders.py heap.hprof CLASS_NAME [levels]
Walks referrers outward from every instance of CLASS_NAME (for example com.drivemate.app.NativeMapScene$Shape),
level by level, and prints for each level which classes and fields hold the previous level's objects, with how
many target instances sit under each. No third-party packages.
"""
import struct
import sys
from collections import defaultdict

PRIM = {4: 1, 5: 2, 6: 4, 7: 8, 8: 1, 9: 2, 10: 4, 11: 8}


def main(path, target, levels=5):
    data = open(path, 'rb').read()
    pos = data.index(b'\x00') + 1
    idsz, = struct.unpack_from('>I', data, pos)
    pos += 12
    fmt = '>Q' if idsz == 8 else '>I'

    def rid(p):
        return struct.unpack_from(fmt, data, p)[0]

    strings, names, supers, fields = {}, {}, {}, {}
    instances, arrays = [], []      # (oid, cid, start, nbytes) / (oid, acid, start, num)
    cls_of = {}
    n = len(data)
    while pos < n:
        tag = data[pos]
        length, = struct.unpack_from('>I', data, pos + 5)
        body, end = pos + 9, pos + 9 + length
        if tag == 0x01:
            strings[rid(body)] = data[body + idsz:end].decode('utf-8', 'replace')
        elif tag == 0x02:
            names[rid(body + 4)] = strings.get(rid(body + 8 + idsz), '?')
        elif tag in (0x0C, 0x1C):
            p = body
            while p < end:
                sub = data[p]
                p += 1
                if sub == 0xFF:
                    p += idsz
                elif sub == 0x01:
                    p += 2 * idsz
                elif sub in (0x02, 0x03, 0x08, 0x8e):
                    p += idsz + 8
                elif sub in (0x04, 0x06):
                    p += idsz + 4
                elif sub in (0x05, 0x07, 0x89, 0x8a, 0x8b, 0x8c, 0x8d, 0x90):
                    p += idsz
                elif sub == 0xFE:
                    p += 4 + idsz
                elif sub == 0xC3:
                    p += idsz + 9
                elif sub == 0x20:
                    cid = rid(p)
                    q = p + idsz + 4
                    supers[cid] = rid(q)
                    q += 6 * idsz + 4
                    cp, = struct.unpack_from('>H', data, q)
                    q += 2
                    for _ in range(cp):
                        t = data[q + 2]
                        q += 3 + (idsz if t == 2 else PRIM[t])
                    sf, = struct.unpack_from('>H', data, q)
                    q += 2
                    for _ in range(sf):
                        t = data[q + idsz]
                        q += idsz + 1 + (idsz if t == 2 else PRIM[t])
                    nf, = struct.unpack_from('>H', data, q)
                    q += 2
                    fl = []
                    for _ in range(nf):
                        fl.append((rid(q), data[q + idsz]))
                        q += idsz + 1
                    fields[cid] = fl
                    p = q
                elif sub == 0x21:
                    oid = rid(p)
                    cid = rid(p + idsz + 4)
                    nb, = struct.unpack_from('>I', data, p + 2 * idsz + 4)
                    start = p + 2 * idsz + 8
                    instances.append((oid, cid, start, nb))
                    cls_of[oid] = cid
                    p = start + nb
                elif sub == 0x22:
                    oid = rid(p)
                    num, = struct.unpack_from('>I', data, p + idsz + 4)
                    acid = rid(p + idsz + 8)
                    start = p + 2 * idsz + 8
                    arrays.append((oid, acid, start, num))
                    cls_of[oid] = acid
                    p = start + num * idsz
                elif sub == 0x23:
                    num, = struct.unpack_from('>I', data, p + idsz + 4)
                    t = data[p + idsz + 8]
                    p += idsz + 9 + num * PRIM[t]
                else:
                    raise SystemExit('unknown sub-record 0x%02x' % sub)
        pos = end

    layout = {}

    def ref_fields(cid):
        """(offset, field name) of every reference field in an instance of cid, own class first."""
        if cid in layout:
            return layout[cid]
        out, off, c = [], 0, cid
        while c in fields:
            for nid, t in fields[c]:
                if t == 2:
                    out.append((off, strings.get(nid, '?')))
                off += idsz if t == 2 else PRIM[t]
            c = supers.get(c)
        layout[cid] = out
        return out

    tcid = [c for c, nm in names.items() if nm == target]
    if not tcid:
        raise SystemExit('class not found: ' + target)
    weight = {oid: 1 for oid, cid, _, _ in instances if cid in tcid}
    print('%s: %d instances' % (target, len(weight)))
    seen = set(weight)
    for level in range(1, levels + 1):
        holders = defaultdict(int)          # holder oid -> target instances under it
        kinds = defaultdict(lambda: [0, 0])  # "Class.field" -> [holders, targets]
        for oid, cid, start, nb in instances:
            for off, fname in ref_fields(cid):
                if off + idsz > nb:
                    continue
                v = rid(start + off)
                w = weight.get(v)
                if w and oid not in seen:
                    holders[oid] += w
                    k = kinds['%s.%s' % (names.get(cid, '?'), fname)]
                    k[0] += 1
                    k[1] += w
        for oid, acid, start, num in arrays:
            if oid in seen:
                continue
            tot = 0
            for i in range(num):
                w = weight.get(rid(start + i * idsz))
                if w:
                    tot += w
            if tot:
                holders[oid] += tot
                k = kinds['%s[]' % names.get(acid, '?')]
                k[0] += 1
                k[1] += tot
        if not holders:
            break
        print('\nLevel %d holders (class.field: holders, %s under them):' % (level, target.split('.')[-1]))
        for k, (h, t) in sorted(kinds.items(), key=lambda kv: -kv[1][1])[:12]:
            print('  %-90s %8d %9d' % (k[:90], h, t))
        seen.update(holders)
        weight = holders


if __name__ == '__main__':
    main(sys.argv[1], sys.argv[2], int(sys.argv[3]) if len(sys.argv) > 3 else 5)
