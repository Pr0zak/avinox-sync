#!/usr/bin/env python3
"""Decode an Android btsnoop_hci.log into a readable BLE GATT (ATT) timeline.

No Wireshark needed. Walks btsnoop records -> HCI ACL -> L2CAP (reassembling
fragments) -> ATT on CID 0x0004, and SMP on CID 0x0006. Builds a handle ->
UUID map from the discovery responses seen in the capture, so writes and
notifications are labelled with their characteristic (FFF3/FFF4/FFF5, the
DJI service, ...). Prints one line per ATT PDU, with a crude entropy figure
for each value, to judge whether payloads look encrypted.

  python3 btsnoop_att.py btsnoop_hci.log            # full timeline
  python3 btsnoop_att.py btsnoop_hci.log --summary  # per-handle stats only
  python3 btsnoop_att.py btsnoop_hci.log --tz Europe/Amsterdam

Times print in local time (or --tz), to line up with the action log.
"""
import argparse
import collections
import datetime as dt
import math
import struct
import sys
from zoneinfo import ZoneInfo

# btsnoop timestamps: microseconds since 0000-01-01 AD.
EPOCH_DELTA_US = 0x00DCDDB30F2F8000

ATT_OPS = {
    0x01: "ERR", 0x02: "MTU_REQ", 0x03: "MTU_RSP", 0x04: "FIND_INFO_REQ", 0x05: "FIND_INFO_RSP",
    0x06: "FIND_BY_TYPE_REQ", 0x07: "FIND_BY_TYPE_RSP", 0x08: "READ_BY_TYPE_REQ", 0x09: "READ_BY_TYPE_RSP",
    0x0A: "READ_REQ", 0x0B: "READ_RSP", 0x0C: "READ_BLOB_REQ", 0x0D: "READ_BLOB_RSP",
    0x10: "READ_BY_GROUP_REQ", 0x11: "READ_BY_GROUP_RSP", 0x12: "WRITE_REQ", 0x13: "WRITE_RSP",
    0x16: "PREP_WRITE_REQ", 0x17: "PREP_WRITE_RSP", 0x18: "EXEC_WRITE_REQ", 0x19: "EXEC_WRITE_RSP",
    0x1B: "NOTIFY", 0x1D: "INDICATE", 0x1E: "CONFIRM", 0x52: "WRITE_CMD", 0xD2: "SIGNED_WRITE_CMD",
}
SMP_OPS = {
    0x01: "PAIRING_REQ", 0x02: "PAIRING_RSP", 0x03: "PAIRING_CONFIRM", 0x04: "PAIRING_RANDOM",
    0x05: "PAIRING_FAILED", 0x06: "ENCRYPTION_INFO", 0x07: "CENTRAL_ID", 0x08: "IDENTITY_INFO",
    0x09: "IDENTITY_ADDR", 0x0A: "SIGNING_INFO", 0x0B: "SECURITY_REQ", 0x0C: "PAIRING_PUBLIC_KEY",
    0x0D: "PAIRING_DHKEY_CHECK",
}
NAMES = {  # short names for UUIDs we care about
    "fff0": "vendor-svc", "fff3": "FFF3(write)", "fff4": "FFF4(notify)", "fff5": "FFF5(write)",
    "258eafa5-e914-47da-95ca-c5ab0dc85b11": "DJI-svc", "2902": "CCCD", "2a05": "svc-changed",
    "1800": "GAP", "1801": "GATT", "2800": "primary", "2803": "char-decl",
}


def uuid_str(b: bytes) -> str:
    if len(b) == 2:
        return f"{struct.unpack('<H', b)[0]:04x}"
    h = b[::-1].hex()
    s = f"{h[:8]}-{h[8:12]}-{h[12:16]}-{h[16:20]}-{h[20:]}"
    if s.endswith("-0000-1000-8000-00805f9b34fb") and s.startswith("0000"):
        return s[4:8]  # 16-bit SIG / vendor short form
    return s


def entropy(b: bytes) -> float:
    """Shannon entropy in bits per byte (8.0 = random-looking)."""
    if not b:
        return 0.0
    c = collections.Counter(b)
    return -sum(n / len(b) * math.log2(n / len(b)) for n in c.values())


