#!/usr/bin/env python3
"""Split the ATT values from btsnoop_att.py output into DJI DUML v1 frames.

Frame: 55 | len(10 bit) + ver(6 bit) | crc8(hdr) | sender | receiver |
       seq(le16) | cmd_type | cmd_set | cmd_id | payload | crc16(le)
crc8 init 0x77, crc16 init 0x3692 (both reflected, DJI's tables).
"""
import collections
import sys


def _table(poly, width):
    t = []
    for i in range(256):
        c = i
        for _ in range(8):
            c = (c >> 1) ^ poly if c & 1 else c >> 1
        t.append(c)
    return t


T8, T16 = _table(0x8C, 8), _table(0x8408, 16)


def crc8(b, c=0x77):
    for x in b:
        c = T8[(c ^ x) & 0xFF]
    return c


def crc16(b, c=0x3692):
    for x in b:
        c = (c >> 8) ^ T16[(c ^ x) & 0xFF]
    return c


def frames(buf):
    """Yield (frame bytes, ok) from a byte stream, resyncing on 0x55."""
    i = 0
    while i + 4 <= len(buf):
        if buf[i] != 0x55:
            i += 1
            continue
        ln = buf[i + 1] | (buf[i + 2] & 0x03) << 8
        if ln < 13 or i + ln > len(buf):
            if i + ln > len(buf) and ln >= 13:
                return buf[i:]          # incomplete: caller keeps the tail
            i += 1
            continue
        f = buf[i:i + ln]
        ok = crc8(f[:3]) == f[3] and crc16(f[:-2]) == (f[-2] | f[-1] << 8)
        if not ok and crc8(f[:3]) != f[3]:
            i += 1
            continue
        yield f, ok
        i += ln
    return buf[i:]


def parse(f):
    return {
        "src": f[4], "dst": f[5], "seq": f[6] | f[7] << 8, "type": f[8],
        "set": f[9], "id": f[10], "payload": f[11:-2],
    }


def main(path):
    streams = collections.defaultdict(bytearray)
    out = []
    for line in open(path):
        p = line.split()
        if len(p) < 7 or p[3] not in ("NOTIFY", "WRITE_CMD", "WRITE_REQ"):
            continue
        val = bytes.fromhex(p[6]) if all(c in "0123456789abcdef" for c in p[6]) else b""
        key = p[2]
        streams[key] += val
        gen = frames(bytes(streams[key]))
        try:
            while True:
                f, ok = next(gen)
                out.append((p[0], key, ok, parse(f)))
        except StopIteration as e:
            streams[key] = bytearray(e.value or b"")
    return out


if __name__ == "__main__":
    res = main(sys.argv[1])
    good = sum(1 for r in res if r[2])
    print(f"{len(res)} frames, {good} with valid crc16")
    c = collections.Counter((r[1], r[3]["src"], r[3]["dst"], r[3]["set"], r[3]["id"], len(r[3]["payload"])) for r in res)
    print(f"{'dir':12} {'src':>4} {'dst':>4} {'set':>4} {'id':>4} {'len':>4} {'count':>6}")
    for (d, s, t, cs, ci, ln), n in c.most_common(40):
        print(f"{d:12} {s:#04x} {t:#04x} {cs:#04x} {ci:#04x} {ln:>4} {n:>6}")
