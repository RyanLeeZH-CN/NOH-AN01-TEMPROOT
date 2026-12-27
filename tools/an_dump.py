import collections, sys, os

base = r'D:\AI Project\NOH-AN01-Kit\报告'
for fn in ['dump_block2.txt', 'dump_block1.txt', 'dump_block5.txt']:
    p = os.path.join(base, fn)
    vals = collections.Counter()
    low = []
    n = 0
    with open(p) as f:
        for line in f:
            q = line.split()
            if len(q) != 2:
                continue
            a = int(q[0], 16)
            v = int(q[1])
            n += 1
            vals[v] += 1
            if v <= 12:
                low.append((a, v))
    print(fn, 'lines', n, 'min', min(vals), 'top', vals.most_common(6))
    if low:
        print(' low count', len(low), 'first', hex(low[0][0]), 'last', hex(low[-1][0]))
        runs = []
        s = low[0][0]
        prev = low[0][0]
        cnt = 1
        for a, v in low[1:]:
            if a == prev + 0x1000:
                prev = a
                cnt += 1
            else:
                runs.append((s, prev, cnt))
                s = a
                prev = a
                cnt = 1
        runs.append((s, prev, cnt))
        runs_span = sorted(runs, key=lambda r: -(r[1] - r[0]))[:8]
        for r in runs_span:
            print('  run', hex(r[0]), '-', hex(r[1]), 'pages', r[2])
        blk = collections.Counter(a >> 21 for a, v in low)
        print('  top 2M blocks', [(hex(b << 21), c) for b, c in blk.most_common(10)])
