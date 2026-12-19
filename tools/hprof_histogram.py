#!/usr/bin/env python3
"""Count live instances and bytes per class in an Android/Java HPROF heap dump.

Usage: python3 tools/hprof_histogram.py heap.hprof [top_n]
Reads the heap dump in one pass (no third-party packages). Prints the classes that use the most
instance bytes and the primitive arrays that use the most bytes.
"""
import struct
import sys
from collections import defaultdict

PRIM = {4: ('boolean', 1), 5: ('char', 2), 6: ('float', 4), 7: ('double', 8),
        8: ('byte', 1), 9: ('short', 2), 10: ('int', 4), 11: ('long', 8)}


def main(path, top_n=25):
    with open(path, 'rb') as f:
        data = f.read()
    pos = data.index(b'\x00') + 1  # "JAVA PROFILE 1.0.x\0"
    id_size, = struct.unpack_from('>I', data, pos)
    pos += 4 + 8
    if id_size not in (4, 8):
        raise SystemExit('unsupported id size %d' % id_size)
    fmt_id = '>Q' if id_size == 8 else '>I'

    def rd_id(p):
        return struct.unpack_from(fmt_id, data, p)[0], p + id_size

    strings, class_names, class_inst_size, class_super = {}, {}, {}, {}
    count = defaultdict(int)
    bytes_ = defaultdict(int)
    prim_bytes = defaultdict(int)
    prim_count = defaultdict(int)
    inst_class_of = {}
    n = len(data)
    while pos < n:
        tag = data[pos]
        length, = struct.unpack_from('>I', data, pos + 5)
        body = pos + 9
        end = body + length
        if tag == 0x01:  # STRING
            sid, p = rd_id(body)
            strings[sid] = data[p:end].decode('utf-8', 'replace')
        elif tag == 0x02:  # LOAD CLASS
            cid, p = rd_id(body + 4)
            nid, _ = rd_id(p + 4)
            class_names[cid] = strings.get(nid, '?')
        elif tag in (0x0C, 0x1C):  # HEAP DUMP / SEGMENT
            p = body
            while p < end:
                sub = data[p]
                p += 1
                if sub == 0xFF:
                    p += id_size
                elif sub == 0x01:  # JNI global
                    p += 2 * id_size
                elif sub in (0x02, 0x03, 0x08, 0x8e):  # JNI local, Java frame, thread object, JNI monitor
                    p += id_size + 8
                elif sub in (0x04, 0x06):  # native stack, thread block
                    p += id_size + 4
                elif sub in (0x05, 0x07, 0x89, 0x8a, 0x8b, 0x8c, 0x8d, 0x90):  # single-id roots (Android adds 0x89-0x90)
                    p += id_size
                elif sub == 0xFE:  # Android heap dump info: heap type, heap name id
                    p += 4 + id_size
                elif sub == 0xC3:  # Android primitive array with no data
                    p += id_size + 4 + 4 + 1
                elif sub == 0x20:  # CLASS DUMP
                    cid, q = rd_id(p)
                    q += 4
                    sup, q = rd_id(q)
                    q += 5 * id_size  # loader, signers, protection domain, reserved x2
                    isize, = struct.unpack_from('>I', data, q)
                    q += 4
                    class_inst_size[cid] = isize
                    class_super[cid] = sup
                    cp, = struct.unpack_from('>H', data, q)
                    q += 2
                    for _ in range(cp):
                        q += 2
                        t = data[q]
                        q += 1 + (id_size if t == 2 else PRIM[t][1])
                    sf, = struct.unpack_from('>H', data, q)
                    q += 2
                    for _ in range(sf):
                        q += id_size
                        t = data[q]
                        q += 1 + (id_size if t == 2 else PRIM[t][1])
                    inf, = struct.unpack_from('>H', data, q)
                    q += 2 + inf * (id_size + 1)
                    p = q
                elif sub == 0x21:  # INSTANCE DUMP
                    oid, q = rd_id(p)
                    q += 4
                    cid, q = rd_id(q)
                    nbytes, = struct.unpack_from('>I', data, q)
                    q += 4
                    count[cid] += 1
                    bytes_[cid] += nbytes + id_size + 8
                    p = q + nbytes
                elif sub == 0x22:  # OBJECT ARRAY
                    oid, q = rd_id(p)
                    q += 4
                    num, = struct.unpack_from('>I', data, q)
                    q += 4
                    acid, q = rd_id(q)
                    count[acid] += 1
                    bytes_[acid] += num * id_size
                    p = q + num * id_size
                elif sub == 0x23:  # PRIMITIVE ARRAY
                    oid, q = rd_id(p)
                    q += 4
                    num, = struct.unpack_from('>I', data, q)
                    q += 4
                    t = data[q]
                    q += 1
                    size = num * PRIM[t][1]
                    prim_count[PRIM[t][0]] += 1
                    prim_bytes[PRIM[t][0]] += size
                    p = q + size
                else:
                    raise SystemExit('unknown heap sub-record 0x%02x at %d' % (sub, p - 1))
        pos = end

    total = sum(bytes_.values())
    print('Total instance and array bytes in dump: %.1f MB' % (total / 1048576))
    print('\nTop classes by bytes:')
    for cid, b in sorted(bytes_.items(), key=lambda kv: -kv[1])[:top_n]:
        name = class_names.get(cid, '<class 0x%x>' % cid)
        print('%10.2f MB %9d  %s' % (b / 1048576, count[cid], name))
    print('\nPrimitive arrays by bytes:')
    for t, b in sorted(prim_bytes.items(), key=lambda kv: -kv[1]):
        print('%10.2f MB %9d  %s[]' % (b / 1048576, prim_count[t], t))


if __name__ == '__main__':
    main(sys.argv[1], int(sys.argv[2]) if len(sys.argv) > 2 else 25)
