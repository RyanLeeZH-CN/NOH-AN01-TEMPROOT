import sys
from collections import Counter
def detect(path, base=0xffffff8000000000, step=0x200000, n=65536, thr=8):
    vals={}
    for line in open(path):
        a,t=line.split(); vals[int(a,16)]=int(t)
    addrs=sorted(vals)
    assert len(addrs)==n
    # low blocks
    low=[a for a in addrs if vals[a] <= thr]
    # cluster with gap tolerance 2 blocks
    clusters=[]
    cur=[low[0]] if low else []
    for a in low[1:]:
        if a - cur[-1] <= 3*step:
            cur.append(a)
        else:
            clusters.append(cur); cur=[a]
    if cur: clusters.append(cur)
    clusters.sort(key=lambda c: -(c[-1]-c[0]))
    c=clusters[0]
    span=(c[-1]-c[0])//step+1
    # first low block of cluster
    B0=c[0]
    img_start = B0 - 0x180000
    slide = img_start - 0xffffff8008080000
    return slide, B0, span, len(c), [(hex(x),vals[x]) for x in c[:30]], [(hex(x[0]),hex(x[-1]),len(x),(x[-1]-x[0])//step+1) for x in clusters[:5]]

if __name__ == '__main__':
    slide,B0,span,nlow,detail,top = detect(sys.argv[1])
    print('B0=%#x span=%d nlow=%d slide=%#x' % (B0, span, nlow, slide))
    print('top clusters:', top)
