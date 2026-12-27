import sys
from capstone import *
data = open(r'D:\AI Project\_work\Image.raw','rb').read()
md = Cs(CS_ARCH_ARM64, CS_MODE_ARM)
off = int(sys.argv[1],0); n = int(sys.argv[2],0)
for ins in md.disasm(data[off:off+n*4], off):
    print('%08x: %-8s %s' % (ins.address, ins.mnemonic, ins.op_str))
