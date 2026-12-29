// noh_an01_probe.c - NOH-AN00 / NOH-AN01 (4.14.116) 只读体检程序
// 只做读取与查询，不修改系统、不提权、不触发任何内核漏洞。
// 输出写入 /data/local/tmp/noh_an01_probe_report.txt 并打印到屏幕。
#define _GNU_SOURCE
#include <stdio.h>
#include <stdarg.h>
#include <stdint.h>
#include <stdlib.h>
#include <string.h>
#include <errno.h>
#include <fcntl.h>
#include <unistd.h>
#include <sys/ioctl.h>
#include <sys/syscall.h>
#include <sys/utsname.h>
#include <sys/stat.h>
#include <linux/futex.h>
#include <linux/perf_event.h>
#include <time.h>

static FILE *R;                 // 报告文件
static int g_pass = 0, g_fail = 0, g_warn = 0;

static void out(const char *fmt, ...) {
    va_list ap;
    char buf[2048];
    va_start(ap, fmt);
    vsnprintf(buf, sizeof buf, fmt, ap);
    va_end(ap);
    fputs(buf, R); fputs(buf, stdout);
}
#define PASS(fmt, ...) do { g_pass++; out("[PASS] " fmt "\n", ##__VA_ARGS__); } while (0)
#define FAIL(fmt, ...) do { g_fail++; out("[FAIL] " fmt "\n", ##__VA_ARGS__); } while (0)
#define WARN(fmt, ...) do { g_warn++; out("[WARN] " fmt "\n", ##__VA_ARGS__); } while (0)
#define INFO(fmt, ...) do { out("[info] " fmt "\n", ##__VA_ARGS__); } while (0)

/* ---------------- tiny SHA-256 ---------------- */
typedef struct { uint32_t h[8]; uint64_t len; uint8_t b[64]; size_t n; } sha256_ctx;
static uint32_t ror32(uint32_t x, int n){ return (x>>n)|(x<<(32-n)); }
static const uint32_t K256[64] = {
0x428a2f98,0x71374491,0xb5c0fbcf,0xe9b5dba5,0x3956c25b,0x59f111f1,0x923f82a4,0xab1c5ed5,
0xd807aa98,0x12835b01,0x243185be,0x550c7dc3,0x72be5d74,0x80deb1fe,0x9bdc06a7,0xc19bf174,
0xe49b69c1,0xefbe4786,0x0fc19dc6,0x240ca1cc,0x2de92c6f,0x4a7484aa,0x5cb0a9dc,0x76f988da,
0x983e5152,0xa831c66d,0xb00327c8,0xbf597fc7,0xc6e00bf3,0xd5a79147,0x06ca6351,0x14292967,
0x27b70a85,0x2e1b2138,0x4d2c6dfc,0x53380d13,0x650a7354,0x766a0abb,0x81c2c92e,0x92722c85,
0xa2bfe8a1,0xa81a664b,0xc24b8b70,0xc76c51a3,0xd192e819,0xd6990624,0xf40e3585,0x106aa070,
0x19a4c116,0x1e376c08,0x2748774c,0x34b0bcb5,0x391c0cb3,0x4ed8aa4a,0x5b9cca4f,0x682e6ff3,
0x748f82ee,0x78a5636f,0x84c87814,0x8cc70208,0x90befffa,0xa4506ceb,0xbef9a3f7,0xc67178f2};
static void sha256_block(sha256_ctx *c, const uint8_t *p){
    uint32_t w[64], a,b,cc,d,e,f,g,h;
    for(int i=0;i<16;i++) w[i]=(p[4*i]<<24)|(p[4*i+1]<<16)|(p[4*i+2]<<8)|p[4*i+3];
    for(int i=16;i<64;i++){ uint32_t s0=ror32(w[i-15],7)^ror32(w[i-15],18)^(w[i-15]>>3);
        uint32_t s1=ror32(w[i-2],17)^ror32(w[i-2],19)^(w[i-2]>>10);
        w[i]=w[i-16]+s0+w[i-7]+s1; }
    a=c->h[0];b=c->h[1];cc=c->h[2];d=c->h[3];e=c->h[4];f=c->h[5];g=c->h[6];h=c->h[7];
    for(int i=0;i<64;i++){
        uint32_t S1=ror32(e,6)^ror32(e,11)^ror32(e,25), ch=(e&f)^((~e)&g);
        uint32_t t1=h+S1+ch+K256[i]+w[i];
        uint32_t S0=ror32(a,2)^ror32(a,13)^ror32(a,22), mj=(a&b)^(a&cc)^(b&cc);
        uint32_t t2=S0+mj;
        h=g;g=f;f=e;e=d+t1;d=cc;cc=b;b=a;a=t1+t2;
    }
    c->h[0]+=a;c->h[1]+=b;c->h[2]+=cc;c->h[3]+=d;c->h[4]+=e;c->h[5]+=f;c->h[6]+=g;c->h[7]+=h;
}
static void sha256_init(sha256_ctx *c){
    c->h[0]=0x6a09e667;c->h[1]=0xbb67ae85;c->h[2]=0x3c6ef372;c->h[3]=0xa54ff53a;
    c->h[4]=0x510e527f;c->h[5]=0x9b05688c;c->h[6]=0x1f83d9ab;c->h[7]=0x5be0cd19;
    c->len=0;c->n=0;
}
static void sha256_update(sha256_ctx *c, const void *data, size_t l){
    const uint8_t *p=data; c->len+=l;
    while(l){ size_t k=64-c->n; if(k>l)k=l; memcpy(c->b+c->n,p,k); c->n+=k; p+=k; l-=k;
        if(c->n==64){ sha256_block(c,c->b); c->n=0; } }
}
static void sha256_final(sha256_ctx *c, uint8_t out32[32]){
    uint64_t bits=c->len*8; uint8_t pad=0x80; sha256_update(c,&pad,1);
    uint8_t z=0; while(c->n!=56) sha256_update(c,&z,1);
    uint8_t L[8]; for(int i=0;i<8;i++) L[i]=(uint8_t)(bits>>(56-8*i));
    sha256_update(c,L,8);
    for(int i=0;i<8;i++){ out32[4*i]=c->h[i]>>24; out32[4*i+1]=c->h[i]>>16;
        out32[4*i+2]=c->h[i]>>8; out32[4*i+3]=c->h[i]; }
}
static int sha256_file(const char *path, char hex[65], long *size_out){
    int fd=open(path,O_RDONLY); if(fd<0) return -errno;
    sha256_ctx c; sha256_init(&c); uint8_t buf[65536]; ssize_t n; long tot=0;
    while((n=read(fd,buf,sizeof buf))>0){ sha256_update(&c,buf,n); tot+=n; }
    close(fd); uint8_t d[32]; sha256_final(&c,d);
    for(int i=0;i<32;i++) sprintf(hex+2*i,"%02x",d[i]); hex[64]=0;
    if(size_out)*size_out=tot; return 0;
}

