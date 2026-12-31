# 目标内核技术参数（NOH-AN00 / NOH-AN01 · Linux 4.14.116）

本文档汇总华为 Mate 40 Pro（`NOH-AN00` / `NOH-AN01`，`EMUI 11.0.0.192` / Android 10 / Linux `4.14.116`）经反汇编与实机核验的符号偏移、核心数据结构布局、编译配置及虚拟地址空间参数。

仓库内同步提供以下机器可读数据文件：
- `kit/dev/noh_an01_4.14.116_kallsyms.txt`：由内核镜像完整还原的符号表（共 186,456 条记录，格式为 `TYPE OFFSET NAME`，偏移量均相对于 `_text`）
- `kit/dev/noh_an01_4.14.116_target.conf`：关键符号偏移配置表
- `kit/dev/target_pack.h`：供 `stage5.c`、`stage2_ks.c` 等程序直接引用的 C 宏参数头文件

> `system` 分区设备映射（`sdd75` / `dm-0` / `dm-5`）、`dm-verity` / FEC 偏移与 EROFS 块布局参数详见 [`PERMROOT.md`](PERMROOT.md) §2–§3。

---

## 1. 设备与固件基线

| 项目 | 参数值 |
|---|---|
| 设备型号 | `NOH-AN00` / `NOH-AN01`（Mate 40 Pro，同内核镜像通用，`ro.product.model` / `ro.product.name`） |
| 系统版本 | `NOH-AN00` / `NOH-AN01` `11.0.0.192(C00E171R11P1)`（EMUI 11 / Android 10, API 29，安全补丁级别 `2020-11-01`） |
| 内核构建信息 | `Linux version 4.14.116 (android@localhost) (clang 9.0.3) #1 SMP PREEMPT Mon Nov 8 21:19:59 CST 2021` |
| `/proc/config.gz` 校验 | SHA-256 `005f32812e59a6f34fa1ab516d061926c74ff13d879a5f27c0369632e7031f2c`（40,425 B） |
| 内核镜像规格 | 解压后 `Image` 大小 50,130,956 B，`text_offset=0x80000`，`image_size=0x34d8000`，`VA_BITS=39` |
| 默认 Shell 上下文 | `uid=2000(shell)`，SELinux 域 `u:r:shell:s0`（Enforcing），`perf_event_paranoid=3` |
| 硬件与内存配置 | 8 逻辑核心，`MemTotal` 7,613,880 kB，页大小 4096 B，`THREAD_SIZE=16 KB`（4 页物理连续内核栈） |

---

## 2. 虚拟地址空间布局

| 项目 | 参数与换算关系 |
|---|---|
| 静态链接基址（`_head` / `_text`） | `0xffffff8008080000`（`_stext=+0x1000`，`_etext=+0x1e10000`，`__end_rodata=+0x27cf000`） |
| 内核镜像映射区（`KIMAGE`） | `KIMAGE_VADDR=0xffffff8008000000`（位于独立 `KIMAGE` 虚拟地址区间，不与线性映射区重叠） |
| 线性映射区（`PAGE_OFFSET`） | 起始地址 `0xffffffc000000000`，256 GB 窗口 `[0xffffffc000000000, 0xffffffffffffffff)` |
| KASLR 偏移（`slide`） | 2 MB 对齐，上限 `< 128 GB`（见 `kaslr_early_init` @ `0x27e9154`：`bswap(seed) & 0x1fffe00000` 或 `0x1fc0000000`） |
| 运行时镜像基址 | `image_va = 0xffffff8008080000 + slide` |
| 镜像物理地址换算 | `phys = image_va - kimage_voffset`（`kimage_voffset` 位于 `_text + 0x01e100c8`） |
| 线性映射别名换算 | `(phys - memstart_addr) | 0xffffffc000000000` |
| `memstart_addr`（`_text + 0x01e100b0`） | 每次冷启动按 1 GB 粒度生成随机负偏移（由 `memstart_offset_seed` @ `0x0297c3bc` 决定），与 `slide` 取自不同的随机数位段，二者相互独立 |

---

## 3. 关键内核编译配置

