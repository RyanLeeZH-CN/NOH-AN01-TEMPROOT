import struct, sys, glob
for fn in sorted(glob.glob(r'D:\AI Project\_work\raw_*.bin')):
    data = open(fn, 'rb').read()
    if not data:
        continue
    print('==', fn, len(data))
    # print first 96 bytes hex
    print('head:', data[:96].hex(' '))
    # search for plausible kernel pointers 0xffffff8xxxxxxx / 0xffffffc...
    ptrs = []
    for i in range(0, len(data) - 8):
        v = struct.unpack_from('<Q', data, i)[0]
        if 0xffffff8000000000 <= v <= 0xffffffc000000000:
            ptrs.append((i, v))
    print('kernel ptr-like hits:', len(ptrs))
    for i, v in ptrs[:20]:
        print('  off %04x: %016x' % (i, v))
