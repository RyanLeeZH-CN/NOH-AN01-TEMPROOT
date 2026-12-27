import io
p = r'D:\AI Project\NOH-AN01-Kit\probe\stage5.c'
s = io.open(p, encoding='utf-8').read()
blk = io.open(r'D:\AI Project\_work\stage6_block3.c', encoding='utf-8').read()
a = s.index('        /* ---------- 阶段 6')
b = s.index('        pass = (banner_ok')
s = s[:a] + blk + s[b:]
io.open(p, 'w', encoding='utf-8', newline='\n').write(s)
print('stage6 block3 spliced, len', len(s))
