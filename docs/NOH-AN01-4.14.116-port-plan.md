# NOH-AN01（Kirin 9000 / Linux 4.14.116，`#1 SMP PREEMPT Mon Nov 8 21:19:59 CST 2021`）移植设计

> 输入：`BOOT/`（目标内核镜像 + dtb + boot header 说明）、`CVE-2026-43499-NOP/`（最新一代 exploit，profile 化）、
> `NOH-AN00-temp-root-magisk/`（NOH 5.10.43 的完整落地记录 + IonStack-HW 移植补丁）。
> 目标：**只借用思路，不直接套用**，为 NOH-AN01 的 4.14.116 内核重新做一套目标适配设计。


---

## 0. 结论摘要

| 结论 | 说明 |
| --- | --- |
| `BOOT/kernel` 就是目标内核 | gzip 解压后 50,130,956 B raw Image；`Linux version 4.14.116 (android@localhost) (clang 9.0.3) #1 SMP PREEMPT Mon Nov 8 21:19:59 CST 2021`；arm64 Image header `text_offset=0x80000`、`image_size=0x34d8000` |
| 链路可以复用，**全部靶点参数需重做** | 4.14.116 与 5.10.43 在 `rt_mutex`/`task_struct`/`file`/CFI/HKIP 上都不同，但没有结构性阻断 |
| **4.14 比 5.10 更容易的两点** | ① 内核镜像就落在**线性映射区**内（link `_text = 0xffffff8008080000`，`PAGE_OFFSET = 0xffffff8000000000`），不需要 5.10 那套 `P0_ALIAS_CONST` 物理别名换算；② `struct rt_mutex_waiter` 没有 `wake_state`/`ww_ctx`，只有 0x50 字节（task 0x30 / lock 0x38 / prio 0x40 / deadline 0x48），stamp 几何更简单 |
| **4.14 比 5.10 更难/更险的几点** | `PANIC_ON_OOPS=1`（错一次就重启）、`CONFIG_DEBUG_SPINLOCK=y`（伪造 raw_spinlock 必须写 `magic=0xdead4ead`，且把 `rt_mutex.wait_lock` 撑到 0x18 字节）、`HARDENED_USERCOPY=y`、`REFCOUNT_FULL=y`、`PAN`、`HKIP/ROOT_SCAN/HISI_SELINUX_PROT` 全开、`MODULE_SIG_FORCE=y`（LKM 路线死）、无 `KPROBES` |
| **CFI 方案与 5.10 同型但实现不同** | 4.14 是「**跳板 thunk + 调用点范围校验**」：`__vfs_read` 里 `sub/ror/cmp #0xdc; b.hs` 校验目标是否落在该原型 thunk 区间。所以 fake fops 里必须填**符号表里不带 `.cfi` 后缀的那个地址（thunk）**，不是函数体 `.cfi` 地址 |
| 静态提取结果 | 已从 `BOOT/kernel` 还原 186,456 个符号（含校准方法），导出在 `noh_an01_4.14.116_kallsyms.txt` / `noh_an01_4.14.116_target.conf` |

---

## 1. 三个文件夹分别是什么、贡献了什么

### 1.1 `BOOT/`（目标镜像，唯一可信的靶点数据源）

| 文件 | 说明 |
| --- | --- |
| `kernel` | 19,212,292 B，自身是 **gzip**（`1f 8b 08`）。解压得 50,130,956 B 的 arm64 raw Image。header：`code0=0x149f8000`(b)、`text_offset=0x80000`、`image_size=0x34d8000`、magic `ARMd` @0x38 |
| `dtb` | 1,622,080 B，Kirin 9000 板级 DTB（本次未展开，KASLR seed 走 DT `/chosen/kaslr-seed`） |
| `ramdisk.img` | 62 B gzip，仅一个指针文件，非有效 ramdisk（boot header v2 布局里 `loglevel=4 page_tracker=on ... androidboot.selinux=enforcing buildvariant=user`） |

结论：这是一份**零售 user 版、SELinux enforcing** 的 boot 镜像，版本串与用户给出的 `4.14.116 Mon Nov 8 CST 2021` 完全吻合。

### 1.2 `CVE-2026-43499-NOP/`（第三代 exploit，profile 化）

- 主体 `src/exploit.c`(275 KB) + `src/jer_heap.c`(94 KB) + `src/adb_root.c` + `src/su_daemon.c`，`src/vendor/kernelsnitch/` 是 vendored 侧信道。
- 关键设计（值得直接抄的工程形态）：
  - `struct jer_kernel_profile g_kernel_profiles[]`：**把"设备差异"全部收进一张表**（见 3.7）：`mm_stride/mm_partials`、`task_*_off`、`lock_waiters_root/leftmost/owner_off`、`debug_spinlock`、`expected_tp_mm_page_alloc/free`、`link_text/page_offset/kernel_phys_delta`、`ashmem_misc_fops_link`、`ashmem_native_fops_link`、`configfs_read/write/noop_llseek/ashmem_*_jt`、`cfg_*_off`、`require_fops_override`。
  - `jer_heap_prepare()/kread()/kwrite()/verify_rw()` 把"页回收 + stamp + rb_erase 写 + fops 劫持 + configfs 通道"封装成模块。
  - **exact-build 门禁**：`/proc/version`、config SHA、build-id、cap ABI、boot-id、KASLR slide 任一不符即 fail-closed（`--force` 也不能绕过）。
  - 已在表里预置了一个 `NOH-AN01-5.10.43-202C00` profile（`task_pi_lock 0xae8`、`mm_stride 0x440`、`cfg_needs_fill 0x60`、`lock_owner 0x28`、`debug_spinlock=1`）。
    **注意：那是 HarmonyOS 4.x / 5.10.43 的 NOH-AN01，不是本次 4.14.116 目标**——字段结构可复用，数值全部要重填。
  - 后段：`STOCK_HKIP_UID_ROOT_BITS_LINK/GID_ROOT_BITS_LINK`（HKIP 的 uid/gid root 位图）、`SIG_ENFORCE_LINK`、`resukisu` LKM late-load（`libksud.so` + `.ko`）。这些在 4.14 目标上大多不可用（见 §6）。

### 1.3 `NOH-AN00-temp-root-magisk/`（第一代落地 + 全套工程记录）

