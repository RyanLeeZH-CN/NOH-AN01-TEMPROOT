#!/usr/bin/env python3
import sys
from capstone import *
data = open(r'D:\AI Project\_work\Image.raw','rb').read()
md = Cs(CS_ARCH_ARM64, CS_MODE_ARM)
md.detail = False
def dis(off, n=64, base=None):
    b = data[off:off+n*4]
    print(f'--- 0x{off:x} ({n} insns) ---')
    for i in md.disasm(b, off):
        print(f'{i.address:08x}: {i.mnemonic:8s} {i.op_str}')
if __name__ == '__main__':
    off = int(sys.argv[1], 0)
    n = int(sys.argv[2], 0) if len(sys.argv) > 2 else 64
    dis(off, n)