目标内核启用以下安全与内存管理相关选项：
- **编译器与控制流防护**：`CONFIG_CFI_CLANG=y`（强制模式，非 Permissive）、`CONFIG_LTO_CLANG=y`
- **地址空间与内存隔离**：`CONFIG_RANDOMIZE_BASE=y`、`CONFIG_ARM64_PAN=y`、`CONFIG_HARDENED_USERCOPY=y`；未启用 `CONFIG_UNMAP_KERNEL_AT_EL0`（KPTI）与 `CONFIG_VMAP_STACK`
- **分配器与引用计数**：SLUB 分配器，启用 `CONFIG_SLAB_FREELIST_RANDOM=y`（未启用 `CONFIG_SLAB_FREELIST_HARDENED`），`CONFIG_REFCOUNT_FULL=y`
- **锁与异常行为**：`CONFIG_DEBUG_SPINLOCK=y`、`CONFIG_PANIC_ON_OOPS=y`（触发后约 5 秒重启）、`CONFIG_FUTEX_PI=y`、`CONFIG_BASE_SMALL=0`（`futex` 哈希表容量为 `256 × 8 = 2048` 桶）
- **模块与调试限制**：`CONFIG_MODULE_SIG_FORCE=y`（强制 SHA-512 签名校验）、`CONFIG_KPROBES=n`、`CONFIG_KALLSYMS_ALL=y`、`CONFIG_SECURITY_PERF_EVENTS_RESTRICT=y`
- **SELinux 与厂商防护**：`CONFIG_SECURITY_SELINUX_DEVELOP=n`、`CONFIG_HISI_SELINUX_PROT=y`（8 MB 保护区），同时启用 `HKIP_ATKINFO`、`HW_ROOT_SCAN`、`HW_KERNEL_STP` 及 `HISI_SECUREC`

---

## 4. 核心符号偏移表（相对于 `_text`）

> **符号命名说明**：在启用 Clang CFI 的 Linux 4.14 镜像中，不带后缀的符号对应跳转桩（Thunk，即合法的间接调用目标地址），带 `.cfi` 后缀的符号对应实际函数体入口。完整符号列表见 `kit/dev/noh_an01_4.14.116_kallsyms.txt`。