- `HANDOFF.md`（1164 行，§0–§30）：完整踩坑史（R1–R17 路线清单、偏移表、两次 requeue 突破、捕获门控、early restore、SELinux 行为层 permissive、Magisk live 安装、Zygisk/Vector）。
- `IonStack-HW/`：`targets/WLZ-AN00/target.h` 即"移植契约"（48 键 + 结构偏移 + payload 页内布局），`patches/IonStack-HW-NOH-port.patch` 记录了从 WLZ→NOH 到底要改哪些文件（15 个文件、162 处 hunk）。
- 关键工程结论（对 4.14 仍然成立）：
  1. **失败必回滚**：stamp 未命中会 panic 在 `rt_mutex_adjust_prio_chain+0x1f8`（解引用 0 lock）→ 4.14 上 panic 即重启。
  2. **不要自己写 lseek 探测**：`rb_erase` 的 collateral 会把 `write_target` 写进 `fake_fops+0x08`(llseek 槽)，一探测就 CFI failure。判定劫持只用 `configfs pre-read`。
  3. **`configfs_read_bin_file` 会无条件解引用 configfs 专用 `dentry->d_fsdata`**，在 ashmem 节点上必崩 → 读槽必须用 `configfs_read_file`，写槽用 `configfs_write_bin_file`。
  4. **劫持窗口要短**：确认劫持后立刻 `*ashmem_misc.fops = ashmem_fops` 还原（私有 fd 仍持有假 f_op）。
  5. **HARDENED_USERCOPY**：`configfs_read_file → simple_read_from_buffer → copy_to_user` 不能读 kernel text / cfijt（5.10 上就崩在 offset 0x2620088）。4.14 同理（`__check_object_size` @ `0x1db2a34`）。
  6. `SELinux DEVELOP=n` ⇒ `enforcing_enabled()` 是常量，没有 permissive 开关变量；只能伪造 policydb（5.10 用 hvc3 复制 policydb 到自有页 + 注入 permissive ebitmap）。

---

## 2. 利用链重建（同一思路，6 个阶段）

```
A. 环境/版本门禁 ──> B. KASLR slide
                    └> C. KernelSnitch 侧信道（找到用户页的内核线性地址 / mm_struct 指纹）
                       └> D. order-3 页回收 + skb spray 占坑（KernelSnitch 审计捕获成功）
                          └> E. futex PI UAF：CMP_REQUEUE_PI 死锁回滚 → 悬空 waiter → 两次 requeue 保活
                             └> F. pselect6 栈上 stamp（伪造 rt_mutex_waiter）
                                └> G. sched_setattr 触发 PI 链 → rb_erase 任意写
                                   └> H. 劫持 ashmem_misc.fops → configfs fake fops → kRead/kWrite
                                      └> I. cred / policydb 改 → uid=0 + 有效 permissive → su/Magisk
```

| 阶段 | 依赖的内核对象 | 5.10 NOH-AN00 实测 | 4.14 NOH-AN01（本次提取） |
| --- | --- | --- | --- |
| B | 链接基址 | `0xffffffc010000000` | **`0xffffff8008080000`**（`_head=_text`） |
| C | `mm_struct` 大小 / `cpu_partial` | 0x3c0 / 13（WLZ） | TBD（见 §7） |
| C | futex 哈希桶数 | 2048 | **256**（`CONFIG_BASE_SMALL=0` → `FUTEX_HASHBITS=8`） |
| E | `rt_mutex_waiter` | 0x58（无 wake_state/ww_ctx） | **0x50**：tree 0x00、pi_tree 0x18、task 0x30、lock 0x38、prio 0x40、deadline 0x48 |
| E | `struct rt_mutex` | wait_lock 0x00、waiters 0x08/0x10、owner 0x18 | **wait_lock 0x00..0x18（DEBUG_SPINLOCK 撑大）、waiters.rb_node 0x18、owner 0x20** |
| E | task PI 区 | pi_lock 0x894、pi_waiters 0x8a8、pi_top_task 0x8b8、pi_blocked_on 0x8c0 | **pi_lock 0xa60、pi_waiters.rb_node 0xa80 / rb_leftmost 0xa88、pi_blocked_on 0xa98**（pi_top_task 约 0xa90，待核） |
| F | pselect 栈几何 X | 0x30（数学证明） | TBD（需按 4.14 `core_sys_select` 重测） |
| H | `ashmem_misc` / `.fops` | 0x3b875c8 / +0x10 | **0x2e65968**（minor=0xFF 已核）/ **+0x10** |
| H | fake fops 槽位 | owner 0/llseek 8/read 0x10/write 0x18/ioctl 0x50/... | **owner 0/llseek 8/read 0x10/write 0x18/read_iter 0x20/write_iter 0x28/ioctl 0x48/compat 0x50/mmap 0x58/open 0x68/release 0x78/splice_read 0xc0/show_fdinfo 0xd8** |
| H | `configfs_buffer` | 0x60/0x64/0x65/0x68/0x70/0x74 | **完全相同**（反汇编确认，见 §3.6） |
| I | cred 布局 | uid 0、cap 0x28/0x30/0x38/0x40/0x48、security 0x78、user_ns 0x88 | **同一布局**（DEBUG_CREDENTIALS=n，init_cred 内容已核） |

---

## 3. NOH-AN01 4.14.116 目标画像（逐条可验证）

### 3.1 镜像 / 版本 / 构建

```
Linux version 4.14.116 (android@localhost) (Android (27847 based on r353983c) clang version 9.0.3 ...) #1 SMP PREEMPT Mon Nov 8 21:19:59 CST 2021
raw Image: 50,130,956 B   text_offset 0x80000   image_size 0x34d8000
_head/_text = 0xffffff8008080000（link）  PAGE_OFFSET = 0xffffff8000000000  VA_BITS = 39
IKCONFIG 内嵌：gzip @0x1e2e1e2（"IKCFG_ST" @0x1e2e1da，解出 183,642 B config）
```

### 3.2 关键 config（`IKCONFIG` 导出）与安全含义

