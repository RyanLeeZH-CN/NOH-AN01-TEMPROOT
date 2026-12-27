import io
p = r'D:\AI Project\NOH-AN01-Kit\probe\stage5.c'
s = io.open(p, encoding='utf-8').read()
tail = io.open(r'D:\AI Project\_work\stage6_ctx.c', encoding='utf-8').read()
a = s.index('          g_milestone = 32;')
b = s.index('        pass = (banner_ok')
s = s[:a] + tail + s[b:]
io.open(p, 'w', encoding='utf-8', newline='\n').write(s)
print('ctx probe spliced')