| 符号 | 偏移 | 备注 |
|---|---|---|
| `_head` / `_text` | 0x0 | `_stext=0x1000`，`_etext=0x1e10000` |
| `linux_banner` | 0x01e216b1 | 内容校验锚点 |
| `ashmem_misc` | 0x02e65968 | `.fops` = +0x10 → **0x02e65978** |
| `ashmem_fops` | 0x01f4ad68 | |
| `ashmem_open` / `.cfi` | 0x01ddee48 / 0x010ae83c | |
| `ashmem_release` / `.cfi` | 0x01ddee4c / 0x010ae8d0 | |
| `ashmem_ioctl` / `.cfi` | 0x01dd20f4 / 0x010adba4 | |
| `ashmem_mmap` / `.cfi` | 0x01dd2334 / 0x010ae654 | |
| `ashmem_llseek` / `.cfi` | 0x01dcf754 / 0x010ad89c | |
| `ashmem_read_iter` / `.cfi` | 0x01dd1f14 / 0x010ada28 | |
| `configfs_read_file` / `.cfi` | 0x01ddd384 / 0x004b0bf4 | 读类 thunk 区间 `[0x1ddd2a0, +0xdc)` |
| `configfs_read_bin_file` / `.cfi` | 0x01ddd388 / 0x004b1440 | |
| `configfs_write_bin_file` / `.cfi` | 0x01dde4e8 / 0x004b17a4 | 写类 thunk 区间 `[0x1dde3fc, +0xd0)` |
| `noop_llseek` / `.cfi` | 0x01dcf6f0 / 0x003c1334 | llseek 类 thunk 区间 `[0x1dcf6dc, +0x24*4)` |
| `init_task` | 0x02d2b580 | +0x980 = `"swapper"` |
| `init_cred` | 0x02d3cd48 | usage=4，id 全 0，cap 满 |
| `init_user_ns` | 0x02d3b050 | |
| `init_nsproxy` / `init_pid_ns` / `init_uts_ns` / `init_mm` | 0x02d3cb80 / 0x02d3bf38 / 0x02d2b360 / 0x02d66cd8 | |
| `cred_jar` / `root_task_group` / `task_struct_cachep` / `mm_cachep` | 0x02fd4958 / 0x02fd6a40 / 0x02fd3a58 / 0x02fd3a50 | `mm_cachep` 可读 `kmem_cache->cpu_partial` |
| `__per_cpu_offset` / `__entry_task` | 0x02d1a690 / 0x02992070 | current task 定位（pin CPU 后读） |
| `kptr_restrict` / `dmesg_restrict` | 0x02d2aaf8 / 0x02d48600 | |
| `sysctl_perf_event_paranoid` | 0x02d1a5f4 | 运行时 = 3 |
| `core_pattern` / `panic_on_warn` / `randomize_va_space` | 0x02d74770 / 0x02d19ef0 / 0x02d1a6d8 | 备选落地点 |
| `memstart_addr` / `kimage_voffset` | 0x01e100b0 / 0x01e100c8 | |
| `kaslr_early_init` | 0x027e9154 | slide 算法 |
| `loggers` / `sysctl_bootid` | 0x02d1f618 / 0x031346e4 | slide 备选锚点 |
| `remove_waiter` | 0x001acf90 | |
| `rt_mutex_adjust_prio_chain` | 0x001ad2f8 | `rb_erase_cached` 调用点 |
| `task_blocks_on_rt_mutex` / `try_to_take_rt_mutex` / `mark_wakeup_next_waiter` | 0x001acb48 / 0x001ac8c8 / 0x001ac678 | |
| `futex_lock_pi` / `futex_requeue` / `do_futex` / `hash_futex` | 0x00212c24 / 0x00211634 / 0x01db0e54 / 0x0020d7fc | `futex_init` 0x028064f8 |
| `futex_hashsize` / `futex_queues` | 0x02d1a050 / 0x02d1a060 | 运行时 hashsize = 2048 |
| `try_to_wake_up` / `__schedule` / `finish_task_switch` / `set_task_cpu` | 0x001414cc / 0x01df96d8 / 0x00140de4 / 0x01db1c60 | |
| `commit_creds` / `.cfi` | 0x01db5818 / 0x0012bb94 | |
| `prepare_creds` / `copy_process` | 0x01db0098 / 0x000eb08c | `copy_process` 调 `hkip_init_task`（+0xef8） |
| `__tracepoint_mm_page_alloc` / `__tracepoint_mm_page_free` | 0x02f65440 / 0x02f653c8 | |
| `__check_object_size` / `.cfi` | 0x01db2a34 / 0x003b7308 | HARDENED_USERCOPY |
| `sys_call_table` | 0x01e22000 | |
| `policydb` | 0x03105d80 | `permissive_map.node` @ +0x1c0，`highbit` @ +0x1c8 |
| `avc_cache` | 0x030fd0b8 | `slots[512]`；`avc_node.flags` @ node+0x1c |
| `sidtab` | 0x03105f78 | `[0]`=128 桶指针；node：+0 sid、+8 context、+0x48 串、+0x50 next |
| `ss_initialized` / `selinux_enabled` | 0x02d000a0 / 0x01e11240 | 4.14 没有 `selinux_state` |
| `sel_read_enforce` / `.cfi` | 0x01ddd3e4 / 0x000727560 | |
| `hkip_check_uid_root` / `check_xid_root` / `check_gid_root` / `hkip_update_xid_root` / `hkip_init_task` | 0x01274cec / 0x01274c24 / 0x01274da8 / 0x01274a90 / 0x01274e68 | 函数体偏移；thunk 在 0x1dc5e20 等 |
| `hkip_hvc` / `hkip_hvc_dispatch` | 0x01df1480 / 0x01dc5e10 | hvc 2/3/4 同址 |
| `hkip_uid_root_bits` / `hkip_gid_root_bits` | 0x03186000 / 0x03187000 | EL2 保护，直接写会被静默丢弃 |
| `builtin_trusted_keys` | 0x030e4880 | 加载 LKM 时热换为含证书的 session keyring |
| `selinux` type 值（policy，稳定） | shell=1153、init=766、kernel=779、system_server=1165、zygote=1218、untrusted_app=1182、adbd=238；最大 2671 | **type 值**用于 permissive_map；SID 每 boot 由 sidtab 动态分配，不要写死 |
| KASLR 已知符号（tracefs 求解用） | `worker_thread=0x11e89c`、`rcu_gp_kthread=0x1df024`、`i2c_dw_xfer=0xbdd858`、`hisi_adc_send_wait=0x11f0fb0`、`hisi_mbox_task_send_sync=0x11f1e78`、`kbase_instr_hwcnt_wait_for_dump=0xb41d2c`、`kbase_pm_protected_mode_disable=0xb491c4`、`rpm_resume=0xb704d0`、`wait_on_page_bit=0x2e7bf0` | `stage1_slide.c` / `stage5.c` 内置表 |