| 配置 | 值 | 影响 |
| --- | --- | --- |
| `CONFIG_CFI_CLANG` + `CONFIG_LTO_CLANG` + `CONFIG_CFI_CLANG_SHADOW` | y，`CFI_PERMISSIVE=n` | 间接调用必须落在**该原型 thunk 区间**（§3.4） |
| `CONFIG_RANDOMIZE_BASE` | y | 2 MB 粒度 slide，`kaslr_early_init` @0x27e9154 |
| `CONFIG_ARM64_PAN` | y | 内核态不能直接读用户页（`copy_from_user` 走 `__arch_copy_*`） |
| `CONFIG_UNMAP_KERNEL_AT_EL0`（KPTI）、`CONFIG_VMAP_STACK` | **未开** | 无 KPTI/mbox，栈溢出型副作用更小 |
| `CONFIG_HARDENED_USERCOPY` | y | configfs kRead 不能读 text/slab 对象 |
| `CONFIG_PANIC_ON_OOPS` + `PANIC_TIMEOUT=5` | y | **一次错就重启**，同 boot 不可重试（5.10 的经验是"同 boot 双跑必崩"） |
| `CONFIG_DEBUG_SPINLOCK` | **y** | `raw_spinlock_t` = 0x18 B，且带 `magic=0xdead4ead`/`owner_cpu`/`owner` 校验；伪造锁必须填 magic，否则 BUG |
| `CONFIG_REFCOUNT_FULL` | y | cred/task 引用计数饱和检查 |
| `CONFIG_SLUB` + `SLAB_FREELIST_RANDOM`（无 `SLAB_FREELIST_HARDENED`） | y | order-3 页回收策略与 5.10 类似；`HW_SLUB_SANITIZE`/`HW_SLUB_DF` 已开但 `DF_BUGON` 关 |
| `CONFIG_KALLSYMS_ALL` + `KALLSYMS_BASE_RELATIVE` | y | 全符号表在镜像里 → 静态可还原；运行时可写 `kptr_restrict` 后 dump |
| `CONFIG_MODULE_SIG` + `FORCE` + `SHA512` | y | 未签名 KO 不能加载 → **ReSukiSU LKM / BakaSU 路线在 4.14 不可用** |
| `CONFIG_KPROBES` | **未开** | KernelSU 类内核模块无落脚点（与 5.10 NOH 结论一致） |
| `CONFIG_HKIP_ATKINFO` / `HW_ROOT_SCAN` / `HW_ROOT_SCAN_RODATA_MEASUREMENT_API` / `HW_KERNEL_STP` / `HISI_SECUREC` / `HISI_SELINUX_PROT`(8 MB) | y | EL2 完整性保护在位：`hkip_register_ro/rowm`、`hkip_check_uid_root`、`hkip_update_xid_root`、`root_scan_*` |
| `CONFIG_SECURITY_SELINUX` + `DEVELOP=n` | y | `enforcing_enabled()` 常量 true；要 permissive 只能伪造 policydb |
| `CONFIG_PERF_EVENTS` + `SECURITY_PERF_EVENTS_RESTRICT` | y | KernelSnitch 依赖的 tracepoint 计数需现场确认 `perf_event_paranoid` 是否允许 |
| `CONFIG_BASE_SMALL` | 0 | `FUTEX_HASHBITS=8` → **256 桶** |

### 3.3 地址空间与基址

- 指针分布统计（镜像内 292,000 个内核指针）：291,536 落在 `[0xffffff8008080000, 0xffffff800b550000]`，低于基址只有 1 个、越界 326 个 → **`_head/_text = 0xffffff8008080000`** 确认。
- `_etext = 0x1e10000`，`__start_rodata = 0x1e14000`，`__end_rodata = 0x27cf000`，符号最大偏移 `0x34d24e0`（= image_size 0x34d8000 附近）。
- 因为 KIMAGE 落在 `PAGE_OFFSET(0xffffff8000000000)+0x8000000`，**内核镜像自身就在线性映射窗口内**：
  `phys(_text+off) = (_text+off) − PAGE_OFFSET + memstart_addr`（`memstart_addr` 符号 @ `0x1e100b0`，运行时可读）。
  5.10 需要 `P0_ALIAS_CONST()` 的那套换算在 4.14 可以省掉（仍建议把 `memstart_addr` 读出来做一致性校验）。

### 3.4 4.14 的 CFI 实现（从调用点反汇编确认）

```asm
; __vfs_read.cfi 0x3becec
ldr  x9,[x0,#0x28]        ; file->f_op  (=0x28)
ldr  x8,[x9,#0x10]        ; f_op->read (=0x10)
cbz  x8, try_read_iter
adrp x9,#0x1ddd000 ; add x9,x9,#0x2a0      ; 读类 thunk 区间基址
sub  x9,x8,x9 ; ror x9,x9,#2 ; cmp x9,#0xdc ; b.hs  --> CFI fail
blr  x8
```

```asm
; vfs_llseek.cfi 0x3beeac
ldrb w9,[x0,#0x5c]                 ; file->f_mode 位
ldr  x9,[x0,#0x28] ; ldr x9,[x9,#8]    ; f_op->llseek (=0x08)
adrp x9,#0x1dcf000 ; add x9,x9,#0x6dc ; cmp #0x24  --> llseek 类 thunk 区间
```

结论/约束：
1. 间接调用目标是**`name`（无 `.cfi` 后缀）的 thunk 地址**，函数体是 `name.cfi`。
2. thunk 是按原型成组排布的连续区间，落在区间内即通过。
3. 所以 fake fops 必须填下面这些 thunk（4.14 已定位）：

| 槽位 | 需要的 thunk | 偏移 |
| --- | --- | --- |
| `.read` (0x10) | `configfs_read_file` | **0x01ddd384** |
| `.write` (0x18) | `configfs_write_bin_file` | **0x01dde4e8** |
| `.llseek` (0x08) | `noop_llseek`（或原 ashmem_llseek） | **0x01dcf6f0** / 0x01dcf754 |
| `.read_iter` (0x20) | （保持与原表一致或 0） | — |
| `.open/.release/.ioctl/.mmap` | 复制 `ashmem_fops` 原值（运行时读出） | — |

> 5.10 的结论在这里同样成立且更重要：**fake fops 里任何一个槽落到数据地址都会在调用点触发 CFI failure 而 panic**。
> `rb_erase` 的 collateral 会写 `fake_fops+0x08`（llseek 槽）——所以**不要**在劫持后调 llseek。

### 3.5 关键符号偏移（相对 `_text`，全部由镜像 kallsyms 还原并抽样用内容核对）

