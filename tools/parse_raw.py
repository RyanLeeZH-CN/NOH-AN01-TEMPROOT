import struct, re, glob, collections

# parse text trace
text_recs = collections.defaultdict(collections.Counter)
pat = re.compile(r'\[(\d+)\].*sched_blocked_reason: pid=(\d+) iowait=(\d+) caller=([^ ]+) delay=(\d+)')
for line in open(r'D:\AI Project\_work\blk_trace.txt', errors='ignore'):
    m = pat.search(line)
    if m:
        cpu = int(m.group(1)); pid = int(m.group(2)); caller = m.group(4); delay = int(m.group(5))
        text_recs[cpu][(pid, caller, delay)] += 1

# parse raw
raws = []
for fn in sorted(glob.glob(r'D:\AI Project\_work\blk_raw_*.bin')):
    cpu = int(fn.split('_')[-1].split('.')[0])
    data = open(fn, 'rb').read()
    i = 0
    while i + 44 <= len(data):
        t = struct.unpack_from('<H', data, i)[0]
        if t == 51 and data[i+2] < 0x40:
            flags, pc = data[i+2], data[i+3]
            common_pid = struct.unpack_from('<i', data, i+4)[0]
            pid = struct.unpack_from('<i', data, i+8)[0]
            caller = struct.unpack_from('<Q', data, i+16)[0]
            io_wait = data[i+24]
            delay = struct.unpack_from('<Q', data, i+32)[0]
            raws.append((cpu, pid, caller, io_wait, delay, flags, pc, common_pid))
            i += 44
        else:
            i += 1

print('raw records:', len(raws), 'text records:', sum(sum(c.values()) for c in text_recs.values()))
# summarize caller values
cnt = collections.Counter(r[2] for r in raws)
for caller, c in cnt.most_common(10):
    print(' caller %016x count %d' % (caller, c))

# match each raw record to text by (cpu, pid, delay)
sym_bases = {
    'rcu_gp_kthread': (0x1df024, 0x1de18d0),
}
results = collections.Counter()
for (cpu, pid, caller, io_wait, delay, flags, pc, common_pid) in raws:
    d10 = delay >> 10
    for (tpid, tcaller, tdelay), c in text_recs.get(cpu, {}).items():
        if tpid == pid and abs(tdelay - d10) <= 1:
            # tcaller like name+0x83c/0xe4c
            m = re.match(r'([^+]+)\+0x([0-9a-f]+)/([0-9a-f]+)', tcaller)
            if not m:
                continue
            name, off, size = m.group(1), int(m.group(2), 16), int(m.group(3), 16)
            base = sym_bases.get(name, (None, None))
            for label, symoff in (('body', base[0]), ('thunk', base[1])):
                if symoff is None: continue
                slide = caller - off - (0xffffff8008080000 + symoff)
                results[(name, hex(symoff), label, hex(slide), hex(slide & 0x1fffff))] += 1
for k, v in results.most_common(20):
    print(k, v)