---

## 5. 核心结构体偏移（反汇编与运行期实机核验）

### `task_struct`（结构体大小：4224 B）

```text
thread_info.flags 0x000   state 0x018   usage 0x028   prio 0x130   dl.deadline 0x580
nr_cpus_allowed 0x644     cpus_ptr 0x648   tasks 0x6b0   mm 0x700   pid 0x7b0
atomic_flags 0x778        task_works 0xa10   seccomp.mode 0xa28   seccomp.filter 0xa30
real_cred 0x970   cred 0x978   comm 0x980   pi_lock 0xa60
pi_waiters.rb_node 0xa80   pi_waiters.rb_leftmost 0xa88   pi_top_task ≈0xa90   pi_blocked_on 0xa98
```

其中 `TIF_SECCOMP` 对应 `thread_info.flags` 的第 11 位（`0x800`）；过滤器启用状态下 `seccomp.mode = 2`。

### `rt_mutex` 与 `rt_mutex_waiter`（受 `CONFIG_DEBUG_SPINLOCK` 扩展）

```text
struct rt_mutex (wait_lock 占 0x18 B):
  wait_lock  0x00..0x17   raw_lock @0x00 = 0, magic @0x04 = 0xdead4ead, owner_cpu @0x08 = -1, owner @0x10 = -1
  waiters.rb_node 0x18    waiters.rb_leftmost 0x20    owner 0x28

struct rt_mutex_waiter (0x50 B, 不含 wake_state / ww_ctx 字段):
  tree_entry: rb_parent_color 0x00, rb_right 0x08, rb_left 0x10
  pi_tree:    rb_parent_color 0x18, rb_right 0x20, rb_left 0x28
  task 0x30   lock 0x38   prio 0x40 (int)   deadline 0x48 (u64)
```

### `cred`（结构体大小：168 B；`cred_jar` 对象槽位：192 B）

```text
0x00 usage | 0x04 uid 0x08 gid 0x0c suid 0x10 sgid 0x14 euid 0x18 egid 0x1c fsuid 0x20 fsgid
0x24 securebits | 0x28 cap_inheritable 0x30 cap_permitted 0x38 cap_effective 0x40 cap_bset 0x48 cap_ambient
0x58 session_keyring | 0x78 security (LSM blob) | 0x88 user_ns
```

### `file` 与 `file_operations`（Linux 4.14 布局，无 `mmap_supported_flags`）

```text
struct file: f_op 0x28, f_flags 0x58, f_mode 0x5c, private_data 0x118

struct file_operations:
  owner 0x00 | llseek 0x08 | read 0x10 | write 0x18 | read_iter 0x20 | write_iter 0x28
  poll 0x40 | unlocked_ioctl 0x48 | compat_ioctl 0x50 | mmap 0x58
  open 0x60 | flush 0x68 | release 0x70 | splice_read 0xc0 | show_fdinfo 0xd8
（目标内核 ashmem 未实现 show_fdinfo，构造替代表时偏移 0xd8 保持为 0）
```

### `configfs_buffer`

```text
count 0x00 | pos 0x08 | page 0x10 | ops 0x18 | mutex 0x20
needs_read_fill 0x60 | write_in_progress 0x64 | read_in_progress 0x65
bin_buffer 0x68 | bin_buffer_size 0x70 | cb_max_size 0x74
```

### SELinux 核心结构

```text
ebitmap_node (64 B): next 0x00 | maps[6] 0x08..0x37 | startbit 0x38；EBITMAP_SIZE = 0x180 (384)
policydb: permissive_map.node @ +0x1c0，highbit @ +0x1c8
          +0x98: role_val_to_name / type_val_to_name / user_val_to_name（索引为 idx - 1，元素类型为 char*，位于 vmalloc 区）
avc_cache: slots[512] @ 0x030fd0b8；哈希计算 (ssid ^ (tsid << 2) ^ (tclass << 4)) & 0x1ff
avc_node: ssid 0x00 | tsid 0x04 | tclass 0x08 | avd.allowed 0x0c | flags 0x1c | list.next 0x28（链表槽位指向 node + 0x28）
sidtab @ 0x03105f78；节点布局：+0x00 sid | +0x08 context | +0x48 格式化上下文字符串 | +0x50 next
```

