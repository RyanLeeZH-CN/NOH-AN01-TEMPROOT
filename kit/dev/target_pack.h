/* target_pack.h — NOH-AN00 / NOH-AN01 · Kirin 9000 · Linux 4.14.116 目标参数包
 *
 * 内核: 4.14.116 (android@localhost) (clang 9.0.3) #1 SMP PREEMPT Mon Nov 8 21:19:59 CST 2021
 * 设备: NOH-AN00 / NOH-AN01, EMUI 11.0.0.192, Android 10 (SDK 29)
 * 校验: /proc/config.gz sha256 = 005f32812e59a6f34fa1ab516d061926c74ff13d879a5f27c0369632e7031f2c
 *
 * 所有 *_OFF 都是相对 _text 的偏移（link _text = 0xffffff8008080000）。
 * 由 BOOT/kernel 的 kallsyms（186456 符号）还原 + 反汇编核对；结构偏移均注明证据。
 */
#ifndef NOH_AN01_414116_TARGET_PACK_H
#define NOH_AN01_414116_TARGET_PACK_H

/* ===== 基础 ===== */
#define KIMAGE_LINK_TEXT      0xffffff8008080000ULL   /* _head == _text（KIMAGE 区，不是线性映射） */
#define KIMAGE_VADDR           0xffffff8008000000ULL   /* _text - text_offset */
/* 更正（反汇编 __swiotlb_map_page / smp_spin_table_cpu_prepare）：
 * __va(phys) = (phys - memstart_addr) | 0xffffffc000000000
 * 线性映射窗口为 [0xffffffc000000000, 0xffffffffffffffff) = 256GB。
 * 注意 memstart_addr 每次开机被 memstart_offset_seed 负向随机化（本 boot 约 -114GB）。 */
#define PAGE_OFFSET           0xffffffc000000000ULL   /* VA_BITS=39 linear map base */
#define KASLR_ALIGN           0x200000ULL             /* 2MB */
#define KASLR_TOP             0xffffffc000000000ULL   /* PAGE_END */
#define IMAGE_SIZE            0x34d8000ULL
/* 镜像物理地址：phys = image_va - kimage_voffset (0x1e100c8)；线性别名按上面 __va。 */
#define MEMSTART_ADDR_OFF     0x01e100b0ULL
#define KIMAGE_VOFFSET_OFF    0x01e100c8ULL
#define MEMSTART_OFFSET_SEED_OFF 0x0297c3bcULL

/* ===== ashmem ===== */
#define ASHMEM_MISC_OFF       0x02e65968ULL   /* miscdevice; +0x00 = 0x000000ff (MISC_DYNAMIC_MINOR) */
#define ASHMEM_MISC_FOPS_OFF  0x02e65978ULL   /* ASHMEM_MISC_OFF + 0x10 */
#define ASHMEM_FOPS_OFF       0x01f4ad68ULL   /* struct file_operations */

/* CFI thunk（符号表里不带 .cfi 后缀的那个地址）；函数体是 .cfi 地址 */
#define ASHMEM_OPEN_THUNK      0x01ddee48ULL  /* body 0x010ae83c (strscpy "dev/ashmem/") */
#define ASHMEM_RELEASE_THUNK   0x01ddee4cULL  /* body 0x010ae8d0 */
#define ASHMEM_IOCTL_THUNK     0x01dd20f4ULL  /* body 0x010adba4 */
#define ASHMEM_MMAP_THUNK      0x01dd2334ULL  /* body 0x010ae654 */
#define ASHMEM_LLSEEK_THUNK    0x01dcf754ULL  /* body 0x010ad89c */
#define ASHMEM_READ_ITER_THUNK 0x01dd1f14ULL  /* body 0x010ada28 */
/* 本内核 ashmem 没有 show_fdinfo（符号表不存在） */

/* CFI 调用点范围校验（__vfs_read / vfs_llseek 反汇编实测） */
#define CFI_READ_RANGE_LO      0x01ddd2a0ULL
#define CFI_READ_RANGE_WORDS   0x000000dcULL   /* cmp x9,#0xdc ; b.hs -> CFI fail */
#define CFI_LLSEEK_RANGE_LO    0x01dcf6dcULL
#define CFI_LLSEEK_RANGE_WORDS 0x00000024ULL

/* ===== configfs (fake fops 用) ===== */
#define CONFIGFS_READ_FILE_THUNK       0x01ddd384ULL  /* body 0x004b0bf4 */
#define CONFIGFS_READ_BIN_FILE_THUNK   0x01ddd388ULL  /* body 0x004b1440 */
#define CONFIGFS_WRITE_BIN_FILE_THUNK  0x01dde4e8ULL  /* body 0x004b17a4 */
#define NOOP_LLSEEK_THUNK              0x01dcf6f0ULL  /* body 0x003c1334 */
#define SIMPLE_READ_FROM_BUFFER_THUNK  0x01db2f9cULL
#define GENERIC_FILE_SPLICE_READ_THUNK 0x01dd23d4ULL