def records(path):
    with open(path, "rb") as f:
        hdr = f.read(16)
        if hdr[:8] != b"btsnoop\0":
            sys.exit(f"{path}: not a btsnoop file")
        dlt = struct.unpack(">I", hdr[12:16])[0]
        if dlt != 1002:
            sys.exit(f"{path}: datalink {dlt}, expected 1002 (HCI UART H4)")
        while True:
            rh = f.read(24)
            if len(rh) < 24:
                return
            orig, incl, flags, _drops, ts = struct.unpack(">IIIIq", rh)
            data = f.read(incl)
            sent = not (flags & 1)  # bit0: 0 = host->controller (phone sent)
            yield (ts - EPOCH_DELTA_US) / 1e6, sent, data


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("log")
    ap.add_argument("--summary", action="store_true", help="per-handle stats only")
    ap.add_argument("--tz", default=None, help="IANA zone for times (default: system local)")
    a = ap.parse_args()
    tz = ZoneInfo(a.tz) if a.tz else None

    handle_uuid = {}            # ATT handle -> uuid string
    pending = {}                # (acl handle, dir) -> [expected_len, bytearray, cid, t]
    stats = collections.defaultdict(lambda: {"n": 0, "bytes": 0, "ent": 0.0, "sizes": collections.Counter()})
    lines = []

    def label(h):
        u = handle_uuid.get(h)
        return f"0x{h:04x} {NAMES.get(u, u) if u else '?'}"

    def on_att(t, sent, conn, p):
        op = p[0]
        name = ATT_OPS.get(op, f"op{op:02x}")
        # Learn handles from discovery responses.
        if op == 0x11 and len(p) > 2:            # read by group type (services)
            ln = p[1]
            for i in range(2, len(p) - ln + 1, ln):
                start, end = struct.unpack("<HH", p[i:i + 4])
                handle_uuid.setdefault(start, uuid_str(p[i + 4:i + ln]))
        elif op == 0x09 and len(p) > 2:          # read by type (char declarations)
            ln = p[1]
            for i in range(2, len(p) - ln + 1, ln):
                rec = p[i:i + ln]
                if ln in (7, 21):                # decl handle, props, value handle, uuid
                    vh = struct.unpack("<H", rec[3:5])[0]
                    handle_uuid[vh] = uuid_str(rec[5:])
        elif op == 0x05 and len(p) > 2:          # find information (descriptors)
            fmt = p[1]
            step = 4 if fmt == 1 else 18
            for i in range(2, len(p) - step + 1, step):
                h = struct.unpack("<H", p[i:i + 2])[0]
                handle_uuid.setdefault(h, uuid_str(p[i + 2:i + step]))
        detail = ""
        value = b""
        if op in (0x12, 0x52, 0x1B, 0x1D, 0x0A) and len(p) >= 3:
            h = struct.unpack("<H", p[1:3])[0]
            value = bytes(p[3:])
            detail = label(h)
            if op in (0x12, 0x52, 0x1B, 0x1D):
                s = stats[(detail, name)]
                s["n"] += 1; s["bytes"] += len(value); s["ent"] += entropy(value); s["sizes"][len(value)] += 1
        elif op in (0x0B, 0x02, 0x03):
            value = bytes(p[1:])
        elif op == 0x01 and len(p) >= 5:
            detail = f"req {ATT_OPS.get(p[1], p[1])} {label(struct.unpack('<H', p[2:4])[0])} code 0x{p[4]:02x}"
        when = dt.datetime.fromtimestamp(t, tz).strftime("%H:%M:%S.%f")[:-3]
        arrow = "phone->bike" if sent else "bike->phone"
        ent = f" H={entropy(value):.1f}" if len(value) >= 8 else ""
        lines.append(f"{when} c{conn:03x} {arrow} {name:16} {detail:22} {value.hex()}{ent}")

    def on_smp(t, sent, conn, p):
        when = dt.datetime.fromtimestamp(t, tz).strftime("%H:%M:%S.%f")[:-3]
        arrow = "phone->bike" if sent else "bike->phone"
        lines.append(f"{when} c{conn:03x} {arrow} SMP {SMP_OPS.get(p[0], p[0])} {bytes(p[1:]).hex()}")

    for t, sent, d in records(a.log):
        if not d or d[0] != 0x02 or len(d) < 5:    # H4 type 2 = ACL data
            continue
        hf, ln = struct.unpack("<HH", d[1:5])
        conn, pb = hf & 0x0FFF, (hf >> 12) & 0x3
        payload = d[5:5 + ln]
        key = (conn, sent)
        if pb in (0, 2):                           # first fragment
            if len(payload) < 4:
                continue
            l2len, cid = struct.unpack("<HH", payload[:4])
            pending[key] = [l2len, bytearray(payload[4:]), cid, t]
        elif pb == 1 and key in pending:           # continuation
            pending[key][1] += payload
        else:
            continue
        l2len, buf, cid, t0 = pending[key]
        if len(buf) >= l2len:
            del pending[key]
            body = bytes(buf[:l2len])
            if cid == 0x0004 and body:
                on_att(t0, sent, conn, body)
            elif cid == 0x0006 and body:
                on_smp(t0, sent, conn, body)

    if not a.summary:
        print("\n".join(lines))
        print()
    print("handle map:", ", ".join(f"0x{h:04x}={NAMES.get(u, u)}" for h, u in sorted(handle_uuid.items())))
    print(f"{'characteristic':24} {'op':12} {'count':>6} {'bytes':>8} {'avg H':>6}  common sizes")
    for (lab, op), s in sorted(stats.items(), key=lambda kv: -kv[1]["n"]):
        sizes = ", ".join(f"{k}x{v}" for k, v in s["sizes"].most_common(4))
        print(f"{lab:24} {op:12} {s['n']:>6} {s['bytes']:>8} {s['ent'] / s['n']:>6.2f}  {sizes}")


if __name__ == "__main__":
    main()