| 符号 | 偏移 | 核对方式 |
| --- | --- | --- |
| `_head`/`_text` | 0x0 | 指针分布 + 引用串自洽 |
| `linux_banner` | 0x01e216b1 | 该地址正是 `"Linux version 4.14.116 ..."` |
| `ashmem_misc` | 0x02e65968 | 首 u32 = 0xFF（`MISC_DYNAMIC_MINOR`） |
| `ashmem_fops` | 0x01f4ad68 | 邻域 `hisi_ion…/log_tag_fops/logger_fops/config_node_fops` 合理 |
| `ashmem_open` / `.cfi` | 0x01ddee48 / 0x010ae83c | thunk `b 0x10ae83c`；函数体里 `dev/ashmem/` 前缀 + list_head + prot_mask=7 |
| `ashmem_release` / `.cfi` | 0x01ddee4c / 0x010ae8d0 | thunk→body 一致 |
| `ashmem_ioctl` / `.cfi` | 0x01dd20f4 / 0x010adba4 | 同上 |
| `ashmem_mmap` / `.cfi` | 0x01dd2334 / 0x010ae654 | 同上 |
| `ashmem_llseek` / `.cfi` | 0x01dcf754 / 0x010ad89c | 同上 |
| `ashmem_read_iter` / `.cfi` | 0x01dd1f14 / 0x010ada28 | 同上 |
| `configfs_read_file` / `.cfi` | 0x01ddd384 / 0x004b0bf4 | 读类 thunk 区间内；body 反汇编见 §3.6 |
| `configfs_read_bin_file` / `.cfi` | 0x01ddd388 / 0x004b1440 | — |
| `configfs_write_bin_file` / `.cfi` | 0x01dde4e8 / 0x004b17a4 | 写类 thunk |
| `noop_llseek` / `.cfi` | 0x01dcf6f0 / 0x003c1334 | 在 llseek thunk 区间内 |
| `init_task` | 0x02d2b580 | +0x980 = `"swapper"` |
| `init_cred` | 0x02d3cd48 | usage=4，uid..=0，cap_permitted=0x7fffffff... |
| `init_user_ns` | 0x02d3b050 | commit_creds 里 `adrp 0x2d3b000 + 0x50` 比较对象 |
| `init_nsproxy` / `init_pid_ns` / `init_uts_ns` / `init_mm` | 0x2d3cb80 / 0x2d3bf38 / 0x2d2b360 / 0x2d66cd8 | — |
| `cred_jar` | 0x02fd4958 | bss |
| `task_struct_cachep` / `mm_cachep` | 0x02fd3a58 / 0x02fd3a50 | bss（指向 kmem_cache） |
| `root_task_group` | 0x02fd6a40 | — |
| `kptr_restrict` / `dmesg_restrict` | 0x02d2aaf8 / 0x02d48600 | 5.10 同用法：写 0 后 dump kallsyms |
| `sysctl_perf_event_paranoid` | 0x02d1a5f4 | KernelSnitch 前置 |
| `core_pattern` / `panic_on_warn` / `randomize_va_space` | 0x2d74770 / 0x2d19ef0 / 0x2d1a6d8 | 备选落地点 |
| `__per_cpu_offset` / `__cpu_online_mask` / `__cpu_possible_mask` | 0x2d1a690 / 0x2d19f08 / 0x2d19ef8 | — |
| `mem_section` / `max_pfn` / `memstart_addr` | 0x30e68c0 / 0x30e4df0 / 0x1e100b0 | sparsemem / linear map |
| `loggers` / `sysctl_bootid` | 0x2d1f618 / 0x31346e4 | slide 备选锚点 |
| `remove_waiter` | 0x001acf90 | 见 §3.6 |
| `rt_mutex_adjust_prio_chain` | 0x001ad2f8 | 见 §3.6 |
| `task_blocks_on_rt_mutex` / `try_to_take_rt_mutex` / `mark_wakeup_next_waiter` | 0x1acb48 / 0x1ac8c8 / 0x1ac678 | — |
| `futex_lock_pi` / `futex_requeue` / `do_futex` / `hash_futex` | 0x212c24 / 0x211634 / 0x1db0e54 / 0x20d7fc | — |
| `try_to_wake_up` / `__schedule` / `finish_task_switch` / `set_task_cpu` | 0x1414cc / 0x1df96d8 / 0x140de4 / 0x1db1c60 | — |
| `commit_creds`(thunk) / `.cfi`(body) | 0x01db5818 / 0x0012bb94 | body 反汇编见 §3.6 |
| `prepare_creds` / `copy_process` | 0x1db0098 / 0xeb08c | — |
| `policydb` / `avc_cache` / `ss_initialized` / `selinux_status_page` | 0x3105d80 / 0x30fd0b8 / 0x2d000a0 / 0x3105fe0 | SELinux 落点（`selinux_state` 在 4.14 不存在） |
| `sel_read_enforce` | 0x01ddd3e4（body 0x727560） | 反汇编可定位 enforcing 变量 |
| `hkip_hvc`(=hvc2/3/4 同址) / `hkip_hvc_dispatch` / `hkip_update_xid_root` / `hkip_check_uid_root` / `hkip_check_gid_root` / `hkip_register_ro` / `hkip_register_rowm` / `root_scan_pause/resume` | 0x1df1480 / 0x1dc5e10 / 0x1dc5e20 / … / 0x1db60f0,0x1dc5dfc | HKIP 在位 |
| `__tracepoint_mm_page_alloc` / `__tracepoint_mm_page_free` | 0x2f65440 / 0x2f653c8 | tracepoint id 需运行时读 |
| `__check_object_size` / `__check_heap_object` | 0x1db2a34 / 0x1db26f0 | HARDENED_USERCOPY |
| `sys_call_table` | 0x01e22000 | 备选（改表受 CFI+HKIP 限制） |

> 完整表：`noh_an01_4.14.116_kallsyms.txt`（186,456 行，`TYPE OFFSET NAME`，偏移相对 `_text`）。

### 3.6 关键结构偏移（全部由反汇编得到）

**task_struct（NOH-AN01 4.14）**

| 字段 | 偏移 | 证据 |
| --- | --- | --- |
| `state` | 0x018 | `try_to_wake_up`: `ldr x8,[x22,#0x18]` / `str x10,[x22,#0x18]`(→0x200) |
| `prio` | 0x130 | `rt_mutex_adjust_prio_chain`、`task_blocks_on_rt_mutex` |
| deadline 源字段 | 0x580 | `task_blocks_on_rt_mutex`: `ldr x10,[x20,#0x580]; str x10,[x22,#0x48]` |
| `tasks` (list_head) | 0x6b0 | `show_state_filter.cfi`: `ldr x23,[init_task,#0x6b0]; sub x8,x23,#0x6b0; cmp x8,init_task` |
| `pid` | 0x7b0 | `sched_show_task`(0x14ea88): `ldr w2,[x19,#0x7b0]` |
| `nr_cpus_allowed` / `cpus_ptr` | 0x644 / 0x648 | `try_to_wake_up`（`cmp #2` 分支、`rbit/clz` 取 CPU） |
| on_rq 相关位域字节 | 0x76c / 0x770 | `try_to_wake_up` 的 `ldrb/and #~2/orr/strb`；**语义待核** |
| `real_cred` / `cred` | 0x970 / 0x978 | `commit_creds.cfi`: `ldr x20,[x21,#0x970]`、`ldr x8,[x21,#0x978]`、`cmp` |
| `comm` | 0x980 | `sched_show_task` `add x1,x19,#0x980`；init_task+0x980 = `"swapper"` |
| `pi_lock` | 0xa60 | `rt_mutex_adjust_prio_chain`: `add x26,x19,#0xa60` → raw_spin_lock |
| `pi_waiters.rb_node` / `rb_leftmost` | 0xa80 / 0xa88 | `ldr x8,[x19,#0xa80]`、`ldr x8,[x19,#0xa88]; sub x8,#0x18`(top waiter) |
| `pi_blocked_on` | 0xa98 | `ldr x25,[x19,#0xa98]`；`str xzr,[x19,#0xa98]` |
| `pi_top_task` | ≈0xa90 | 由布局推断（0xa80..0xa90 为 rb_root_cached），**待反汇编确认** |

