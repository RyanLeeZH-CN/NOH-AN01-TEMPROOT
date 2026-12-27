// stage1_scan.c v2 - 扫描内核高半区，按 class 归类并输出连续区间；同时保存原始数据
#define _GNU_SOURCE
#include <stdio.h>
#include <stdint.h>
#include <stdlib.h>
#include <string.h>
#include <sys/mman.h>

static inline uint64_t tick(void){ uint64_t v; __asm__ volatile("mrs %0, cntvct_el0":"=r"(v)); return v; }
static inline void prfm(uint64_t a){ __asm__ volatile("prfm pldl1keep, [%0]"::"r"(a)); }
static int REPS = 512;
static int probe_ticks(uint64_t a){ uint64_t t0=tick(); for(int i=0;i<REPS;i++) prfm(a); return (int)(tick()-t0); }
static char cls(int t){ if(t<=5)return 'A'; if(t<=32)return 'B'; if(t<=64)return 'C'; if(t<=110)return 'D'; return 'E'; }

int main(int argc,char**argv){
    uint64_t lo=0xffffff8000000000ULL, hi=0xffffffc000000000ULL, step=0x200000ULL;
    if(argc>2){ lo=strtoull(argv[1],0,0); hi=strtoull(argv[2],0,0);} 
    if(argc>3) REPS=atoi(argv[3]);
    if(argc>4) step=strtoull(argv[4],0,0);
    size_t n=(hi-lo)/step;
    int *val=malloc(sizeof(int)*n);
    for(size_t i=0;i<n;i++) val[i]=probe_ticks(lo+i*step);
    FILE *f=fopen("/data/local/tmp/s1s_raw.txt","w");
    if(f){ for(size_t i=0;i<n;i++) fprintf(f,"%llx %d\n",(unsigned long long)(lo+i*step),val[i]); fclose(f); }
    /* 归并输出 */
    size_t i=0;
    while(i<n){
        char c=cls(val[i]); size_t j=i; int mn=val[i], mx=val[i];
        while(j+1<n && cls(val[j+1])==c){ j++; if(val[j]<mn)mn=val[j]; if(val[j]>mx)mx=val[j]; }
        printf("[%c] %016llx .. %016llx  slots=%zu (%zuMB)  ticks %d..%d\n",
               c,(unsigned long long)(lo+i*step),(unsigned long long)(lo+(j+1)*step),
               j-i+1,(j-i+1)*(step>>20),mn,mx);
        i=j+1;
    }
    return 0;
}
