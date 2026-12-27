// t1.c - 检查计数器是否可用，并用批量 prefetch 测时间
#define _GNU_SOURCE
#include <stdio.h>
#include <stdint.h>
#include <stdlib.h>
#include <string.h>
#include <time.h>
#include <sys/mman.h>

static inline uint64_t ctr(void){ uint64_t v; __asm__ volatile("mrs %0, cntvct_el0":"=r"(v)); return v; }
static inline uint64_t ctf(void){ uint64_t v; __asm__ volatile("mrs %0, cntfrq_el0":"=r"(v)); return v; }

static uint64_t now_ns(void){ struct timespec ts; clock_gettime(CLOCK_MONOTONIC_RAW,&ts); return (uint64_t)ts.tv_sec*1000000000ull+ts.tv_nsec; }

static void batch(uint64_t addr, int n){
    for(int i=0;i<n;i++) __asm__ volatile("prfm pldl1keep, [%0]" :: "r"(addr));
}

int main(){
    printf("cntfrq_el0 = %llu\n",(unsigned long long)ctf());
    printf("cntvct 1 = %llu\n",(unsigned long long)ctr());
    uint64_t s=ctr(); for(volatile int i=0;i<100000;i++){} printf("cntvct after spin = %llu (delta=%llu)\n",(unsigned long long)ctr(),(unsigned long long)(ctr()-s));
    printf("clock_gettime now = %llu\n",(unsigned long long)now_ns());
    printf("clock_gettime now2= %llu\n",(unsigned long long)now_ns());

    char *m = mmap(0,4096,PROT_READ|PROT_WRITE,MAP_PRIVATE|MAP_ANONYMOUS,-1,0); m[0]=1;
    uint64_t addrs[] = { (uint64_t)m, 0x4000000000ULL,
        0xffffff8000000000ULL, 0xffffff8008080000ULL, 0xffffff8010000000ULL,
        0xffffff9000000000ULL, 0xffffffc000000000ULL, 0xffffffd000000000ULL };
    const char *names[] = {"user-mapped","user-unmapped","ff8000000000","ff8008080000","ff8010000000",
                           "ff9000000000","ffc000000000","ffd000000000"};
    printf("\n== 批量时间（100000 次 prfm，纳秒）==\n");
    for (int i=0;i<8;i++){
        uint64_t a=now_ns(); batch(addrs[i],100000); uint64_t b=now_ns();
        printf("  %-14s %016llx : %llu ns  (%llu.%llu ns/op)\n", names[i],
               (unsigned long long)addrs[i], (unsigned long long)(b-a),
               (unsigned long long)((b-a)/100000), (unsigned long long)((b-a)%100000/1000));
    }
    return 0;
}
