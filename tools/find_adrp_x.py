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

syms = []
with open(KALLSYMS, encoding="utf-8", errors="ignore") as f:
    for line in f:
        if line.startswith("#") or not line.strip():
            continue
        p = line.split()
        if len(p) != 3:
            continue
        syms.append((int(p[1], 16), p[2]))
syms.sort()
offs = [s[0] for s in syms]


def nm(v):
    i = bisect.bisect_right(offs, v) - 1
    if i < 0:
        return "?"
    o, n = syms[i]
    return n + ("+0x%x" % (v - o) if v != o else "")


want_pages = {int(a, 0) for a in sys.argv[1:]}

for i in range(0, len(data) - 4, 4):
    w = struct.unpack_from("<I", data, i)[0]
    # ADRP: opcode bits [31]=1, [28:24]=10000
    if (w & 0x9F000000) == 0x90000000:
        immlo = (w >> 29) & 3
        immhi = (w >> 5) & 0x7FFFF
        imm = (immhi << 2) | immlo
        if imm & 0x100000:
            imm -= 0x200000
        page = (i & ~0xFFF) + (imm << 12)
        if page in want_pages:
            print("adrp @ %#x (%s) -> page %#x" % (i, nm(i), page))
