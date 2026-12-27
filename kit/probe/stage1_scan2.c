// stage1_scan2.c - 交错参照扫描：每个槽位与两个参照地址交替测量，消除漂移
// 输出: /data/local/tmp/s1s2.txt  每行: slot_ticks ref1_ticks ref2_ticks
#define _GNU_SOURCE
#include <stdio.h>
#include <stdint.h>
#include <stdlib.h>
#include <string.h>

static inline uint64_t ctr(void){ uint64_t v; __asm__ volatile("mrs %0, cntvct_el0":"=r"(v)); return v; }
static inline void prfm(uint64_t a){ __asm__ volatile("prfm pldl1keep, [%0]"::"r"(a)); }
static int REPS=256;
static uint64_t batch(uint64_t a){ uint64_t t0=ctr(); for(int i=0;i<REPS;i++) prfm(a); return ctr()-t0; }

int main(int argc,char**argv){
    uint64_t lo=0xffffff8000000000ULL, hi=0xffffffc000000000ULL, step=0x200000ULL;
    if(argc>2){ lo=strtoull(argv[1],0,0); hi=strtoull(argv[2],0,0);} 
    if(argc>3) REPS=atoi(argv[3]);
    uint64_t R1=0xffffff8000000000ULL;   /* 参照: 1GB 块 (class ~54ns) */
    uint64_t R2=0xffffffd000000000ULL;   /* 参照: 3 级走表 (class ~91ns) */
    FILE *f=fopen("/data/local/tmp/s1s2.txt","w");
    size_t n=(hi-lo)/step;
    for(size_t i=0;i<n;i++){
        uint64_t a=lo+i*step;
        uint64_t t1=batch(a), r1=batch(R1), t2=batch(a), r2=batch(R2), t3=batch(a);
        uint64_t t=(t1<t2?t1:t2); if(t3<t) t=t3;
        fprintf(f,"%llx %llu %llu %llu\n",(unsigned long long)a,(unsigned long long)t,(unsigned long long)r1,(unsigned long long)r2);
    }
    fclose(f);
    printf("done n=%zu\n", n);
    return 0;
}