/* ---------------- helpers ---------------- */
static int read_file(const char *p, char *buf, size_t n){
    int fd=open(p,O_RDONLY); if(fd<0) return -errno;
    ssize_t r=read(fd,buf,n-1); int e=errno; close(fd);
    if(r<0) return -e; buf[r]=0; return (int)r;
}
static void try_read_small(const char *p, const char *tag){
    char b[512]; int r=read_file(p,b,sizeof b);
    if(r<0) INFO("%-42s : 打不开 (%s, errno=%d)", p, strerror(-r), -r);
    else {
        for(int i=0;i<r;i++) if(b[i]=='\n'||b[i]=='\r') b[i]=' ';
        b[r<500?r:500]=0;
        INFO("%-42s : %s", p, b);
    }
}
static long perf_open_test(uint32_t type, uint64_t config, int *err_out, int exclude_kernel){
    struct perf_event_attr pe; memset(&pe,0,sizeof pe);
    pe.type=type; pe.size=sizeof pe; pe.config=config;
    pe.disabled=1; pe.exclude_kernel=exclude_kernel; pe.exclude_hv=1;
    int fd=syscall(__NR_perf_event_open,&pe,0,-1,-1,0);
    int e=errno;
    if(fd>=0){ close(fd); *err_out=0; return 1; }
    *err_out=e; return 0;
}

