import io
p = r'D:\AI Project\NOH-AN01-Kit\probe\stage5.c'
s = io.open(p, encoding='utf-8').read()
NL = chr(10)
BS = chr(92)
bad = 'snprintf(mb, sizeof(mb), "%s a=%ld b=%ld c=%ld' + NL + '", a, (long)(b), (long)(c), 0L)'
good = 'snprintf(mb, sizeof(mb), "%s a=%ld b=%ld c=%ld' + BS + 'n", a, (long)(b), (long)(c), 0L)'
print('found', bad in s)
s = s.replace(bad, good)
io.open(p, 'w', encoding='utf-8', newline='\n').write(s)
