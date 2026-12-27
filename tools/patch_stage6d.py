import io
p = r'D:\AI Project\NOH-AN01-Kit\probe\stage5.c'
s = io.open(p, encoding='utf-8').read()
tail = io.open(r'D:\AI Project\_work\stage6_tail.c', encoding='utf-8').read()
a = s.index('          g_milestone = 32;')
b = s.index('        pass = (banner_ok')
# find the closing of the inner if/braces: replace from a up to the line before '        pass = (banner_ok'
# current text between a and b ends with "        }\n"
new = tail + '        }\n'
s = s[:a] + new + s[b:]
io.open(p, 'w', encoding='utf-8', newline='\n').write(s)
print('tail replaced')