int main(int argc, char **argv){
    const char *rp = (argc>1)? argv[1] : "/data/local/tmp/noh_an01_probe_report.txt";
    R = fopen(rp, "w");
    if(!R) R = stdout;
    out("================ NOH-AN00 / NOH-AN01 4.14.116 体检报告 ================\n");
    time_t t=time(NULL); out("生成时间: %s", ctime(&t));

    /* 1. 身份门禁 */
    out("\n--- 1. 设备/内核身份 ---\n");
    char ver[1024]; int r=read_file("/proc/version",ver,sizeof ver);
    if(r<0){ FAIL("读不到 /proc/version: %s", strerror(-r)); }
    else{
        ver[strcspn(ver,"\n")]=0;
        out("  /proc/version = %s\n", ver);
        int ok1 = strstr(ver,"4.14.116")!=NULL;
        int ok2 = strstr(ver,"Mon Nov 8 21:19:59 CST 2021")!=NULL;
        if(ok1&&ok2) PASS("内核版本与构建时间匹配目标 (4.14.116 / Mon Nov 8 21:19:59 CST 2021)");
        else FAIL("内核不是本方案对应的目标版本 (4.14.116 4.14.116?=%d date?=%d)",ok1,ok2);
    }
    struct utsname u; if(uname(&u)==0) out("  uname -r = %s / machine = %s\n", u.release, u.machine);
    {
        char cd[64]=""; if(read_file("/proc/self/attr/current",cd,sizeof cd)>0){
            cd[strcspn(cd,"\n")]=0; INFO("SELinux 域 = %s", cd); }
        char e[16]=""; if(read_file("/sys/fs/selinux/enforce",e,sizeof e)>0)
            INFO("SELinux enforce 标志 = %c", e[0]);
    }
    INFO("uid=%d euid=%d gid=%d", getuid(), geteuid(), getgid());

    /* 2. perf_event_open 权限 —— KernelSnitch 能否工作的关键 */
    out("\n--- 2. perf_event_open 权限 (KernelSnitch 前置) ---\n");
    {
        char pp[32]="?"; read_file("/proc/sys/kernel/perf_event_paranoid",pp,sizeof pp);
        pp[strcspn(pp,"\n")]=0;
        INFO("perf_event_paranoid = %s (3 = 非特权进程完全禁止)", pp);
        int e; long ok;
        ok=perf_open_test(PERF_TYPE_SOFTWARE,PERF_COUNT_SW_CPU_CLOCK,&e,1);
        if(ok) PASS("perf software(CPU_CLOCK, exclude_kernel) 可以打开");
        else FAIL("perf software(CPU_CLOCK) 打不开: %s (errno=%d)", strerror(e), e);
        ok=perf_open_test(PERF_TYPE_SOFTWARE,PERF_COUNT_SW_PAGE_FAULTS,&e,1);
        if(ok) PASS("perf software(PAGE_FAULTS) 可以打开");
        else INFO("perf software(PAGE_FAULTS): %s (errno=%d)", strerror(e), e);
        ok=perf_open_test(PERF_TYPE_TRACEPOINT,1,&e,0);
        if(ok) PASS("perf tracepoint 可以打开 -> KernelSnitch 路线可行");
        else INFO("perf tracepoint(type=2,cfg=1) 试探: %s (errno=%d; EACCES=权限被拒, EINVAL=id 不对但权限通过)",
                  strerror(e), e);
        ok=perf_open_test(PERF_TYPE_HARDWARE,PERF_COUNT_HW_CPU_CYCLES,&e,1);
        if(ok) INFO("perf hardware(CPU_CYCLES, exclude_kernel) 可以打开");
        else INFO("perf hardware: %s (errno=%d)", strerror(e), e);
    }

    /* 3. tracefs */
    out("\n--- 3. tracefs / ftrace ---\n");
    {
        char b[256]; int rr=read_file("/sys/kernel/debug/tracing/events/kmem/mm_page_alloc/id",b,sizeof b);
        if(rr>0){ b[strcspn(b,"\n")]=0; PASS("可以读 mm_page_alloc 的 tracepoint id = %s", b); }
        else INFO("events/kmem/mm_page_alloc/id : %s (errno=%d)", strerror(-rr), -rr);
        rr=read_file("/sys/kernel/debug/tracing/events/kmem/mm_page_free/id",b,sizeof b);
        if(rr>0){ b[strcspn(b,"\n")]=0; PASS("可以读 mm_page_free 的 tracepoint id = %s", b); }
        else INFO("events/kmem/mm_page_free/id : %s (errno=%d)", strerror(-rr), -rr);
        int fd=open("/sys/kernel/debug/tracing/trace_marker",O_WRONLY);
        if(fd>=0){ close(fd); INFO("trace_marker 可写"); } else INFO("trace_marker 不可写: %s", strerror(errno));
        rr=read_file("/sys/kernel/debug/tracing/trace",b,sizeof b-1);
        if(rr>0){ b[rr<200?rr:200]=0; INFO("trace 可读, 头部: %.120s", b); }
        else INFO("trace 不可读: %s", strerror(-rr));
    }

    /* 4. slabinfo -> 内核结构尺寸 */
    out("\n--- 4. /proc/slabinfo (结构尺寸/几何参数) ---\n");
    {
        int fd=open("/proc/slabinfo",O_RDONLY);
        if(fd<0) FAIL("打不开 /proc/slabinfo: %s (后面几项几何参数只能换别的办法测)", strerror(errno));
        else{
            FILE *f=fdopen(fd,"r"); char line[512];
            const char *want[]={"mm_struct","cred_jar","task_struct","kmalloc-1k","kmalloc-2k","kmalloc-4k",NULL};
            while(fgets(line,sizeof line,f)){
                for(int i=0;want[i];i++){
                    size_t l=strlen(want[i]);
                    if(!strncmp(line,want[i],l) && (line[l]==' '||line[l]=='\t')){
                        out("  slab: %s", line);
                        if(!strcmp(want[i],"mm_struct")){
                            unsigned a,n,sz,ops,pps;
                            if(sscanf(line+l,"%u %u %u %u %u",&a,&n,&sz,&ops,&pps)==5){
                                out("  >>> MM_STRUCT_SZ = %u (0x%x), order = %u (pages/slab=%u) <<<\n", sz, sz, pps? (pps==8?3:pps==4?2:pps==2?1:0):0, pps);
                            }
                        }
                        break;
                    }
                }
            }
            fclose(f);
        }
    }

    /* 5. 内核符号/地址可见性（KASLR 泄漏面） */
    out("\n--- 5. 内核地址泄漏面 ---\n");
    {
        char b[256]; int rr;
        rr=read_file("/proc/kallsyms",b,sizeof b);
        if(rr<0) INFO("/proc/kallsyms: %s (errno=%d)", strerror(-rr), -rr);
        else{
            int cnt=0; for(int i=0;i<rr;i++) if(b[i]=='\n') cnt++;
            char *nl=strchr(b,'\n'); if(nl)*nl=0;
            if(strncmp(b,"0000000000000000",16)==0) WARN("/proc/kallsyms 可读但地址被抹零: %s", b);
            else PASS("/proc/kallsyms 可读且带真实地址: %s", b);
        }
        rr=read_file("/proc/iomem",b,sizeof b);
        if(rr<0) INFO("/proc/iomem: %s", strerror(-rr)); else INFO("/proc/iomem 可读");
        rr=read_file("/proc/modules",b,sizeof b);
        if(rr<0) INFO("/proc/modules: %s", strerror(-rr));
        else{ char *nl=strchr(b,'\n'); if(nl)*nl=0; INFO("/proc/modules: %s", b); }
        rr=read_file("/proc/sys/kernel/kptr_restrict",b,sizeof b);
        if(rr<0) INFO("/proc/sys/kernel/kptr_restrict: %s (errno=%d)", strerror(-rr), -rr);
        rr=read_file("/proc/sys/kernel/dmesg_restrict",b,sizeof b);
        if(rr<0) INFO("/proc/sys/kernel/dmesg_restrict: %s (errno=%d)", strerror(-rr), -rr);
        try_read_small("/proc/self/stat","");
        try_read_small("/proc/self/wchan","");
        rr=read_file("/proc/self/stack",b,sizeof b);
        INFO("/proc/self/stack: %s", rr<0?strerror(-rr):"可读");
    }

    /* 6. /proc/config.gz 指纹 */
    out("\n--- 6. /proc/config.gz 指纹 ---\n");
    {
        char hex[65]; long sz=0; int rr=sha256_file("/proc/config.gz",hex,&sz);
        if(rr<0) FAIL("读不到 /proc/config.gz: %s", strerror(-rr));
        else{
            INFO("size=%ld sha256=%s", sz, hex);
            if(!strcmp(hex,"005f32812e59a6f34fa1ab516d061926c74ff13d879a5f27c0369632e7031f2c"))
                PASS("config.gz 指纹与本方案内置的目标一致");
            else WARN("config.gz 指纹与内置值不同（换过 ROM/版本？把本行发回核对）");
        }
    }

    /* 7. ashmem 可用性（劫持目标） */
    out("\n--- 7. /dev/ashmem ---\n");
    {
        int fd=open("/dev/ashmem",O_RDWR);
        if(fd<0){ FAIL("打不开 /dev/ashmem: %s", strerror(errno)); }
        else{
            char name[256]; memset(name,0,sizeof name);
            int rc=ioctl(fd,_IOR(0x77,2,char[256]),name); /* ASHMEM_GET_NAME */
            INFO("ASHMEM_GET_NAME rc=%d name='%.32s'", rc, name);
            int sz=ioctl(fd,_IO(0x77,4),0); /* ASHMEM_GET_SIZE */
            INFO("ASHMEM_GET_SIZE rc=%d", sz);
            close(fd);
            PASS("/dev/ashmem 可打开（fops 劫持目标在位）");
        }
    }

    /* 8. 系统内存 / CPU */
    out("\n--- 8. 资源 ---\n");
    {
        char b[4096]; int rr=read_file("/proc/meminfo",b,sizeof b-1);
        if(rr>0){ char *p=strstr(b,"MemTotal"); if(p){ char *e=strchr(p,'\n'); if(e)*e=0; INFO("%s",p);} }
        INFO("CPU 数 = %ld", sysconf(_SC_NPROCESSORS_ONLN));
        INFO("页大小 = %ld", sysconf(_SC_PAGESIZE));
    }

    /* 8b. 内存水位 / 审计替代通道 */
    out("\n--- 8b. 内存水位与审计替代通道 ---\n");
    {
        char b[4096]; int rr;
        rr=read_file("/proc/buddyinfo",b,sizeof b-1);
        if(rr>0){ b[rr]=0; char *nl=strchr(b,'\n'); if(nl)*nl=0; INFO("/proc/buddyinfo: %.200s", b); }
        else INFO("/proc/buddyinfo: %s", strerror(-rr));
        rr=read_file("/proc/pagetypeinfo",b,sizeof b-1);
        if(rr>0){ b[rr]=0; char *nl=strchr(b,'\n'); if(nl)*nl=0; INFO("/proc/pagetypeinfo: 可读, 首行 %.120s", b); }
        else INFO("/proc/pagetypeinfo: %s", strerror(-rr));
        rr=read_file("/proc/vmstat",b,sizeof b-1);
        if(rr>0){
            b[rr]=0; int shown=0;
            const char *keys[]={"nr_free_pages","nr_slab_reclaimable","pgalloc_","pgfree","pgsteal_","compact_",NULL};
            char *save=NULL, *tok=strtok_r(b,"\n",&save);
            while(tok && shown<6){ for(int i=0;keys[i];i++) if(!strncmp(tok,keys[i],strlen(keys[i]))){ INFO("vmstat: %s",tok); shown++; break; } tok=strtok_r(NULL,"\n",&save); }
        } else INFO("/proc/vmstat: %s", strerror(-rr));
        rr=read_file("/proc/zoneinfo",b,sizeof b-1);
        INFO("/proc/zoneinfo: %s", rr<0?strerror(-rr):"可读");
        int fd=open("/sys/kernel/debug/tracing/events/enable",O_WRONLY);
        if(fd>=0){ close(fd); INFO("tracefs events/enable 可写"); }
        else INFO("tracefs events/enable 不可写: %s (errno=%d)", strerror(errno), errno);
    }

    /* 9. futex PI 基本可用性 */
    out("\n--- 9. futex PI 冒烟测试 ---\n");
    {
        uint32_t w=0;
        long rc=syscall(__NR_futex,&w,FUTEX_LOCK_PI,0,NULL,NULL,0);
        if(rc==0){ syscall(__NR_futex,&w,FUTEX_UNLOCK_PI,0,NULL,NULL,0); PASS("FUTEX_LOCK_PI/UNLOCK_PI 正常"); }
        else FAIL("FUTEX_LOCK_PI 失败: %s (errno=%d)", strerror(errno), errno);
    }

    out("\n================ 汇总: PASS=%d  FAIL=%d  WARN=%d ================\n",g_pass,g_fail,g_warn);
    out("报告文件: %s\n", rp);
    if(R!=stdout) fclose(R);
    return 0;
}
