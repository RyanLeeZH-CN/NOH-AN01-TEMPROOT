#!/usr/bin/env python3
import bisect
import os
import struct
import sys

REPO = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
KALLSYMS = os.environ.get(
    "KALLSYMS",
    os.path.join(REPO, "kit", "dev", "noh_an01_4.14.116_kallsyms.txt"),
)
KERNEL_IMAGE = os.environ.get("KERNEL_IMAGE", "Image.raw")

if not os.path.isfile(KERNEL_IMAGE):
    sys.exit(f"Kernel image not found: {KERNEL_IMAGE} (set KERNEL_IMAGE=/path/to/Image.raw)")

with open(KERNEL_IMAGE, "rb") as f:
    data = f.read()

TARGET_NAMES = {
    "hkip_update_xid_root",
    "hkip_check_xid_root",
    "hkip_check_uid_root",
    "hkip_check_gid_root",
    "hkip_hvc_dispatch",
    "hkip_hvc",
    "root_scan_pause",
    "root_scan_resume",
    "hkip_init_task",
    "hkip_register_ro",
    "hkip_register_rowm",
}

syms = []
targets = {}
with open(KALLSYMS, encoding="utf-8", errors="ignore") as f:
    for line in f:
        if line.startswith("#") or not line.strip():
            continue
        p = line.split()
        if len(p) != 3:
            continue
        off = int(p[1], 16)
        name = p[2]
        syms.append((off, name))
        if name in TARGET_NAMES:
            targets[off] = name

syms.sort()
offs = [s[0] for s in syms]


def nm(v):
    i = bisect.bisect_right(offs, v) - 1
    if i < 0:
        return "?"
    o, n = syms[i]
    return n + ("+0x%x" % (v - o) if v != o else "")


print("targets:", {hex(k): v for k, v in targets.items()})
for i in range(0, len(data) - 4, 4):
    w = struct.unpack_from("<I", data, i)[0]
    if (w & 0xFC000000) == 0x94000000:
        imm = w & 0x03FFFFFF
        if imm & 0x02000000:
            imm -= 0x04000000
        t = i + imm * 4
        if t in targets:
            print("bl @ %#x (%s) -> %s" % (i, nm(i), targets[t]))