### SLUB 缓存分配规格（`/proc/slabinfo` 实测）

`mm_struct`：对象大小 960 B，每个 Slab 包含 34 个对象，底层采用 `order-3` 连续页（8 页，共 32 KB）；`cred_jar` 对象大小 192 B；`task_struct` 对象大小 4224 B；`kmalloc-2k` 对象大小 2048 B。

---

## 6. Clang CFI 间接调用校验机制

Linux 4.14 的 Clang CFI 采用**跳转桩表与连续区间边界检查**方案：同一函数签名原型的所有合法间接调用目标被集中排列在一段连续的 4 字节对齐跳转桩（Thunk）区间内，调用点在间接跳转前验证目标指针是否落在该区间且满足 4 字节对齐。

```asm
; __vfs_read.cfi 调用点校验逻辑
ldr  x9, [x0, #0x28]                  ; 读取 file->f_op
ldr  x8, [x9, #0x10]                  ; 读取 f_op->read
cbz  x8, try_read_iter
adrp x9, #0x1ddd000
add  x9, x9, #0x2a0                   ; 读操作函数签名对应的 Thunk 起始地址 0x1ddd2a0
sub  x9, x8, x9
ror  x9, x9, #2                       ; 校验 4 字节对齐并计算表内索引
cmp  x9, #0xdc                        ; 校验索引是否小于区间条目数 0xdc
b.hs cfi_check_fail
blr  x8
```

| VFS 调用入口 | Thunk 区间起始偏移 | 条目数量 |
|---|---|---|
| `__vfs_read` | `0x1ddd2a0` | `0xdc` |
| `__vfs_write` | `0x1dde3fc` | `0xd0` |
| `vfs_ioctl` | `0x1dd1f30` | `0xe3` |
| `vfs_llseek` | `0x1dcf6dc` | `0x24` |

---

## 7. 固件符号表提取与还原流程

当需要面向其他固件版本复现符号提取时，可按以下步骤还原 `kallsyms`：

1. **提取原始镜像**：从设备 `boot` 分区镜像中定位 Gzip 载荷并解压得到裸 `Image`（Python `zlib.decompressobj(16 + MAX_WBITS)`）。
2. **提取内嵌编译配置**：在镜像中检索魔数 `IKCFG_ST`，自其后 8 字节偏移处解压内嵌 Gzip 数据流即可还原完整 `.config`（本固件解压后为 183,642 B）。
3. **定位压缩符号结构**：检索 `kallsyms_token_index`（256 个严格递增的 `u16` 值，其起始位置向前偏移 1024 B 即为 `kallsyms_token_table`）；定位 `kallsyms_markers`（`u64` 数组，每 256 个符号记录一项字节偏移）与单调递增的 `s32` 数组 `kallsyms_offsets`；按长度前缀逐条展开 `kallsyms_names`（注意忽略段尾对齐填充的零字节）。
4. **修正符号与地址索引偏移**：本固件镜像存在固定索引错位 `name[i] <-> offsets[i + 35]`。可利用 CFI 镜像的结构不变量（对任意同名符号对 `(foo, foo.cfi)`，跳转桩 `foo` 处的无条件分支指令 `b` 目标地址必然等于 `foo.cfi`）自动求解最优偏移量：当位移取 `35` 时匹配率达 `99.3%`，而取 `0` 或 `±1` 时仅约 `2%`。
5. **基址与锚点交叉核验**：核对 `linux_banner` 处的版本字符串及 `init_task + 0x980` 处的 `"swapper"` 进程名；同时统计镜像内约 29 万个重定位内核指针的分布区间 `[0xffffff8008080000, 0xffffff800b550000]`，确认静态链接基址 `_text = 0xffffff8008080000`。
6. **导出结构化文件**：生成完整符号表 `noh_an01_4.14.116_kallsyms.txt` 及关键偏移配置 `noh_an01_4.14.116_target.conf`。