**rt_mutex / rt_mutex_waiter（4.14，DEBUG_SPINLOCK 撑大锁结构）**

```
struct rt_mutex:                struct rt_mutex_waiter (size 0x50):
  wait_lock        0x00..0x18     tree_entry(rb_root)     0x00
    (magic 0xdead4ead @+0x04)     pi_tree_entry(rb_node)  0x18
  waiters.rb_node  0x18           task                    0x30
  owner            0x20           lock                    0x38
                                  prio    (int)           0x40
                                  deadline(u64)           0x48
```
- `remove_waiter`: `ldr x22,[lock,#0x20]`(owner)、`add x1,lock,#0x18`(rb_erase root)、
  `ldr x8,[lock,#0x20]+0x38`、`and x21,owner,#~1`、`add x1,owner,#0xa80`(pi_waiters)、`str xzr,[cur,#0xa98]`。
- `task_blocks_on_rt_mutex`: `stp task,lock,[waiter,#0x30]`、`w9=[task,#0x130]; [waiter,#0x40]=w9`、
  `x10=[task,#0x580]; [waiter,#0x48]=x10`、`[task,#0xa98]=waiter`。
- **无 `wake_state`、无 `ww_ctx`** ⇒ 5.10 里给 fake waiter 补 `wake_state` 的那部分工作消失。

**configfs_buffer（读/写回调反汇编，偏移与 5.10 NOH 完全一致）**

| 字段 | 偏移 | 证据 |
| --- | --- | --- |
| count / pos / page / ops | 0x00 / 0x08 / 0x10 / 0x18 | read: `ldr x9,[buf,#0x10]`、`str x8,[buf,#0x10]` |
| mutex | 0x20 | `add x19,buf,#0x20` |
| needs_read_fill | 0x60 | `ldr w8,[buf,#0x60]` |
| write_in_progress / read_in_progress | 0x64 / 0x65 | `ldrb [buf,#0x64]`(EBUSY) / `strb #1,[buf,#0x65]` |
| bin_buffer / bin_buffer_size / cb_max_size | 0x68 / 0x70 / 0x74 | `ldr x23,[buf,#0x68]`、`ldrsw x1,[buf,#0x70]`、`ldrsw x8,[buf,#0x74]` |
| file->private_data / f_op | 0x118 / 0x28 | configfs: `ldr x25,[x0,#0x118]`；__vfs_read/vfs_llseek: `[x0,#0x28]` |

**cred（DEBUG_CREDENTIALS=n）**

```
0x00 usage | 0x04 uid 0x08 gid 0x0c suid 0x10 sgid 0x14 euid 0x18 egid 0x1c fsuid 0x20 fsgid
0x24 securebits | 0x28 cap_inheritable 0x30 cap_permitted 0x38 cap_effective 0x40 cap_bset 0x48 cap_ambient
0x78 security(LSM blob) | 0x88 user_ns
```
（`init_cred` 实测：usage=4、8 个 id 全 0、0x30..0x44 = 0x7fffffff 系 cap 位、0x88 指向 `init_user_ns`）

**file_operations（4.14 标准布局，抽验过 0x08/0x10/0x18/0x20/0x28/0x48）**

```
owner 0x00 | llseek 0x08 | read 0x10 | write 0x18 | read_iter 0x20 | write_iter 0x28
iterate 0x30 | iterate_shared 0x38 | poll 0x40 | unlocked_ioctl 0x48 | compat_ioctl 0x50
mmap 0x58 | mmap_supported_flags 0x60 | open 0x68 | flush 0x70 | release 0x78 | fsync 0x80
fasync 0x88 | lock 0x90 | sendpage 0x98 | get_unmapped_area 0xa0 | check_flags 0xa8
flock 0xb0 | splice_write 0xb8 | splice_read 0xc0 | setlease 0xc8 | fallocate 0xd0
show_fdinfo 0xd8 | copy_file_range 0xe0 | clone_file_range 0xe8 | dedupe_file_range 0xf0
```
注：本内核 ashmem **没有** `ashmem_show_fdinfo`（符号表中不存在），0xd8 槽保持 0 即可。

### 3.7 与 5.10 目标的差异清单（决定"能不能直接套用"）

| 项 | 5.10 NOH-AN00 | 4.14 NOH-AN01（本次） | 对移植的影响 |
| --- | --- | --- | --- |
| 链接基址 | 0xffffffc010000000 | 0xffffff8008080000 | 全部偏移表重填；slide 计算基准换 |
| 镜像与线性映射 | 高半区，需 `P0_ALIAS_CONST` | **在线性映射内** | 物理别名 = 自身；`phys = virt − PAGE_OFFSET + memstart_addr` |
| waiter | 0x58，有 wake_state/ww_ctx（5.10 变体） | 0x50，无 | 栈 stamp 尺寸/字段减；`wake_state` 相关修补删掉 |
| rt_mutex | wait_lock 8B，waiters 0x08/0x10，owner 0x18 | wait_lock 0x18B，waiters 0x18，owner 0x20 | fake_lock 布局 + `DEBUG_SPINLOCK` magic/owner_cpu |
| task PI 区 | 0x894..0x8c0 | 0xa60..0xa98 | fake_task 布局 |
| `.cfi_jt` | 独立符号 `*.cfi` + 独立 jt 表 | 名字反了：**无后缀=thunk，`.cfi`=body** | 别把 `.cfi` 地址塞进 fops |
| SELinux | `selinux_state` 结构体 | 4.14 全局 `policydb`(bss 0x3105d80)+`HISI_SELINUX_PROT` | permissive 伪造路径要重写 |
| HKIP | hvc3 参数已摸清 | `hkip_hvc`=hvc2/3/4 同址，需重测 ABI | 需要先逆 `hkip_hvc_dispatch` |
| 模块 | 同（无 KPROBES） | 强化到 `MODULE_SIG_FORCE` | 只能纯内存态，不做 LKM |

---

## 4. 移植方案（自研，按顺序做）

### Step 0 — 把"设备差异"做成 profile，而不是分支

照抄 `jer_kernel_profile`（NOP 版）并**新增一条 `NOH_AN01_414116`**，把 §3.5/§3.6 的数值全部填进去；再加 4.14 专属字段：