/* struct configfs_buffer（configfs_read_file / configfs_write_bin_file 反汇编） */
#define CFG_PAGE_OFF           0x10
#define CFG_MUTEX_OFF          0x20
#define CFG_NEEDS_READ_FILL    0x60
#define CFG_WRITE_IN_PROGRESS  0x64
#define CFG_READ_IN_PROGRESS   0x65
#define CFG_BIN_BUFFER         0x68
#define CFG_BIN_BUFFER_SIZE    0x70
#define CFG_CB_MAX_SIZE        0x74

/* ===== 数据对象 ===== */
#define INIT_TASK_OFF          0x02d2b580ULL
#define INIT_CRED_OFF          0x02d3cd48ULL
#define INIT_USER_NS_OFF       0x02d3b050ULL
#define INIT_NSPROXY_OFF       0x02d3cb80ULL
#define INIT_PID_NS_OFF        0x02d3bf38ULL
#define INIT_MM_OFF            0x02d66cd8ULL
#define INIT_UTS_NS_OFF        0x02d2b360ULL
#define CRED_JAR_OFF           0x02fd4958ULL
#define ROOT_TASK_GROUP_OFF    0x02fd6a40ULL
#define TASK_STRUCT_CACHEP_OFF 0x02fd3a58ULL
#define MM_CACHEP_OFF          0x02fd3a50ULL
#define KPTR_RESTRICT_OFF      0x02d2aaf8ULL
#define DMESG_RESTRICT_OFF     0x02d48600ULL
#define PERF_PARANOID_OFF      0x02d1a5f4ULL
#define CORE_PATTERN_OFF       0x02d74770ULL
#define PANIC_ON_WARN_OFF      0x02d19ef0ULL
#define RANDOMIZE_VA_SPACE_OFF 0x02d1a6d8ULL
#define PER_CPU_OFFSET_OFF     0x02d1a690ULL
#define CPU_POSSIBLE_MASK_OFF  0x02d19ef8ULL   /* __cpu_possible_mask */
#define CPU_ONLINE_MASK_OFF    0x02d19f08ULL
#define MEM_SECTION_OFF        0x030e68c0ULL
#define MAX_PFN_OFF            0x030e4df0ULL
#define LOGGERS_OFF            0x02d1f618ULL
#define SYSCTL_BOOTID_OFF      0x031346e4ULL
#define PANIC_ON_WARN_SYM      0x02d19ef0ULL
#define SYSCALL_TABLE_OFF      0x01e22000ULL
#define CHECK_OBJECT_SIZE_OFF  0x01db2a34ULL

/* ===== SELinux (4.14 用全局变量，没有 selinux_state) ===== */
#define POLICYDB_OFF           0x03105d80ULL
#define AVC_CACHE_OFF          0x030fd0b8ULL
#define SS_INITIALIZED_OFF     0x02d000a0ULL
#define SELINUX_STATUS_PAGE    0x03105fe0ULL
#define SELINUX_ENABLED_OFF    0x01e11240ULL
#define SEL_READ_ENFORCE_OFF   0x01ddd3e4ULL  /* body 0x00727560 */
/* 注意: CONFIG_HISI_SELINUX_PROT=y (8MB 受保护 policydb) + DEVELOP=n */

/* ===== HKIP (EL2 完整性保护，4.14 也在) ===== */
#define HKIP_HVC_THUNK         0x01df1480ULL  /* hkip_hvc == hvc2 == hvc3 == hvc4 同址 */
#define HKIP_HVC_DISPATCH_OFF  0x01dc5e10ULL
#define HKIP_UPDATE_XID_ROOT   0x01dc5e20ULL
#define ROOT_SCAN_PAUSE_OFF    0x01db60f0ULL

/* ===== rtmutex / futex ===== */
#define REMOVE_WAITER_OFF              0x001acf90ULL
#define RT_MUTEX_ADJUST_PRIO_CHAIN_OFF 0x001ad2f8ULL
#define TASK_BLOCKS_ON_RT_MUTEX_OFF    0x001acb48ULL
#define TRY_TO_TAKE_RT_MUTEX_OFF       0x001ac8c8ULL
#define MARK_WAKEUP_NEXT_WAITER_OFF    0x001ac678ULL
#define FUTEX_LOCK_PI_OFF              0x00212c24ULL
#define FUTEX_REQUEUE_OFF              0x00211634ULL
#define DO_FUTEX_OFF                   0x01db0e54ULL
#define HASH_FUTEX_OFF                 0x0020d7fcULL
#define FUTEX_HASH_BUCKETS             2048       /* futex_init: roundup_pow_of_two(256*nr_possible_cpus); 8 CPU -> 2048 */

