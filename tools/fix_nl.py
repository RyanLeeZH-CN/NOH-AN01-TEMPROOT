import io
p = r'D:\AI Project\NOH-AN01-Kit\probe\stage5.c'
s = io.open(p, encoding='utf-8').read()
NL = chr(10)
BS = chr(92)
b1 = 'ew = write(efd, "0' + NL + '", 2);'
g1 = 'ew = write(efd, "0' + BS + 'n", 2);'
b2 = 'const char *m = "uid0 via init_cred stage6' + NL + '";'
g2 = 'const char *m = "uid0 via init_cred stage6' + BS + 'n";'
print('found1', b1 in s, 'found2', b2 in s)
s = s.replace(b1, g1).replace(b2, g2)
io.open(p, 'w', encoding='utf-8', newline='\n').write(s)