```c
struct kernel_profile {
  const char *name;                 // "NOH-AN01-4.14.116-211108"
  uintptr_t link_text;              // 0xffffff8008080000
  uintptr_t page_offset;            // 0xffffff8000000000
  uintptr_t memstart_addr_off;      // 0x01e100b0  (运行时读, 替代 kernel_phys_delta)
  size_t mm_stride, mm_partials;    // TBD（实测）
  size_t task_state, task_prio, task_pi_lock, task_pi_waiters,
         task_pi_leftmost, task_pi_blocked, task_cred, task_real_cred,
         task_comm, task_pid, task_tasks;                 // 见 §3.6
  size_t waiter_task, waiter_lock, waiter_prio, waiter_deadline;  // 0x30/0x38/0x40/0x48
  size_t lock_wait_lock_sz;         // 0x18 (DEBUG_SPINLOCK)
  size_t lock_waiters_root;         // 0x18
  size_t lock_owner;                // 0x20
  int    debug_spinlock;            // 1
  uint32_t spinlock_magic;          // 0xdead4ead
  uintptr_t ashmem_misc_off;        // 0x02e65968
  uintptr_t ashmem_fops_off;        // 0x01f4ad68
  uintptr_t ashmem_open_thunk;      // 0x01ddee48
  uintptr_t ashmem_release_thunk;   // 0x01ddee4c
  uintptr_t ashmem_ioctl_thunk;     // 0x01dd20f4
  uintptr_t ashmem_mmap_thunk;      // 0x01dd2334
  uintptr_t ashmem_llseek_thunk;    // 0x01dcf754
  uintptr_t ashmem_read_iter_thunk; // 0x01dd1f14
  uintptr_t cfgs_read_thunk;        // 0x01ddd384
  uintptr_t cfgs_read_bin_thunk;    // 0x01ddd388
  uintptr_t cfgs_write_bin_thunk;   // 0x01dde4e8
  uintptr_t noop_llseek_thunk;      // 0x01dcf6f0
  uintptr_t cfgs_read_range_lo, cfgs_read_range_len; // 读类 thunk 区间 (0x1ddd2a0,+0xdc)
  size_t cfg_page, cfg_needs_fill, cfg_wr_flag, cfg_rd_flag,
         cfg_bin_buf, cfg_bin_size, cfg_cb_max;        // 0x10/0x60/0x64/0x65/0x68/0x70/0x74
  uintptr_t init_task, init_cred, init_user_ns, cred_jar;
  uintptr_t policydb, avc_cache, ss_initialized;
  uintptr_t kptr_restrict, dmesg_restrict, perf_event_paranoid;
  uintptr_t hkip_hvc, root_scan_pause, usercopy_bypass_ro;
  uint64_t tp_mm_page_alloc, tp_mm_page_free;           // 运行时从 tracefs/perf 探出
  uint64_t expected_build;          // 版本串 hash 门禁
};
```

### Step 1 — 版本/构建门禁（fail-closed）

在设备侧最先做：`uname -r == 4.14.116`、`/proc/version` 含 `Mon Nov 8 21:19:59 CST 2021`、`/proc/config.gz` 或镜像 config 的 SHA、`_text` slide 自洽、`cap_last` / `capability ABI`。任一不符直接退出。**不要提供 --force**（4.14 上 `PANIC_ON_OOPS` 让错配的代价是重启）。

### Step 2 — KASLR slide

- 参数：2 MB 粒度；`_text = 0xffffff8008080000 + slide`；`PAGE_END = 0xffffffc000000000`（滑动上界约 0x37b000000）。
- 首选沿用 NOH 5.10 的 **trace 泄漏**（scheduler tracepoint 里 `worker_thread` 的返回地址 / `sched_blocked_reason`），4.14 的 `worker_thread` 符号偏移从符号表取（`worker_thread`/`kthread`），把 `SLIDE_TRACEFS_WORKER_CALLER_OFF` 重算。
- 备选：`loggers`(0x2d1f618)/`sysctl_bootid`(0x31346e4)/`init_task` 这类只读可观测对象做 oracle；或 `kptr_restrict` 是否被设备 ROM 改过（若为 0/1，`/proc/kallsyms` 直接给 slide）。
- **禁止**盲扫：4.14 `PANIC_ON_OOPS=1`，错地址读一次就重启。

### Step 3 — KernelSnitch

- 4.14：`FUTEX_HASHBITS=8` → **256 桶**（`hash_futex` @0x20d7fc 是 hash_mix 版本，掩码取 `& (futex_hashsize-1)`；`futex_hashsize` 在 4.14 是编译期常量）。写 `kernelsnitch.h` 时把 `futex_hash_table_size` 从 2048 改成 256，`KSNITCH_COLLISIONS` 相应调（256³≈1.6e7，碰撞率更高，收敛更快但更易误判）。
- `mm_struct` 的 `size`/`cpu_partial`（`MM_STRUCT_SZ/MM_CPU_PARTIAL`）：**实测取值**。两条路：
  1. 反汇编 `kmem_cache_create("mm_struct", sizeof(struct mm_struct), ...)`：4.14 `mm_cachep` 在 bss(0x2fd3a50)，创建点在 `mm_init`/`mm_cache_init` 附近，直接读 `mov w1,#sizeof` 立即数；
  2. 拿到 ARW 后 `kread(mm_cachep)` 读 `kmem_cache->size`、`->cpu_partial`。
- KernelSnitch 的 `IDENTITY_START/END` 在 4.14 用 `0xffffff8000000000 .. 0xffffffc000000000`（全 256 GB 线性映射，同 5.10 结论：**不要**截成前 64 GB）。
- 前置检查 `sysctl_perf_event_paranoid`(0x2d1a5f4)：`SECURITY_PERF_EVENTS_RESTRICT=y`，开机默认可能 ≥2。需实测。如果 ≥2，KernelSnitch 的 tracepoint 计数不可用 → 退路：①用 `perf_event_open` 的 software 事件 + 自控分配器；②改用 `SLUB` 侧的 order-3 分配自审计（把 `spray` 页的 `struct page` 可观测化）。

### Step 4 — 页回收/捕获

- 4.14 tracepoint 的 id **不要写死**（5.10 是 254/257，NOP 是 251/254，JER 是 248/251）。运行时读 `/sys/kernel/debug/tracing/events/kmem/mm_page_alloc/id`（一般不可读就退回 `perf_event_open` 的 tracepoint id 探测，或者像 5.10 那样硬编码再校验 `__tracepoint_mm_page_alloc` 结构体 0x2f65440 里的 `key`/`static_call` 字段）。
- `CONFIG_SLUB`+`SLAB_FREELIST_RANDOM`+`HW_SLUB_SANITIZE`：order-3 页回收与 skb 36480B frag 抢占策略照抄（`SKB_DATA_DELTA=-0xe80` 需在 4.14 上复核 `unix_stream_sendmsg` 的 `size/head` 算术）。
- 捕获门控（perf tracepoint + pfn 审计）直接照搬：**只有确认捕获成功才继续**，否则干净 abort。

### Step 5 — futex PI 链路