/* ===== 结构偏移 ===== */
/* struct rt_mutex（DEBUG_SPINLOCK 把 raw_spinlock_t 撑到 0x18） */
#define RTM_WAIT_LOCK_OFF      0x00   /* raw_spinlock_t, size 0x18 */
#define RTM_WAITERS_OFF        0x18   /* rb_root.rb_node */
#define RTM_OWNER_OFF          0x20
#define SPINLOCK_MAGIC         0xdead4eadU
/* struct rt_mutex_waiter (size 0x50, 无 wake_state / ww_ctx) */
#define WTR_TREE_ENTRY_OFF     0x00
#define WTR_PI_TREE_ENTRY_OFF  0x18
#define WTR_TASK_OFF           0x30
#define WTR_LOCK_OFF           0x38
#define WTR_PRIO_OFF           0x40
#define WTR_DEADLINE_OFF       0x48
#define WTR_SIZE               0x50

/* struct task_struct */
#define TS_STATE_OFF           0x018   /* try_to_wake_up ldr x8,[x22,#0x18] */
#define TS_PRIO_OFF            0x130
#define TS_DEADLINE_SRC_OFF    0x580   /* waiter->deadline = task+0x580 */
#define TS_NR_CPUS_ALLOWED_OFF 0x644
#define TS_CPUS_PTR_OFF        0x648
#define TS_TASKS_OFF           0x6b0   /* show_state_filter */
#define TS_ON_RQ_BYTE          0x76c   /* 疑似 on_rq 位域字节（待核） */
#define TS_ON_RQ_BYTE2         0x770
#define TS_PID_OFF             0x7b0
#define TS_REAL_CRED_OFF       0x970
#define TS_CRED_OFF            0x978
#define TS_COMM_OFF            0x980   /* init_task+0x980 == "swapper" */
#define TS_PI_LOCK_OFF         0xa60
#define TS_PI_WAITERS_OFF      0xa80   /* rb_node */
#define TS_PI_LEFTMOST_OFF     0xa88
#define TS_PI_TOP_TASK_OFF     0xa90   /* 推断值，待反汇编确认 */
#define TS_PI_BLOCKED_ON_OFF   0xa98

/* struct cred (DEBUG_CREDENTIALS=n) */
#define CRED_USAGE     0x00
#define CRED_UID       0x04
#define CRED_CAP_INH   0x28
#define CRED_CAP_PERM  0x30
#define CRED_CAP_EFF   0x38
#define CRED_CAP_BSET  0x40
#define CRED_CAP_AMB   0x48
#define CRED_SECURITY  0x78
#define CRED_USER_NS   0x88
#define CRED_SIZE      0xc0   /* /proc/slabinfo: cred_jar objsize=192 */

/* struct file */
#define FILE_FOP_OFF           0x28
#define FILE_PRIVATE_DATA_OFF  0x118
#define FILE_F_FLAGS_OFF       0x58
#define FILE_F_MODE_OFF        0x5c

/* struct file_operations (4.14) */
#define FOPS_OWNER      0x00
#define FOPS_LLSEEK     0x08
#define FOPS_READ       0x10
#define FOPS_WRITE      0x18
#define FOPS_READ_ITER  0x20
#define FOPS_WRITE_ITER 0x28
#define FOPS_POLL       0x40
#define FOPS_IOCTL      0x48
#define FOPS_COMPAT     0x50
#define FOPS_MMAP       0x58
#define FOPS_OPEN       0x68
#define FOPS_FLUSH      0x70
#define FOPS_RELEASE    0x78
#define FOPS_SPLICE_READ 0xc0
#define FOPS_SHOW_FDINFO 0xd8
#define FOPS_SIZE       0x100

/* ===== 运行时实测（/proc/slabinfo，2026-12 真机） ===== */
#define MM_STRUCT_SZ     0x3c0   /* 960, objperslab 34, pagesperslab 8 -> order 3 */
#define MM_SLAB_ORDER    3
#define MM_CPU_PARTIAL   (-1)    /* 待定: 4.14 slub 规则对 960B 给 26，JER 表用 13；上机读 mm_cachep->cpu_partial 确认 */
#define TASK_STRUCT_SZ   0x1080  /* 4224 */
#define CRED_JAR_SZ      0xc0    /* 192 */

/* ===== tracepoint（符号在，但 id 需运行时取；本机 perf_event_paranoid=3，拿不到） ===== */
#define TRACEPOINT_MM_PAGE_ALLOC 0x02f65440ULL
#define TRACEPOINT_MM_PAGE_FREE  0x02f653c8ULL

/* ===== 其它有用符号 ===== */
#define TRY_TO_WAKE_UP_OFF   0x001414ccULL
#define SCHEDULE_OFF         0x01df96d8ULL
#define COMMIT_CREDS_BODY    0x0012bb94ULL
#define PREPARE_CREDS_THUNK  0x01db0098ULL
#define COPY_PROCESS_OFF     0x000eb08cULL
#define KASLR_EARLY_INIT     0x027e9154ULL
#define LINUX_BANNER_OFF     0x01e216b1ULL
#define ETEXT_OFF            0x01e10000ULL
#define START_RODATA_OFF     0x01e14000ULL
#define END_RODATA_OFF       0x027cf000ULL

#endif
