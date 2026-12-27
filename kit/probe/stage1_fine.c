// stage1_fine.c — 4KB 步长扫描一小段区间，看 TLB 命中的粒度（4KB 页 vs 2MB 块）
#define _GNU_SOURCE
#include <stdio.h>
#include <stdint.h>
#include <stdlib.h>

static inline uint64_t ctr(void){ uint64_t v; __asm__ volatile("mrs %0, cntvct_el0":"=r"(v)); return v; }
static inline void prfm(uint64_t a){ __asm__ volatile("prfm pldl1keep, [%0]"::"r"(a)); }
static int REPS=256;
static int batch(uint64_t a){ uint64_t t0=ctr(); for(int i=0;i<REPS;i++) prfm(a); return (int)(ctr()-t0); }

int main(int argc,char**argv){
    uint64_t lo=0xffffff8736000000ULL, hi=0xffffff8737000000ULL, step=0x1000ULL;
    if(argc>2){ lo=strtoull(argv[1],0,0); hi=strtoull(argv[2],0,0);} 
    if(argc>3) REPS=atoi(argv[3]);
    if(argc>4) step=strtoull(argv[4],0,0);
    size_t n=(hi-lo)/step;
    for(size_t i=0;i<n;i++){
        uint64_t a=lo+i*step;
        int t1=batch(a), t2=batch(a);
        int t=t1<t2?t1:t2;
        if(t<=6 || (n<=4096)) printf("%016llx %d\n",(unsigned long long)a,t);
    }
    return 0;
}
