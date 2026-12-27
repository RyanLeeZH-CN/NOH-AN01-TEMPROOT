// t2.c - 交错测量：候选地址与参照地址交替，抵消温度/频率漂移
#define _GNU_SOURCE
#include <stdio.h>
#include <stdint.h>
#include <stdlib.h>
#include <string.h>
#include <time.h>
#include <unistd.h>
#include <sys/mman.h>

static inline uint64_t ctr(void){ uint64_t v; __asm__ volatile("mrs %0, cntvct_el0":"=r"(v)); return v; }
static inline void prfm(uint64_t a){ __asm__ volatile("prfm pldl1keep, [%0]"::"r"(a)); }
static inline uint64_t now_ns(void){ struct timespec ts; clock_gettime(CLOCK_MONOTONIC_RAW,&ts); return (uint64_t)ts.tv_sec*1000000000ull+ts.tv_nsec; }
static int REPS=1024;
static uint64_t batch(uint64_t a){ uint64_t t0=ctr(); for(int i=0;i<REPS;i++) prfm(a); return ctr()-t0; }

int main(){
    /* 校准 cntvct 频率 */
    uint64_t c0=ctr(), n0=now_ns(); usleep(200000); uint64_t c1=ctr(), n1=now_ns();
    double tps = (double)(c1-c0) / ((double)(n1-n0)/1e9);
    printf("calib: cntvct rate = %.0f Hz (cntfrq=1920000) -> 1 tick = %.1f ns\n", tps, 1e9/tps);

    char *um = mmap(0,4096,PROT_READ|PROT_WRITE,MAP_PRIVATE|MAP_ANONYMOUS,-1,0); um[0]=1;
    struct { const char *n; uint64_t a; } S[] = {
        {"user-mapped", (uint64_t)um},
        {"user-unmapped", 0x4000000000ULL},
        {"lin+0x00000000", 0xffffff8000000000ULL},
        {"lin+0x08080000", 0xffffff8008080000ULL},
        {"lin+0x10000000", 0xffffff8010000000ULL},
        {"lin+0x39e00000", 0xffffff8039e00000ULL},
        {"lin+0x1d0000000",0xffffff81d0000000ULL},
        {"lin+0x2c1a00000",0xffffff82c1a00000ULL},
        {"x+2e0600000",    0xffffff82e0600000ULL},
        {"far+0x700000000",0xffffff8700000000ULL},
        {"far+0x3e80000000",0xffffffbe80000000ULL},
        {"c000000000",     0xffffffc000000000ULL},
        {"d000000000",     0xffffffd000000000ULL},
        {"e000000000",     0xffffffe000000000ULL},
        {"f000000000",     0xfffffff000000000ULL},
    };
    int N = sizeof(S)/sizeof(S[0]);
    const int TRIALS = 25;
    double sum[32]={0};
    for (int t=0;t<TRIALS;t++){
        for (int i=0;i<N;i++){ sum[i] += batch(S[i].a); }
    }
    printf("\n%-18s %-14s %10s  %8s\n","name","addr","ticks(avg)","ns/prefetch");
    for (int i=0;i<N;i++){
        double avg = sum[i]/TRIALS;
        printf("%-18s %016llx %10.1f  %8.1f\n", S[i].n, (unsigned long long)S[i].a, avg,
               (avg/tps*1e9)/REPS);
    }
    return 0;
}
