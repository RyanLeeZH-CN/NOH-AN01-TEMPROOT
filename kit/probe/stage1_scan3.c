// stage1_scan3.c — 只扫 RAM 线性映射区间 (8GB, 2MB 步长)，多趟取最小，输出每槽耗时
#define _GNU_SOURCE
#include <stdio.h>
#include <stdint.h>
#include <stdlib.h>

static inline uint64_t ctr(void){ uint64_t v; __asm__ volatile("mrs %0, cntvct_el0":"=r"(v)); return v; }
static inline void prfm(uint64_t a){ __asm__ volatile("prfm pldl1keep, [%0]"::"r"(a)); }
static int REPS=512;
static int batch(uint64_t a){ uint64_t t0=ctr(); for(int i=0;i<REPS;i++) prfm(a); int d=(int)(ctr()-t0); return d; }

int main(int argc, char **argv){
    uint64_t lo=0xffffff8000000000ULL, hi=0xffffff8200000000ULL, step=0x200000ULL;
    if(argc>2){ lo=strtoull(argv[1],0,0); hi=strtoull(argv[2],0,0);} 
    if(argc>3) REPS=atoi(argv[3]);
    size_t n=(hi-lo)/step;
    int *best=malloc(sizeof(int)*n);
    for(size_t i=0;i<n;i++) best[i]=1<<30;
    for(int pass=0; pass<3; pass++){
        for(size_t i=0;i<n;i++){
            uint64_t a = lo + i*step;
            int v = batch(a);
            if(v<best[i]) best[i]=v;
        }
    }
    FILE *f=fopen("/data/local/tmp/s1s3.txt","w");
    for(size_t i=0;i<n;i++) fprintf(f,"%llx %d\n",(unsigned long long)(lo+i*step), best[i]);
    fclose(f);
    printf("done n=%zu\n", n);
    return 0;
}
