// stage1_levels3.c — 4 种页表状态 × 内核参考点 的交错标定
//   U_l1empty : PGD 项为空（整 1GB 区没页表）
//   U_l2empty : PGD 有表、PMD 项为空
//   U_l3empty : PGD/PMD 有表、PTE 项为空
//   U_permdeny: PTE 有效但无权限
//   U_present : PTE 有效有权限（TLB 热）
#define _GNU_SOURCE
#include <stdio.h>
#include <stdint.h>
#include <stdlib.h>
#include <unistd.h>
#include <sys/mman.h>

static inline uint64_t ctr(void){ uint64_t v; __asm__ volatile("mrs %0, cntvct_el0":"=r"(v)); return v; }
static inline void prfm(uint64_t a){ __asm__ volatile("prfm pldl1keep, [%0]"::"r"(a)); }
static int REPS=256;
static int batch(uint64_t a){ uint64_t t0=ctr(); for(int i=0;i<REPS;i++) prfm(a); return (int)(ctr()-t0); }

int main(int argc,char**argv){
    int rounds = argc>1? atoi(argv[1]):30;

    /* 在 0x7000000000（1GB 区）里建一张 PTE 表 */
    uint64_t base = 0x7000000000ULL;
    void *r = mmap((void*)base, 0x400000, PROT_READ|PROT_WRITE,
                   MAP_PRIVATE|MAP_ANONYMOUS|MAP_FIXED, -1, 0);
    if (r==MAP_FAILED){ perror("mmap"); return 1; }
    *(volatile char*)(base+0x1000)=1;          /* 触碰 -> PGD+PMD+PTE 表都建立 */
    mprotect((void*)(base+0x1000),0x1000,PROT_NONE);   /* 有效 PTE，但 PROT_NONE */

    void *p2 = mmap((void*)0x5000000000ULL, 0x1000, PROT_READ|PROT_WRITE,
                    MAP_PRIVATE|MAP_ANONYMOUS|MAP_FIXED, -1, 0);
    if(p2!=MAP_FAILED) *(volatile char*)p2 = 7;

    struct { const char *n; uint64_t a; } P[] = {
        {"U_l1empty(PGD无表)",   0x4000000000ULL},
        {"U_l2empty(PMD空)",     base + 0x4000000ULL},   /* 同一 1GB 区里、不同 2MB */
        {"U_l3empty(PTE空)",     base + 0x2000ULL},      /* 同 2MB 区里、不同 4KB */
        {"U_permdeny(PTE无权限)", base + 0x1000ULL},
        {"U_present(TLB热)",     0x5000000000ULL},
        {"K_8000000000",         0xffffff8000000000ULL},
        {"K_8008080000",         0xffffff8008080000ULL},
        {"K_bfc0000000",         0xffffffbfc0000000ULL},
        {"K_bfd0000000",         0xffffffbfd0000000ULL},
        {"K_c000000000",         0xffffffc000000000ULL},
        {"K_8740000000",         0xffffff8740000000ULL},
        {"K_8736080000",         0xffffff8736080000ULL},
        {"K_b91ae00000",         0xffffffb91ae00000ULL},
        {"K_f340000000",         0xfffffff340000000ULL},
        {"K_f480000000",         0xfffffff480000000ULL},
    };
    int N=sizeof(P)/sizeof(P[0]);
    int best[32]; long sum[32];
    for(int i=0;i<N;i++){ best[i]=1<<30; sum[i]=0; }
    for(int rr=0; rr<rounds; rr++){
        for(int i=0;i<N;i++){
            int t1=batch(P[i].a), t2=batch(P[i].a);
            int t = t1<t2?t1:t2;
            if(t<best[i]) best[i]=t;
            sum[i]+=t;
        }
    }
    printf("%-22s %-18s %5s %8s\n","name","addr","min","avg");
    for(int i=0;i<N;i++) printf("%-22s %016llx %5d %8.1f\n", P[i].n, (unsigned long long)P[i].a, best[i], (double)sum[i]/rounds);
    return 0;
}