- 结构：`rt_mutex`/`rt_mutex_waiter` 见 §3.6；`waiter` 只有 0x50，pselect 栈上 stamp 只覆盖 tree/pi_tree/task/lock/prio/deadline。
- 先验证 bug 存在性：4.14 同样有 `futex_requeue`(0x211634) / `rt_mutex_adjust_prio_chain`(0x1ad2f8) / `remove_waiter`(0x1acf90) 与 `try_to_take_rt_mutex`(0x1ac8c8) 的 `takeit` 路径。按 5.10 的 R7 两次 requeue 结论做：
  1. 第一次 `CMP_REQUEUE_PI` 造 EDEADLK 回滚（摘 proxy 留悬空）；
  2. owner 300ms 轮询 `LOCK_PI`，主线程放释放标志 → owner 释放 `pi_target`；
  3. 第二次 `CMP_REQUEUE_PI` 走 `try_to_take_rt_mutex` 的 `takeit`（不清 `pi_blocked_on`）。
- **需重测的几何**：`do_futex`→`futex_lock_pi`→`rt_mutex_timed_futex_lock` 的 waiter 栈位置，以及 `core_sys_select` 的 `stack_fds` 偏移（`X = pselect_stack - waiter`）。4.14 的 `core_sys_select` 与 5.10 基本同源，但 `do_futex` 局部变量不同 ⇒ **X 必须重新反汇编算**，不能沿用 0x30。
- `DEBUG_SPINLOCK`：伪造的 `lock->wait_lock` 必须写 `magic=0xdead4ead, owner_cpu=-1, owner=0`，否则 `do_raw_spin_lock` 直接 BUG。

### Step 6 — rb_erase 任意写 + fops 劫持

- 写路径复用 `rt_mutex_adjust_prio_chain`：`task->pi_blocked_on` 读 waiter → `waiter->lock` (0x38) → `lock->owner` (0x20) → `owner->pi_waiters`(0xa80/0xa88) → `rb_erase`。
  fake_lock 放 payload 页：`owner=0x20` 填 fake_task|1，`waiters.rb_node=0x18` 填 fake_w0。
- 目标：`ashmem_misc.fops` = `0x2e65968+0x10` = **0x2e65978**。
- `fake_fops` 槽位：
  - `read`(0x10) = `configfs_read_file` thunk **0x01ddd384**
  - `write`(0x18) = `configfs_write_bin_file` thunk **0x01dde4e8**
  - `llseek`(0x08) = `noop_llseek` thunk **0x01dcf6f0**（注意：`rb_erase` collateral 会把它改成 write_target，**不要调用**）
  - `open`/`release`/`ioctl`/`mmap` 从运行时读到的真实 `ashmem_fops` 复制（原 `ashmem_open` thunk 0x01ddee48 等）
- 劫持判定只用 `configfs pre-read`（不要 lseek 探测）；确认后**立刻还原** `*ashmem_misc.fops = ashmem_fops`，保留私有 fd 的假 f_op。
- configfs kRead/kWrite 语义（4.14 已确认）：
  - 读：`count`(=asma 前缀 `dev/ashmem/` 的 11) / `page`(0x10, 指向目标内核地址) / `needs_read_fill`(0x60=0)，`pread` 走 `configfs_read_file` → `simple_read_from_buffer`。
  - 写：`bin_buffer`(0x68) / `bin_buffer_size`(0x70) / `cb_max_size`(0x74)（窗口常量 0x02020202 同 5.10）。

### Step 7 — 提权 + SELinux

两条路，按风险从低到高：

1. **cred 直改**（不碰 LSM）：kRead 从 `init_task`(0x2d2b580) 沿 `tasks`(0x6b0) 找自己 `comm`(0x980)/`pid`(0x7b0)，kWrite 把 `real_cred/cred`(0x970/0x978) 指向 `init_cred`(0x2d3cd48) 或直接把 8 个 id 字段清零、`cap_*` 填 `0x7fffffff`。注意 `REFCOUNT_FULL`：不要乱动 `usage`。
   - `init_cred` 直接换的副作用：SELinux SID 变 kernel（5.10 上很香）。
2. **SELinux 行为层 permissive**：`selinux_state` 不存在（4.14 用全局 `policydb` @0x3105d80 + `avc_cache` @0x30fd0b8 + `ss_initialized` @0x2d000a0），且 `HISI_SELINUX_PROT=y`（8 MB 受保护 policydb 区）。需要先逆：
   - `security_compute_av` / `avc_has_perm` 如何索引 `policydb`（全局还是经 `selinux_policy` 指针）；
   - `hkip_hvc_dispatch`(0x1dc5e10) / `hkip_hvc`(0x1df1480) 的 ABI，看是否能像 5.10 的 `hvc3` 一样把 policydb 复制到自有页再加入 permissive ebitmap；
   - 或者退而求其次：只做 (1)，接受 `u:r:shell:s0` 域（5.10 首版就是这样；后续靠 `init_cred` + 写 `kptr_restrict/dmesg_restrict` 拿到大部分能力）。

### Step 8 — 落地形态

- **su daemon / shell 通道**（5.10 的 `su` 文件通道 + pty relay）在 4.14 同样可行（只要保持 exploit 进程存活持有 payload 页/私有 fd）。
- **Magisk live 安装**：纯用户态，不依赖内核新特性 → 可复用 `LIO-AL00-Proot` 那一套；但注意 4.14 的内核是 Android 10 时代（API 29），Magisk 31.1 的少量 ioctl/namespace 行为需回归。
- **Zygisk Next / Vector**：y 用户态方案，与内核版本无关，可复用。
- **LKM（ReSukiSU/BakaSU）**：4.14 上 `MODULE_SIG_FORCE=y` + `HW_KERNEL_STP`(STP 文本保护？) → 基本不可行，不要排期。

---

## 5. 验收里程碑（每步都要有 oracle，且不新增 panic 风险）

| # | 里程碑 | oracle | 失败代价 |
| --- | --- | --- | --- |
| M0 | 版本/构建门禁通过 | 打印 version/config sha/build-id/slide | 无 |
| M1 | slide 正确 | 用 slide 解密 `linux_banner` 字符串（通过 leak，非 kread） | 无 |
| M2 | KernelSnitch 找到自己的 mm | 输出 mm_struct 地址，与 5.10 的统计分布一致 | 无 |
| M3 | 捕获审计通过 | `tp_page_audit_captured`：sent alloc ≥1 | 无（干净 abort） |
| M4 | 任意写成立 | `WRITE_OFF = sysctl_perf_event_paranoid(0x2d1a5f4)`，读 /proc/sys/kernel/perf_event_paranoid 变化 | 未命中会 panic（同 5.10） |
| M5 | fops 劫持成立 | `configfs pre-read ret>0` | 同上 |
| M6 | kRead 成立 | 读 `linux_banner`（**注意 HARDENED_USERCOPY：只读数据区，不读 text/cfijt**） | panic |
| M7 | uid=0 | 落盘 `id` 输出 owner=root | — |
| M8 | permissive（可选） | `sel_write_enforce` 侧观测 / 读 /data/system | — |

