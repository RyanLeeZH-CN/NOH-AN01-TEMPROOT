// stage1_levels2.c — 标定第二段：在“先冲刷 cache/TLB 再测”的条件下各探针的耗时
// 目的：分清 24 档与 42 档到底是「2级块映射」还是「3级页表（冷）」
#define _GNU_SOURCE
#include <stdio.h>
#include <stdint.h>
#include <stdlib.h>
#include <string.h>
#include <unistd.h>
#include <sys/mman.h>

static inline uint64_t ctr(void){ uint64_t v; __asm__ volatile("mrs %0, cntvct_el0":"=r"(v)); return v; }
static inline void prfm(uint64_t a){ __asm__ volatile("prfm pldl1keep, [%0]"::"r"(a)); }
static int REPS=256;
static int batch(uint64_t a){ uint64_t t0=ctr(); for(int i=0;i<REPS;i++) prfm(a); return (int)(ctr()-t0); }

static volatile char *thrash; static size_t thrash_sz = 32*1024*1024;
static void thrash_caches(void){
    volatile char sink=0;
    for(size_t i=0;i<thrash_sz;i+=64) sink ^= thrash[i];
    (void)sink;
}

int main(int argc,char**argv){
    int rounds = argc>1? atoi(argv[1]) : 25;
    uint64_t base = 0x7000000000ULL;
    void *r = mmap((void*)base, 0x400000, PROT_READ|PROT_WRITE, MAP_PRIVATE|MAP_ANONYMOUS|MAP_FIXED, -1, 0);
    if(r==MAP_FAILED){ perror("mmap"); return 1; }
    *(volatile char*)(base+0x1000)=1;
    mprotect((void*)(base+0x1000),0x1000,PROT_NONE);
    thrash = mmap(NULL, thrash_sz, PROT_READ|PROT_WRITE, MAP_PRIVATE|MAP_ANONYMOUS, -1, 0);
    if(thrash==MAP_FAILED){ perror("mmap thrash"); return 1; }
    for(size_t i=0;i<thrash_sz;i+=4096) thrash[i]=1;

    struct { const char *n; uint64_t a; } P[] = {
        {"U_permdeny(3lvl)", base+0x1000},
        {"U_l3miss",         base+0x2000},
        {"U_l2miss",         0x4000000000ULL},
        {"K_8000000000",     0xffffff8000000000ULL},
        {"K_8008080000",     0xffffff8008080000ULL},
        {"K_bfc0000000",     0xffffffbfc0000000ULL},
        {"K_c000000000",     0xffffffc000000000ULL},
        {"K_8736080000",     0xffffff8736080000ULL},
        {"K_8740000000",     0xffffff8740000000ULL},
        {"K_f340000000",     0xfffffff340000000ULL},
    };
    int N=sizeof(P)/sizeof(P[0]);
    int cold[16], warm[16];
    for(int i=0;i<N;i++){ cold[i]=1<<30; warm[i]=1<<30; }
    for(int rr=0; rr<rounds; rr++){
        for(int i=0;i<N;i++){
            /* warm: 直接测 */
            int t=batch(P[i].a); if(t<warm[i]) warm[i]=t;
            /* cold: 先冲刷 32MB，再测 */
            thrash_caches();
            int u=batch(P[i].a); if(u<cold[i]) cold[i]=u;
        }
    }
    printf("%-18s %-18s %6s %6s\n","name","addr","warm","cold");
    for(int i=0;i<N;i++) printf("%-18s %016llx %6d %6d\n", P[i].n, (unsigned long long)P[i].a, warm[i], cold[i]);
    return 0;
}
