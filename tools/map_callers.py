import struct, re, glob, collections, bisect

slide = 0x315a00000
LINK = 0xffffff8008080000
syms = []
for line in open(r'D:\AI Project\noh_an01_4.14.116_kallsyms.txt', errors='ignore'):
    if line.startswith('#') or not line.strip():
        continue
    p = line.split()
    if len(p) != 3: continue
    typ, off, name = p
    syms.append((int(off, 16), name, typ))
syms_cfi = sorted([s for s in syms if s[1].endswith('.cfi')])
syms_all = sorted(syms)
offs_cfi = [s[0] for s in syms_cfi]
offs_all = [s[0] for s in syms_all]

def lookup(off, table, offs):
    i = bisect.bisect_right(offs, off) - 1
    if i < 0: return None
    so, name, typ = table[i]
    nxt = table[i+1][0] if i+1 < len(table) else so
    return name, off - so, nxt - so

callers = collections.Counter()
for fn in sorted(glob.glob(r'D:\AI Project\_work\blk_raw_*.bin')):
    data = open(fn, 'rb').read()
    i = 0
    while i + 44 <= len(data):
        t = struct.unpack_from('<H', data, i)[0]
        if t == 51 and data[i+2] < 0x40:
            caller = struct.unpack_from('<Q', data, i+16)[0]
            if 0xffffff8000000000 <= caller < 0xffffffffffffffff:
                callers[caller] += 1
            i += 44
        else:
            i += 1

print('slide=%#x link=%#x' % (slide, LINK))
for c, n in callers.most_common(20):
    off = c - LINK - slide
    r_cfi = lookup(off, syms_cfi, offs_cfi)
    r_all = lookup(off, syms_all, offs_all)
    print('%016x n=%-3d off=%#x  cfi=%s  all=%s' % (c, n, off, r_cfi, r_all))
