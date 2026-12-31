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
md.detail = False


def dis(off, n=64):
    b = data[off : off + n * 4]
    print(f"--- 0x{off:x} ({n} insns) ---")
    for ins in md.disasm(b, off):
        print(f"{ins.address:08x}: {ins.mnemonic:8s} {ins.op_str}")


if __name__ == "__main__":
    off = int(sys.argv[1], 0)
    n = int(sys.argv[2], 0) if len(sys.argv) > 2 else 64
    dis(off, n)
