#define _GNU_SOURCE
#include <stdio.h>
#include <stdint.h>
#include <signal.h>
#include <setjmp.h>
#include <string.h>
#include <sys/mman.h>

static sigjmp_buf jb;
static void segv(int s){ siglongjmp(jb, 1); }

int main(){
    signal(SIGSEGV, segv); signal(SIGILL, segv); signal(SIGBUS, segv);
    uint64_t a=0,b=0,en=0;
    /* PMUSERENR_EL0 */
    if(!sigsetjmp(jb,1)){ __asm__ volatile("mrs %0, pmuserenr_el0":"=r"(en)); printf("pmuserenr_el0 = %llx\n",(unsigned long long)en); }
    else printf("pmuserenr_el0: fault\n");
    /* PMCCNTR_EL0 */
    if(!sigsetjmp(jb,1)){ __asm__ volatile("mrs %0, pmccntr_el0":"=r"(a)); __asm__ volatile("mrs %0, pmccntr_el0":"=r"(b)); printf("pmccntr_el0 = %llu then %llu (delta %llu)\n",(unsigned long long)a,(unsigned long long)b,(unsigned long long)(b-a)); }
    else printf("pmccntr_el0: fault\n");
    /* 用 pmccntr 量一次循环，确认在增长 */
    if(!sigsetjmp(jb,1)){
        uint64_t t0,t1; __asm__ volatile("isb; mrs %0, pmccntr_el0":"=r"(t0));
        for(volatile int i=0;i<10000;i++){}
        __asm__ volatile("isb; mrs %0, pmccntr_el0":"=r"(t1));
        printf("loop 10000 cycles delta = %lld\n",(long long)(t1-t0));
    } else printf("pmccntr loop: fault\n");
    /* cntvct 单次分辨率对照 */
    { uint64_t t0,t1; __asm__ volatile("isb; mrs %0, cntvct_el0":"=r"(t0)); for(volatile int i=0;i<10000;i++){} __asm__ volatile("isb; mrs %0, cntvct_el0":"=r"(t1)); printf("cntvct loop delta = %lld\n",(long long)(t1-t0)); }
    return 0;
}
