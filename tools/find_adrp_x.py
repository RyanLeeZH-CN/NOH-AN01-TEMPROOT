import struct, bisect, io, sys

data = open(r'D:\AI Project\_work\Image.raw', 'rb').read()
syms = []
for line in io.open(r'D:\AI Project\noh_an01_4.14.116_kallsyms.txt', encoding='utf-8', errors='ignore'):
    if line.startswith('#') or not line.strip():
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
        return '?'
    o, n = syms[i]
    return n + ('+0x%x' % (v - o) if v != o else '')

want_pages = set()
for a in sys.argv[1:]:
    want_pages.add(int(a, 0))

for i in range(0, len(data) - 4, 4):
    w = struct.unpack_from('<I', data, i)[0]
    # ADRP: opcode bits [31]=1, [28:24]=10000
    if (w & 0x9F000000) == 0x90000000:
        immlo = (w >> 29) & 3
        immhi = (w >> 5) & 0x7FFFF
        imm = (immhi << 2) | immlo
        if imm & 0x100000:
            imm -= 0x200000
        page = (i & ~0xFFF) + (imm << 12)
        if page in want_pages:
            print('adrp @ %#x (%s) -> page %#x' % (i, nm(i), page))
