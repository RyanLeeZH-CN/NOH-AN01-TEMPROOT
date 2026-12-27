import struct, bisect, io

data = open(r'D:\AI Project\_work\Image.raw', 'rb').read()
LINK = 0xffffff8008080000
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

targets = {}
for line in io.open(r'D:\AI Project\noh_an01_4.14.116_kallsyms.txt', encoding='utf-8', errors='ignore'):
    if line.startswith('#') or not line.strip():
        continue
    p = line.split()
    if len(p) != 3:
        continue
    n = p[2]
    if n in ('hkip_update_xid_root', 'hkip_check_xid_root', 'hkip_check_uid_root',
             'hkip_check_gid_root', 'hkip_hvc_dispatch', 'hkip_hvc', 'root_scan_pause',
             'root_scan_resume', 'hkip_init_task', 'hkip_register_ro', 'hkip_register_rowm'):
        targets[int(p[1], 16)] = n

print('targets:', {hex(k): v for k, v in targets.items()})
found = []
for i in range(0, len(data) - 4, 4):
    w = struct.unpack_from('<I', data, i)[0]
    if (w & 0xFC000000) == 0x94000000:
        imm = w & 0x03FFFFFF
        if imm & 0x02000000:
            imm -= 0x04000000
        t = i + imm * 4
        if t in targets:
            found.append((i, t, targets[t]))
for pc, t, n in found:
    print('bl @ %#x (%s) -> %s' % (pc, nm(pc), n))
