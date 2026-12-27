
import sys, statistics
def detect(path):
    vals={}
    for line in open(path):
        a,t=line.split(); vals[int(a,16)]=int(t)
    items=sorted(vals.items())
    med=statistics.median(v for _,v in items)
    thr=med*0.5
    best=(0,None)
    cur=0; start=None
    for i,(a,v) in enumerate(items):
        if v<=thr:
            if cur==0: start=i
            cur+=1
            if cur>best[0]: best=(cur,start)
        else:
            cur=0
    ln,st=best
    B0=items[st][0]
    slide=B0-0x180000-0xffffff8008080000
    return slide,B0,ln,med,thr
if __name__=='__main__':
    slide,B0,ln,med,thr=detect(sys.argv[1])
    print('DETECT slide=%#x B0=%#x run=%d median=%s thr=%.1f' % (slide,B0,ln,med,thr))
