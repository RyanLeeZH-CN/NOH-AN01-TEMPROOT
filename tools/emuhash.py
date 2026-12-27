#!/usr/bin/env python3
import struct, re, sys
from capstone import *
data=open(r'D:\AI Project\_work\Image.raw','rb').read()
md=Cs(CS_ARCH_ARM64,CS_MODE_ARM)
ins=list(md.disasm(data[0x20d7fc:0x20d8e0],0x20d7fc))
def pnum(s):
    s=s.strip().lstrip('#')
    return int(s,0)
def kernel_hash(mm, addr):
    mem=bytearray(0x40)
    struct.pack_into('<Q',mem,0,mm)
    struct.pack_into('<Q',mem,8,addr & ~0xfff)
    struct.pack_into('<I',mem,0x10,addr & 0xfff)
    regs={i:0 for i in range(32)}
    def getr(name):
        name=name.strip()
        if name.startswith('w'): return regs[int(name[1:])] & 0xffffffff
        return regs[int(name[1:])]
    def getop(name):
        name=name.strip()
        if name.startswith('#'): return pnum(name)
        return getr(name)
    def setr(name,v):
        name=name.strip()
        if name.startswith('w'): regs[int(name[1:])] = v & 0xffffffff
        else: regs[int(name[1:])] = v & 0xffffffffffffffff
    def rol32(x,n):
        n&=31
        return ((x<<n)|(x>>(32-n)))&0xffffffff if n else (x&0xffffffff)
    for i in ins:
        mn=i.mnemonic; op=i.op_str
        if mn=='ret': break
        if mn=='ldp':
            m=re.match(r'(\w+), (\w+), \[(\w+)(?:, #([^\]]+))?\]', op)
            r1,r2,rb,off=m.groups(); off=pnum(off) if off else 0
            a=getr(rb)+off
            if r1.startswith('w'):
                setr(r1, struct.unpack_from('<I',mem,a)[0]); setr(r2, struct.unpack_from('<I',mem,a+4)[0])
            else:
                setr(r1, struct.unpack_from('<Q',mem,a)[0]); setr(r2, struct.unpack_from('<Q',mem,a+8)[0])
        elif mn=='adrp':
            parts=[p.strip() for p in op.split(',')]
            setr(parts[0], pnum(parts[1]))
        elif mn=='ldr':
            m=re.match(r'(\w+), \[(\w+)(?:, #([^\]]+))?\]', op)
            r1,rb,off=m.groups(); off=pnum(off) if off else 0
            a=getr(rb)+off
            g={0x2d1a050:2048, 0x2d1a060:0}
            if a in g:
                setr(r1, g[a])
            elif r1.startswith('w'): setr(r1, struct.unpack_from('<I',mem,a)[0])
            else: setr(r1, struct.unpack_from('<Q',mem,a)[0])
        elif mn=='mov':
            parts=[p.strip() for p in op.split(',')]
            if parts[1].startswith('#'): setr(parts[0], pnum(parts[1]))
            else: setr(parts[0], getr(parts[1]))
        elif mn=='movk':
            parts=[p.strip() for p in op.split(',')]
            v=getr(parts[0])
            sh=16 if len(parts)>2 else 0
            if len(parts)>2: sh=int(parts[2].split('#')[1],0)
            mask=0xffff<<sh
            v=(v & ~mask) | ((pnum(parts[1]) & 0xffff)<<sh)
            setr(parts[0], v)
        elif mn=='add':
            parts=[p.strip() for p in op.split(',')]
            v2=getop(parts[2])
            if len(parts)>3 and parts[3].startswith('lsl'):
                v2 <<= int(parts[3].split('#')[1],0)
            setr(parts[0], getop(parts[1])+v2)
        elif mn=='sub':
            parts=[p.strip() for p in op.split(',')]
            setr(parts[0], getop(parts[1])-getop(parts[2]))
        elif mn=='eor':
            parts=[p.strip() for p in op.split(',')]
            if len(parts)==4 and parts[3].startswith('ror'):
                rot=int(parts[3].split('#')[1],0)
                v=rol32(getr(parts[2]), 32-rot)
            else:
                v=getr(parts[2])
            setr(parts[0], getr(parts[1]) ^ v)
        elif mn=='ror':
            parts=[p.strip() for p in op.split(',')]
            rot=int(parts[2].split('#')[1],0)
            setr(parts[0], rol32(getr(parts[1]), 32-rot))
        elif mn=='and':
            parts=[p.strip() for p in op.split(',')]
            setr(parts[0], getop(parts[1]) & getop(parts[2]))
        else:
            print('UNHANDLED',hex(i.address),mn,op); sys.exit(1)
    return getr('x0') & 0xffffffff
if __name__=='__main__':
    addrs=[0x0000007d0befe0c8,0x0000006d0c8660c8,0x0000006d0cff90c8,0x0000006d0e06d0c8]
    for mm in [0,0xffffff8001234000,0xffffff87abcdef00]:
        print(hex(mm), [kernel_hash(mm,a)>>6 for a in addrs])
