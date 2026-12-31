#!/usr/bin/env python3
import os
import sys
from capstone import CS_ARCH_ARM64, CS_MODE_ARM, Cs

KERNEL_IMAGE = os.environ.get("KERNEL_IMAGE", "Image.raw")
if not os.path.isfile(KERNEL_IMAGE):
    sys.exit(f"Kernel image not found: {KERNEL_IMAGE} (set KERNEL_IMAGE=/path/to/Image.raw)")

with open(KERNEL_IMAGE, "rb") as f:
    data = f.read()

md = Cs(CS_ARCH_ARM64, CS_MODE_ARM)
off = int(sys.argv[1], 0)
n = int(sys.argv[2], 0)
for ins in md.disasm(data[off : off + n * 4], off):
    print("%08x: %-8s %s" % (ins.address, ins.mnemonic, ins.op_str))