---

## 6. 硬约束与风险清单（4.14 特有）

1. `PANIC_ON_OOPS=1, PANIC_TIMEOUT=5` ⇒ **同 boot 只有一次机会**，必须保留 5.10 的 "capture gate / 安全 abort / 不做 lseek 探测 / early restore" 纪律。
2. `HARDENED_USERCOPY` ⇒ configfs 读只对**非 text/非 slab** 的地址安全（5.10 崩在 `0x2620088` 读 text）。`usercopy_bypass` 类开关在 4.14 是 `__ro_after_init`（5.10 NOP 也明确"编译期禁用、不可写"）→ 别指。
3. `DEBUG_SPINLOCK` ⇒ 伪造的每个 `raw_spinlock_t` 都要 `magic=0xdead4ead/owner_cpu=-1/owner=0`；`rt_mutex.wait_lock` 因此占 0x18 而不是 8。
4. `REFCOUNT_FULL` ⇒ cred/task 引用计数只能在 1..0x7fffffff 合法区间内改。
5. `PAN`（`ARM64_PAN`）⇒ 内核不能直接读用户指针；payload 页必须在内核线性映射（skb frag/order-3 页本身就是内核页，没问题）。
6. `HKIP`/`HW_ROOT_SCAN`/`HISI_SELINUX_PROT`/`HW_KERNEL_STP` ⇒ EL2 侧完整性保护在位：
   - 5.10 上曾误判"写 fops 不生效是 HKIP 还原"，最终证明是自己的 lseek 探测触发 CFI failure；4.14 同样先排除自身原因再怀疑 HKIP；
   - `hkip_check_uid_root`/`hkip_check_gid_root`/`hkip_update_xid_root` 说明 HKIP 按 uid/gid 做 root 判定（NOP 表里也有 `HKIP_UID_ROOT_BITS`），拿到 uid=0 之后要注意这条路。
7. 无 `KPROBES` + `MODULE_SIG_FORCE` ⇒ 无 KernelSU、无未签名 KO。
8. `SECURITY_PERF_EVENTS_RESTRICT=y` ⇒ KernelSnitch 的 perf tracepoint 计数权限要现场确认。
9. `HW_SLUB_SANITIZE`/`HW_SLUB_DF`（`DF_BUGON` 关）⇒ slab 侧可能有华为额外校验，`cred_jar` 假 jar 手法（5.10 fk3）需先在 4.14 上验证 `cred_jar` 结构布局。

---

## 7. 待现场取证的 TBD（按优先级）

| 项 | 怎么取 |
| --- | --- |
| `pselect` 栈 stamp 几何 X | 反汇编 4.14 `core_sys_select` / `do_futex` / `futex_lock_pi`（符号已有：`futex_lock_pi` 0x212c24、`do_futex` 0x1db0e54）；或直接在既有 4.14 内核上算 SP 差 |
| `MM_STRUCT_SZ` / `MM_CPU_PARTIAL` | 反汇编 `kmem_cache_create("mm_struct", …)` 或 ARW 后读 `mm_cachep`(0x2fd3a50) |
| tracepoint id（mm_page_alloc/free） | tracefs `events/kmem/*/id`；或 ARW 读 `__tracepoint_mm_page_alloc`(0x2f65440) 的 key |
| `perf_event_paranoid` 默认值 | `/proc/sys/kernel/perf_event_paranoid`（或读 0x2d1a5f4） |
| `pi_top_task` 偏移 | 反汇编 `rt_mutex_setprio.cfi`(0x14be5c) / `task_blocks_on_rt_mutex` 对 0xa90 的引用 |
| `on_rq` 精确位/字段 | `try_to_wake_up` 0x1417f8 附近的 `ldrb [task,#0x76c]/#0x770` 语义，对照 `struct sched_entity` |
| `skb` frag 头偏移（SKB_DATA_DELTA） | 反汇编 `unix_stream_sendmsg` + `alloc_skb_with_frags`（4.14 可能不是 0xe80） |
| SELinux permissive 落点 | 反汇编 `security_compute_av`/`avc_has_perm`（`policydb` 0x3105d80、`avc_cache` 0x30fd0b8）+ `hkip_hvc_dispatch`(0x1dc5e10) |
| `memstart_addr` 运行时值 | ARW 读 0x1e100b0，或 `/proc/iomem`（华为可能屏蔽） |
| 真机 `/proc/version` / build-id / config SHA | 上机第一步就取，用于门禁 |

---

## 8. 本次产出的文件与复现方式

| 文件 | 内容 |
| --- | --- |
| `NOH-AN01-4.14.116-port-plan.md` | 本设计文档 |
| `noh_an01_4.14.116_kallsyms.txt` | 从 `BOOT/kernel` 还原的完整符号表（186,456 条，`TYPE OFFSET NAME`，偏移相对 `_text`） |
| `noh_an01_4.14.116_target.conf` | 关键符号偏移表（可直接喂给 Step 0 的 profile 生成器） |
| `_work/Image.raw` | gzip 解压后的 raw Image（50 MB） |
| `_work/config.txt` | 从 `IKCFG_ST` 解出的内核 config |

**符号提取配方（复现/换镜像用）**

1. `zlib.decompressobj(16+MAX_WBITS).decompress(BOOT/kernel)` → raw Image；
2. `IKCFG_ST` 后 8 字节起 gzip → config；
3. 找 `kallsyms_token_index`（256 个严格递增 u16，起点后 1024 字节处是 `token_table`）；
4. `kallsyms_markers` 是 **u64** 数组（不是 u32），每 256 个符号一个，用来校验 names 解码；
5. `kallsyms_names` 压缩表按 `len` 字节逐条展开（token 膨胀），**尾部有 0 填充，别把填充当符号**（本镜像 0x23944f5→0x2394500 的 11 个 0 就骗过一次计数）；
6. `kallsyms_offsets` 是 s32 单调递增数组（本镜像落在文件 0x2062674 起），**但符号名与偏移数组的索引有固定错位**：本镜像实测 `name[i] ↔ offsets[i+35]`（用「`foo` 是 thunk、`b foo` 的目标必须 == `foo.cfi`」这一不变量，可自动求位移：位移 35 时命中 99.3%，位移 0/±1 只有 2%）。
   用该不变量 + `linux_banner`/`init_task+0x980=="swapper"` 两个内容锚点可确保无误。
7. `_head/_text` 基址由「镜像内 29 万根内核指针的落点区间」反推并做 `linux_banner`/`init_task` 内容校验。
