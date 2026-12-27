#!/usr/bin/env python3
import sys, bisect
syms=[]
for line in open(r'D:\AI Project\noh_an01_4.14.116_kallsyms.txt', errors='ignore'):
    p=line.strip().split(None,2)
    if len(p)==3:
        try: a=int(p[1],0)
        except: continue
        syms.append((a,p[0],p[2]))
syms.sort()
addrs=[s[0] for s in syms]
def find(a):
    i=bisect.bisect_right(addrs,a)-1
    if i<0: return None
    return syms[i]
if __name__=='__main__':
    for x in sys.argv[1:]:
        a=int(x,0)
        s=find(a)
        if s: print(f'0x{a:x} -> {s[2]} ({s[1]}) +0x{a-s[0]:x}')
        else: print(f'0x{a:x} -> ?')
