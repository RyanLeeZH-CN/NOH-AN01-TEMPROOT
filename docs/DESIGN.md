# 架构与实现说明（NOH-AN00 / NOH-AN01 · Kirin 9000 · Linux 4.14.116）

本文档阐述本项目的整体软件架构、各阶段工程设计及关键兼容性细节，供维护与二次开发参考。目标固件的符号地址、结构体偏移与编译配置汇总于 [`TARGET.md`](TARGET.md)，源码编译流程详见 [`BUILDING.md`](BUILDING.md)。

---

## 1. 设计目标与交付形态

**设计目标**：面向华为 Mate 40 Pro（`NOH-AN00` / `NOH-AN01`，Kirin 9000 / `EMUI 11.0.0.192` / Android 10 / Linux `4.14.116`）提供两档 Root 能力：① **临时 Root**（KernelSU 模式，仅驻留于单次启动周期的内存，重启即完全还原，不改动系统分区）；② **永久 Root**（FEC 缺陷镜像方案：原地改写 `system` 分区 89 个 4K 块并清零 FEC 纠错区，结合 Magisk 31.1 live-boot 实现重启后自动生效，客户端支持一键无损还原原厂系统；`vbmeta` 与 dm-verity 哈希树保持原厂，不解锁 Bootloader，不更改 Verified Boot 状态）。完整细节见 [`PERMROOT.md`](PERMROOT.md)。

### 1.1 组件交付形态

| 交付形态 | 入口路径 | 职责说明 |
|---|---|---|
| Android 客户端（推荐） | `kit/KirinSU.apk` | 内嵌运行期所需全部二进制与脚本资产（含永久 Root 的 `assets/fec/`），提供图形化「临时 Root」一键激活（KernelSU 模式）、「进行永久 Root」与「恢复至原版系统」 |
| PC 端调试脚本 | `kit/1-体检.ps1` … `kit/9-收集日志.ps1` | 通过 `adb` 推送并调度 `kit/probe/` 下的分阶段工具，支持环境检查、独立验证与日志采集 |
| 设备端主控程序 | `kit/probe/stage5`（`stage5.c`） | 串联各阶段执行流程并启动后台守护服务，支持通过环境变量切换运行模式 |
| KernelSU 运行期资产 | `kit/ksu/` | 包含 `kernelsu_noh.ko`、签名证书、`su`、`ksud`、管理器安装包及模块挂载脚本 |
| Magisk 兼容模式组件（遗留） | `kit/probe/nohsu`、`kit/probe/magisk_mount` | 命令客户端及基于 `overlayfs` 暴露全局 `/system/bin/su` 的挂载工具（客户端 v5 已移除该选项） |
| 永久 Root 资产 | `kit/permroot/` | FEC 缺陷方案的 89 个定制块/原厂块、28 MB 原厂 FEC 数据（`fec_stock_192.bin`）、`boot.sh`、Magisk 31.1 payload、`apply.sh`/`rollback.sh`；客户端内嵌同一份资产（`assets/fec/`） |

### 1.2 单次启动运行生命周期

```text
冷启动 → （App 或脚本）启动 stage5
        → 阶段1 KASLR slide 泄漏（tracefs 或 PRFM 侧信道）
        → 阶段2 KernelSnitch 泄漏 mm_struct
        → 阶段3/4 页回收 → 悬空 waiter → pselect6 栈伪造 → rb_erase 任意写
        → 阶段5 劫持 ashmem_misc.fops → configfs kRead/kWrite（立即还原全局 fops）
        → 阶段6 pid=0 技巧 + cred 改写 + SELinux permissive（+ AVC 缓存 patch + securebits 清零）
        → fork/exec 得到 uid=0 满能力 root 子进程（自动登记 HKIP 位图）
        → 常驻 root 命令服务（Unix socket）←→ nohsu / su 客户端
        → 可选：Magisk 模式（overlayfs /system/bin/su）或 KernelSU 模式（加载 LKM + 激活模块）
```

**生命周期约束（临时 Root）**：主控流程在**同一启动周期内仅允许成功运行一次**，且关联内存页绑定于常驻进程之上；激活期间常驻进程必须保持存活（终止 `stage5` 或强行停止客户端将导致内核引用失效并触发重启），执行完整重启后系统状态彻底还原。在 KernelSU 模式下，可通过「软重启」（重新执行模块挂载并重启 `zygote`）使新安装的模块即时生效而保留内核态状态。

**永久 Root 生命周期**：不受上述单次启动约束——由定制 `/init.rc` 在每次开机 `on post-fs-data` 阶段自动执行 `/data/adb/noh/boot.sh up` 拉起 Magisk 31.1 live-boot（`magiskd` 与 `/vendor/bin/su`），全程不依赖客户端或 PC；仅在执行客户端 **「恢复至原版系统」**（写回原厂 89 块与原厂 FEC 区）或重刷官方固件后移除。

---

## 2. 各阶段设计与实现机制

### 2.1 运行环境门禁校验（Fail-Closed）

程序启动时首先执行严格的固件一致性核验：检查 `uname -r` 是否等于 `4.14.116`、`/proc/version` 是否包含构建时间戳 `Mon Nov 8 21:19:59 CST 2021`，并比对设备及内核配置特征。任一条件不匹配则立即安全退出。由于目标内核启用了 `CONFIG_PANIC_ON_OOPS=y`，偏移错配将直接引发系统重启而非返回普通错误码，因此**不提供强制跳过校验的选项**。

### 2.2 阶段 1：KASLR slide

slide 满足 2MB 对齐、`< 128GB`（`kaslr_early_init` @ `_text+0x27e9154`：`bswap(seed) & 0x1fffe00000` 或 `0x1fc0000000`），
`image_text = 0xffffff8008080000 + slide`。两条实现，互为回退：

**A. tracefs（shell/脚本路径，约 0.4s，只读）** —— `kit/probe/stage1_slide.c`
- `sched_blocked_reason` 事件的 raw 记录里 `caller`（record+16，u64）就是未格式化的内核代码地址；
  文本 `/trace` 行只给 `caller=name+off/size`（无地址）。记录长 44 字节（4B 头 + 40B 事件），event id=51。
- 配对方法：文本的 `delay` = raw `delay >> 10`，按 `(pid, delay>>10)` 一一配对得到 `(name, off, caller)`。
- 求解：对候选 slide（0, 2MB, …）要求 `caller - link_text - slide - off` 为同一函数内合法偏移，并用一组内置
  已知符号（`worker_thread=0x11e89c`、`rcu_gp_kthread=0x1df024` 等）裁决：候选必须 all-known-OK 且无 known-bad。
- 读完把 `enable=0`、`tracing_on=0` 收尾。

**B. PRFM 预取侧信道（App 域可用，约 6–10s，只读）** —— `stage5.c: leak_slide_prefetch()`
- 背景：App（untrusted_app 域）读不到 tracefs / kallsyms，但可执行 EL0 `prfm` 并用 `cntvct_el0` 计时。
- 对 KIMAGE 窗口 `[0xffffff8000000000, 0xffffffa000000000)` 按 2MB 步长（65536 块）每块 `REPS=4096` 次
  `prfm pldl1keep`，取 `PASSES=3` 的 min。全表 median≈92 ticks，阈值 `median/2`。
- 取**最长连续低值段**（内核镜像已映射且驻留）：实测镜像段 run=20，其余映射段 run≤16。
  首个低块 `B0` → `image_start = B0 - 0x180000`（text_offset=0x80000 的 2MB 块内偏移）→ `slide = image_start - link_text`。
- 质量门限：`10 ≤ run ≤ 40`、`low_cnt ≤ 1200`、`median ≥ 30`，否则重试（最多 6 次，间隔 1.2s）。
- `leak_slide()` 先试 tracefs，失败自动回退 PRFM（`NOH_APP=1` 时直接走 PRFM）。

### 2.3 阶段 2：KernelSnitch 泄漏 `mm_struct`（只读）

- futex 哈希表 = **2048 桶**（`futex_init`：`roundup_pow_of_two(256 * num_possible_cpus)`，8 核）。
  哈希 = 对 `{mm_lo, mm_hi, page_lo, page_hi}` 做 `jhash2(initval=offset) & 2047`（`emuhash.py` 逐指令验证）。
- 原理：不同 key 但同桶的 futex 地址唤醒/操作更慢（遍历整条 bucket 链，~500 ticks vs 空桶 ~0）。
  先在用户态找到同桶 futex 地址，再对线性映射窗口暴力匹配 `mm_struct`（960B stride）。
  身份区必须扫线性映射全窗口：`0xffffffc000000000` 起 255GB（**不要**用 0xffffff8000000000）。
- 产出：`mm_struct` 地址 → 所在 order-3 slab 页基址（32KB 对齐）。
  交叉验证：用泄漏值预测一个新的同桶 futex 地址，唤醒耗时明显变慢。

### 2.4 阶段 3–4：页回收 → 悬空 waiter → 栈伪造 → `rb_erase` 任意写

```text
① KernelSnitch 得到 mm_struct 所在 order-3 页
② 克隆子进程占满 slab（mm_struct: 960B，34 个/slab），每个子进程打开 /proc/<pid>/mem 钉住 mm
③ 关闭/杀死 → SLUB 释放该页 → unix socket SKB 分片页（order-3）回收该页并写入 payload
   payload_base = leaked_page_base - 0xe80 (SKB_DATA_DELTA)；SKB 上限 0x8e80、头 0xe80、frag 页 0x8000
④ futex PI：两次 CMP_REQUEUE_PI（第一次制造 EDEADLK 回滚留悬空 waiter；第二次 takeit 不清 pi_blocked_on）
⑤ pselect6 栈伪造 waiter 字段（4.14 几何）
⑥ sched_setattr(waiter_tid, nice 0→1) → rt_mutex_adjust_prio_chain → rb_erase_cached 写 8 字节
```

**4.14 栈几何（真机 + 反汇编双核对）**：
- syscall 入口 sp `S = stack_top - 0x140`；futex WRPI 等待者的 `rt_mutex_waiter`（0x50B）位于 **`waiter = S - 0x1d0`**。
- pselect6（`nfds=320`，每张位图 0x28B）：`stack_fds = S - 0x210`，即 **`waiter = stack_fds + 0x40`**。
  `in=S-0x210, out=S-0x1e8, ex=S-0x1c0, res_in=S-0x198, res_out=S-0x170, res_ex=S-0x148`。
- 通过三张输入位图 + 输出位图拼接 fake `rt_mutex_waiter`：

| waiter 字段 | 偏移 | 由哪个位图覆盖 | 值 |
|---|---|---|---|
| tree.parent_color | 0x00 | `out[3]` | `fake_fops` |
| tree.rb_right | 0x08 | `out[4]` | 0 |
| pi_tree | 0x18–0x28 | `ex[1..3]` | 0 |
| tree.rb_left | 0x10 | `ex[0]` | 写目标 `target` |
| task | 0x30 | `ex[4]` | `fake_task` |
| lock | 0x38 | `res_in[0]` | `fake_lock` |
| prio | 0x40 | `res_in[1]` | `0x01010182` |
| deadline | 0x48 | `res_in[2]` | 0 |

**`res_in` 当写原语**：`res_in = in 位图 & fd 就绪`，`do_select` 按 word 写入 `stack_fds`。
把 `in[0]=fake_lock`、`in[1]=prio` 的置位 fd 用 `dup2(/dev/null)`（或 epoll，见 §2.6）铺成可读，
内核就会把 `res_in[0]=fake_lock`、`res_in[1]=prio` 写到 waiter+0x38..0x48；且 res_in 会回写用户缓冲，程序可自检。
`max_select_fd` 要求位图里所有置位 fd 都打开 → 先铺 fd 0..319。

**payload 页布局（相对 payload_base）**：

| 偏移 | 对象 | 要点 |
|---|---|---|
| 0x1000 | `fake_fops` | 4.14 `file_operations`，read/write 为 CFI thunk，其余从真实 ashmem_fops 复制 |
| 0x1350 | `fake_lock`（`rt_mutex`） | `wait_lock` 0x00..0x17（DEBUG_SPINLOCK：raw_lock=0, magic `0xdead4ead`@+4, owner_cpu=-1@+8, owner=-1@+0x10）；`waiters.rb_node`(+0x18)=`fake_w0`；`rb_leftmost`(+0x20)=`fake_w0`；`owner`(+0x28)=`fake_task|1` |
| 0x2220 | `fake_w0` | tree.pc=1（黑根）、right=left=0、task=`fake_task`、lock=`fake_lock`、prio=100、deadline=0 |
| 0x3000 | `SCRATCH` | oracle 槽（能被 rb_erase 写入自检） |
| 0x3200 | `fake_task` | usage(0x28)=0x100、prio(0x130)=120、pi_lock(0xa60) 初始化 DEBUG_SPINLOCK、pi_waiters/pi_blocked_on=0 |
| 0x4000 | fake cred（可选参考） | 160B，`init_cred` 克隆 |
| 0x5000 | fake `ebitmap_node`×8（SELinux permissive） | 每 64B：next/maps[6]=0xff/startbit=0,384,…,2688 |

**触发**：`sched_setattr(waiter_tid, policy=0, nice 0→1)`（pi=true，无需特权）。
`FUTEX_LOCK_PI` 轮询的 timeout 必须是 **CLOCK_REALTIME 绝对时间**（4.14 `futex_lock_pi` 用
`hrtimer_init_on_stack(CLOCK_REALTIME, ABS)`；MONOTONIC 会立即 ETIMEDOUT，死锁环不成立）。
触发后必须跑 `pi_cleanup_self()`（合法 PI-futex 阻塞覆盖 pi_blocked_on 再 remove）防悬空指针。

**`rb_erase` 的 8 字节写结果**（实测痕迹）：`SCRATCH` 槽 = `fake_fops`；
`fake_fops+0x08`（llseek 槽）= `target`（collateral）；`waiter` 地址写进 `fake_w0.tree.rb_right`；
`fake_lock.raw_lock` 出现 trylock 痕迹 0x10001；`fake_task.usage` 的 get/put 平衡。

### 2.5 关键坑（阶段 3/4）

- **必须给 prepare/spray 子进程打开 `/proc/<pid>/mem` 钉住 mm**，否则 kill 时 mm 已释放，回收落空。
- 4.14 上**不要用** IPv6 `setsockopt` 覆盖 waiter（实测帧深多算 0x40，只盖到 waiter+0x28）——用 pselect6。
- 同 boot 只能 `sched_setattr` 一次（nice 0→1 只有一次），失败只能等重启重试。
- 干净未命中（`MISMATCH` / `stage5 FAIL`）不会 panic；触发那一刻落进空档才会 panic → 自动重启（约 40–60s 恢复）。

### 2.6 触发竞态优化（决定实际成功率）

1. **拉长 pselect 好窗口**：`waiter->lock`（res_in[0]）由 `do_select` 按 word 顺序写入，写完 lock/prio 后还要处理
   word2..4。把 `in[3]=in[4]=~0`、`out[2]=~0` 对应的 fd 128..319 全部 `dup2` 成同一个**已就绪 epoll fd**
   （每次 poll ~130ns）→ 单次 pselect 从 ~1.7µs 拉长到 **~27µs**，`lock=0` 空档占比从 ~50% 降到 ~3%。
   fd 0..127 保持 `/dev/null`（快速路径）。
2. **相位锁定**：waiter 线程进 pselect 前发布 `g_ps_seq`；主线程自旋等 seq 跳变，用自己 cntvct 忙等 2µs 后
   **立刻** `sched_setattr`（关键：相位等待与 syscall 之间不能有日志/额外系统调用；attr 提前备好）。
3. **回收与发送交错**：每 close 一个 prepare memfd 立刻发 2 个 payload skb（默认共 80 sends / 8 对 socket），
   避免空闲 order-3 页被别的分配抢走；owner/waiter/clean 线程与 stamp fd 在回收前创建，用 futex 门控放行。
4. 实测：最终版冷启动 5/5 PASS，脚本 8 端到端 PASS；竞态失败率从 ~2/3 降到 <20%（验收线）。

### 2.7 阶段 5：fops 劫持 + configfs 内核任意读写

`rb_erase` 的写目标 = `ashmem_misc.fops`（`_text+0x02e65968+0x10` = `_text+0x02e65978`），写入值 = payload 页里的 `fake_fops`。

- **CFI**：fake fops 的每个被调用槽必须落在对应原型的 thunk 区间内，填**符号表里不带 `.cfi` 后缀的 thunk 地址**
  （`.cfi` 是函数体）。4.14 的 `file_operations` 布局**没有** `mmap_supported_flags`：
  `read 0x10`、`write 0x18`、`unlocked_ioctl 0x48`、`mmap 0x58`、`open 0x60`、`flush 0x68`、`release 0x70`。
  `lseek 0x08` 会被 `rb_erase` 的 collateral 覆盖成写目标地址 —— **绝对不要调用 lseek**。
- **劫持判定**：打开 `/dev/ashmem`（此时 open 走 fake 表的真 `ashmem_open` thunk），
  `pread` 读 `linux_banner`（期望 `Linux version 4.14.116…`），并读回 `ashmem_misc.fops == fake_fops`。
  不要用 lseek 探测（会 CFI failure）。
- **立即还原全局 fops**：确认后马上 `kwrite(&ashmem_misc.fops, ashmem_fops)`，私有 fd 仍持有 fake f_op。
- **kRead/kWrite 通道**（configfs 回调 + ashmem 的 `private_data` 缓冲区当作 `configfs_buffer`）：
  - 通过 `ioctl(/dev/ashmem, ASHMEM_SET_NAME)` 按字节写（遇 0 停止）来设置 configfs_buffer 字段：
    `count 0x00, pos 0x08, page 0x10, mutex 0x20, needs_read_fill 0x60, write_in_progress 0x64,
    read_in_progress 0x65, bin_buffer 0x68, bin_buffer_size 0x70, cb_max_size 0x74`；
    blob 下标 = asma 偏移 − 11（0x10→5, 0x20→21, 0x60→85, 0x64→89, 0x65→90, 0x68→93, 0x70→101, 0x74→105）。
    `SET_NAME` 逐字节拷到 `asma+0xb` 且遇 0 停 → 先用全非零值写满，再从高到低对 0 位置发“以该 0 结尾”的 SET_NAME。
  - **读**：`count`（入参长度）/ `page`=目标内核地址 / `needs_read_fill=0` → `pread` 走
    `configfs_read_file → simple_read_from_buffer`。
  - **写**：`bin_buffer`=目标地址 / `bin_buffer_size=0x02020202` / `cb_max_size=0` → `pwrite(fd, data, len, pos)`
    写入 `bin_buffer+pos`（窗口：`base = target & ~0xffffff`，byte3==0 时 `base -= 0x1000000`，要求 `pos+len ≤ 0x02020202`）。
  - **HARDENED_USERCOPY**：`[0x1000, 0x1e10000)` 即内核 text 不能 copy_to_user；slab 对象实测可读（task_struct/cred 等）；
    vmalloc/percpu/页分配放行。读 text 会 abort 崩溃，别读。
  - 持有 payload 页的 reclaim socket **不要 recv/close**，hfd 不要 lseek/close（payload 页释放会导致悬空访问）。

### 2.8 阶段 6：提权与 SELinux permissive

1. **找当前 task**：`__per_cpu_offset` + `__entry_task`（percpu 是页分配，kread 可读）。
2. **HKIP 规则**：`hkip_check_uid_root/xid_root/gid_root` 在 **pid==0 时一律放行**；否则 cred 的 uid/euid/suid/fsuid==0
   或 cap_inheritable/permitted 非 0 会被 SIGKILL（且 pid 位图页受 EL2 保护，直接写会被静默丢弃）。
   `hkip_update_xid_root` 在 `commit_creds` 中通过 hvc 向 EL2 登记合法 root 进程。
3. **pid=0 技巧**：`kwrite(task+0x7b0, 0)` 后直接原地改 cred：
   - 8 个 id 全 0；`cap_inh=0`，`cap_perm/eff/bset=0x7fffffffff`；`security`（SID）先不动；
   - **保留 fsuid/fsgid=2000** 才能写 `/data/local/tmp`（0771 shell:shell，shell 域的 capable(DAC_OVERRIDE) 被 SELinux 拒）。
4. **SELinux permissive（参考 CDY 的 permissive_map 热换思路）**：
   - `policydb+0x1c0` 是 `permissive_map.node`、`+0x1c8` 是 `highbit`。
     在 payload+0x5000 构造 8 个 `ebitmap_node`（64B：next/maps[6]=0xff/startbit），覆盖 type 0..3071，
     `kwrite(permissive_map.node=fake, highbit=3136)`；回读确认（写未被 `HISI_SELINUX_PROT` 丢弃）。
   - **已缓存 AVC 拒绝条目要补标记**（关键坑）：permissive_map 只在 cache miss 时生效。
     遍历 `avc_cache.slots[512]` 的所有 `avc_node`，把 `flags`（+0x1c）`|= 1`（AVD_FLAGS_PERMISSIVE）。
5. **cred->securebits 清零**：shell 原始 cred 的 `securebits`(0x24)=0x2f（含 SECURE_NOROOT），execve 后不会自动提权，
   把新 cred 的 0x24 写 0，exec 后 permitted/effective 满。
6. **fork+exec 得到可用 root shell**：`copy_process → hkip_init_task` 会按子 cred 的 root 形态给**子进程 pid** 登记 HKIP 位图，
   子进程不再是 pid=0 也不会被杀。实测子 shell：`uid=0(root) gid=0(root) context=u:r:shell:s0`、`CapEff=0000007fffffffff`。
7. **保活**：成功路径 `for(;;) sleep(600)`，**绝不退出**（进程退出会释放 payload 页：permissive_map 悬空 + 常伴随重启）。

### 2.9 后台命令守护服务与 `su` 客户端

- **守护服务通信协议**：`stage5` 初始化完成后派生后台守护进程，监听本地流式套接字 `AF_UNIX` `SOCK_STREAM`（路径 `/data/local/tmp/noh_root.sock`，权限 `0666`）。
  - 单次命令模式：接收单行指令后派生 `/system/bin/sh -c` 执行，将标准输入/输出/错误绑定至套接字，并在执行结束时追加 `\n__RC=<n>__\n` 返回状态码。
  - 交互会话模式：收到 `!SHELL` 握手标记后切换为双向流转发模式，支持管道与交互式终端。
  - 进程隔离与环境继承：守护进程忽略 `SIGPIPE` 并调用 `setsid()` 脱离控制终端，`stage5` 主进程同样执行 `setsid()` 以隔离客户端或 `adb` 会话生命周期；派生子进程时**完整继承父进程 `environ`**（若仅保留最小 `PATH`/`HOME`，将导致 LSPosed 的 `lspd` 守护进程在 `app_process` 初始化阶段静默退出）。
  - SELinux 运行模式控制：针对目标内核未开启 `CONFIG_SECURITY_SELINUX_DEVELOP`（`/sys/fs/selinux/enforce` 无写接口、`getenforce` 恒返回 `1`）的限制，守护进程支持内置命令 `__NOH_SELINUX_STATE__` 与 `__NOH_SELINUX_SET__ <0|1>`，通过动态切换 `policydb.permissive_map` 与刷新 `avc_cache` 节点 `AVD_FLAGS_PERMISSIVE` 标志实现 Permissive / Enforcing 往返切换（Enforcing 下仅保留 `shell` 与客户端应用域的 SID 以维持控制套接字连通），并将当前有效模式写入 `/data/local/tmp/.noh_selinux_state`。
- **命令行客户端（`kit/probe/nohsu`）**：兼容标准 `su` 调用约定（支持 `-c "cmd"`、位置参数、标准输入脚本及交互式 REPL），自动解析并剥离尾部的 `__RC=` 标记作为进程退出码返回。Android 客户端亦通过同一套接字完成命令下发、文件部署、安装包更新以及「重启手机」「软重启」调度。

### 2.10 Magisk 兼容模式（遗留备选；客户端 v5 已移除该选项）

后台命令服务就绪后，调用 `magisk_mount <su_path>` 完成全局路径挂载：
1. 调用 `setns(/proc/1/ns/mnt)` 切入 `init` 进程的挂载命名空间，随后执行 `chroot("/proc/1/root")` 与 `chdir("/")` 同步切换文件系统根目录（单纯调用 `setns` 不会自动更新进程 `fs->root`）。
2. 初始化 `/data/adb/magisk` 与 `/data/adb/modules` 目录，并通过 `overlayfs` 覆盖 `/system/bin` 以注入 `su`。由于目标内核不支持以 `/data`（`f2fs`）作为 `overlayfs` 的 `upperdir`（内核返回 `not supported as upperdir`），程序自动回退创建 8 MB 的 `tmpfs` 作为上层可写目录，同时显式设置 `umask(022)` 与 `chmod 0755`（避免继承应用进程的 `077` 掩码导致合并后的 `/system/bin` 权限变为 `0700` 而阻塞普通进程执行）。
3. 校验通过后，全局 `/system/bin/su` 即指向 `nohsu` 客户端副本。

**模式局限性**：该模式仅提供用户态守护转发与路径覆盖，不包含内核态钩子、模块挂载生命周期及图形化授权管理，且受限于 8 MB `tmpfs` 上层空间，因此客户端默认推荐 KernelSU 模式并在切换至此模式时提示上述限制。

### 2.11 KernelSU 模式（临时 Root 路线，App 内「临时 Root」按钮）

**内核模块编译要点**（详见 `kit/ksu/src/build_ksu.sh` 与 `kit/ksu/src/README.md`）：
基于华为开源 Linux `4.14.116`（baltimore）源码树及真机导出的配置头文件（`tools/kgen_noh/`），采用单翻译单元模式直接生成可重定位 ELF：
- **`CONFIG_CFI_CLANG=y`**：由 `extra.inc` 提供 4 KB 页对齐的 `.text.cfi` 段与 `__cfi_check: ret` 桩函数。
- **`CONFIG_MODVERSIONS=y`**：在 `__versions` 段填入单条占位项 `{0, "noh_ksu_dummy"}`，目标内核 `check_version()` 对未携带 CRC 的符号仅输出日志警告并放行。
- **`CONFIG_MODULE_SIG_FORCE=y`**：使用自签 RSA-2048 证书生成 CMS（PKCS#7 / SHA-512，无内嵌证书及签名属性）分离签名，按内核格式追加 12 字节 `struct module_signature` 与 `~Module signature appended~\n` 尾部标识。
- **二进制结构对齐**：`.gnu.linkonce.this_module` 段大小固定为 `0x340`（832 B）以精确匹配目标内核 `struct module` 定义，`vermagic` 为 `4.14.116 SMP preempt mod_unload modversions aarch64`，全部 37 个外部未定义符号均由目标内核 `__ksymtab` 导出。

**加载（stage5，`NOH_KSU=1` 时）**：清 seccomp 后、root daemon 之后：
`keyctl(JOIN_SESSION_KEYRING,"noh_ksu_ring")` → `add_key("asymmetric", cert_der)` →
kread `cred+0x58` 拿 session_keyring → kread `builtin_trusted_keys`(`_text+0x030e4880`) 原值 →
kwrite 替换为 session_keyring → `init_module(ko)` → **立即 kwrite 还原原值**。

**模块运行期关键适配**（`ksu_noh.c`，基于 UAPI v6）：
- **`sucompat` 路径读取修复**：通过 `sys_enter` 跟踪点将目标为 `/system/bin/su` 的执行请求重定向至 `/data/adb/su`。由于 ARM64 Linux 4.14 在 `fork` 时会清除子进程页表项的访问标志位（AF），在原子上下文中调用 `__copy_from_user_inatomic` 读取 `mksh` 子进程冷写时复制（COW）堆页上的路径字符串会返回失败。模块为此引入 `ksu_user_page_kaddr()` 执行无锁页表遍历并经线性映射直接读取物理页（读取路径允许只读 COW 页，写入路径严格限定私有可写页）。
- **加密分区授权列表持久化**（`/data/adb/ksu/.allowlist`，魔数 `0x7f4b5355`、版本 `3`）：
  - 目标设备 `/data` 采用文件级加密（FBE `f2fs`），内核工作队列线程（`kworker`）因缺少用户态会话密钥环，直接打开文件将返回 `-ENOKEY`。
  - 模块在 `module_init` 阶段从 PID 1（`init`）的凭据中获取 `_ses` 会话密钥环引用；执行文件 I/O 前通过 `prepare_creds()` 切换至具备 `uid/gid/fsuid=0`、完整能力集及上述会话密钥环的临时凭据并调用 `override_creds()`，在 `SET_APP_PROFILE` 更新后异步落盘，下次加载模块时自动读回恢复。
- **动态 SID 解析**：因每次启动时 `sidtab` 动态分配安全标识符，模块统一通过 `security_context_to_sid("u:r:shell:s0")` 动态查询，若不存在独立 `su` 域则自动回退至 `shell` 域。

**模块挂载激活与软重启**（`kit/ksu/noh_ksu_modules.sh`）：
- 当无启用模块时直接返回 `NO_ACTIVE_MODULES`；存在启用模块时依次执行 `ksud post-fs-data`、`services` 与 `boot-completed` 三阶段流程。
- **LSPosed 适配**：若检测到 `system_server` 运行于华为方舟（Maple）环境，自动设置 `persist.mygote.ss.disable=1` 并提示执行一次完整重启；在标准 ART 环境下完成 `ksud` 阶段后等待 `lspd` 就绪，触发 `setprop ctl.restart zygote`（最多轮询 3 轮）并核验日志中出现 `sent service to bridge`。
- **Zygisk Next 适配**：完成 `ksud` 阶段后重启 `zygote`，并核验 `zygiskd status` 输出 `zygote_states:3` 与 `inject_state:1`。
- **标准流重定向隔离**：脚本入口执行 `exec </dev/null`，且所有 `ksud` 调用均显式重定向 `</dev/null >/dev/null 2>&1`，防止 `zygiskd` 等后台守护进程继承命令套接字文件描述符而导致客户端等待连接关闭时阻塞。
- **软重启机制**：在不卸载内核模块与后台守护服务的前提下重新运行上述模块挂载流程并重启 `zygote`，使新安装的模块即时生效；当传入 `NOH_NO_ZYGOTE=1` 时仅执行常规模块脚本，将 `zygote` 重启推迟至客户端完成全部文件部署与管理器安装之后。
- **管理器版本选型**：随包分发 v3.1.0（32302，适配 UAPI v6），可完整展示超级用户与模块页面。**UAPI v7 升级与新版管理器适配已停用、不再考虑**：KernelSU 上游自 v3.2.0 后已停止支持 Android 11 及以下设备（本机 Android 10）；`kit/ksu/src/patch_kernelsu_manager.py` 仅作历史留档。

### 2.12 Android 客户端集成（`kit/app/src/com/noh/root/MainActivity.java`）

- **打包资产清单**：`build.sh` 自动从 `../probe` 与 `../ksu` 归集并写入 APK `assets/`，包含 `noh_agent`（即 `stage5`）、`nohsu`、`magisk_mount`、`kernelsu_noh.ko`、`ksu_noh_cert.der`、`ksu_su`、`ksud`、`KernelSU_manager.apk`、`noh_ksu_modules.sh` 及 `noh_softreboot_log.sh`；并自 `../permroot` 归集永久 Root 资产到 `assets/fec/`（`boot.sh`、`magisk_live_boot.sh`、Magisk 31.1 payload 二进制与 assets 脚本、`blk_*.bin`、`stock_blk_*.bin`、`fec_stock.bin`）。
- **永久 Root 集成（KirinSU v5.0.0）**：新增 `MODE_PERM` 与 su 通道（`probeSuChannel()` 探活 `/vendor/bin/su -c id`；`rootCmd()` 自动在 stage5 socket / su 之间切换）；未 Root 主页只有「临时 Root」按钮；临时 Root 卡片显示「临时 Root 正在工作」+「进行永久 Root」（生成并执行 `fec_install.sh`：校验 192 固件与原厂块哈希 → 写 89 块 → 清 FEC 区 → 部署 `/data/adb/noh` → 读回校验）；永久 Root 卡片显示「工作中 · 永久 Root（Magisk）」+「恢复至原版系统」（`fec_restore.sh`：写回原厂 89 块 + `fec_stock.bin` 28 MB → 校验 → 删除 `/data/adb/noh`）。
- **后台代理拉起逻辑**：默认注入环境变量 `NOH_APP=1`（KernelSU 模式额外传入 `NOH_KSU=1`、`NOH_KSU_KO` 与 `NOH_KSU_CERT`），输出重定向至私有目录 `files/noh_agent.log`；客户端轮询日志直至检出 `NOH_ROOT_READY`（KernelSU 模式需同时检出 `NOH_KSU_LOADED`）后判定初始化完成。
- **清 seccomp**（App 域必需）：`task+0x0` flags 清 bit11 `TIF_SECCOMP`（0x800）、`task+0xa28` seccomp.mode=0、`task+0xa30` filter=0；
  否则 mount 等 syscall 直接 SIGSYS。`NOH_APP=1` 跳过依赖 setgroups/chmod 的诊断块。
- **失败分型与自动重试**：客户端在日志检出 `stage5 FAIL` / `stage5 end` 且无不确定状态时，自动重新拉起 `noh_agent`（每次激活最多 3 次尝试，单次超时 120s），避免干净未命中后需要用户手动再点；日志出现 `POISON_SAME_BOOT` 或 `hijack state unconfirmed` 时判定为不可重试，直接提示重启手机。
- **同 boot 毒守卫**：`stage5` 在 `(hijacked && !restored)` 或 `!safe_exit`（将保活）时把当前 `boot_id` 写入日志同目录的 `.noh_ashmem_fops_poison`（App 为 `files/`，脚本为 `/data/local/tmp/`）；下次启动若 `boot_id` 相同则立即输出 `POISON_SAME_BOOT` + `stage5 FAIL` + `stage5 end` 并返回 12，不触碰内核（重启后 `boot_id` 变化自动失效）。
- **界面与交互实现**：采用 Material Design 3（KirinSU v5.0.0，支持跟随系统 / 浅色 / 深色与 4 套 Material You 种子色）、中英双语实时切换、可左右滑动切换的四页签底部导航（主页 / 模块 / 终端 / 设备）、M3 动效与顶栏不定长加载条、目标机型（`NOH-AN00` / `NOH-AN01`）/ EMUI / 内核一致性自动校验与告警、顶栏「关于（内置 GitHub Release 检查更新）/ 语言 / 电源（未激活时置灰）」控制项、模块管理与实用工具箱、快捷终端以及诊断归档导出（激活态调用 `noh_softreboot_log.sh` 生成 `.tgz` 并通过 SAF 保存，未激活态回退导出纯文本）。界面运行日志同步写入 `files/noh_ui.log`（超过 400 KB 自动滚动截断）。
- **生命周期注意事项**：激活后严禁强行停止客户端或终止代理进程；升级客户端 APK 须在冷启动未激活状态下执行，否则覆盖安装时系统终止应用进程将连带引发设备重启。

### 2.13 诊断日志归档（`noh_softreboot_log.sh` / `9-收集日志.ps1`）

采集脚本以只读方式汇总系统与组件状态并打包为 `noh_log_<ts>.tgz`，归档条目依次包括：`00_meta`（`boot_id`、运行时长、SELinux 状态、模块加载状态、守护套接字及 `.ksumod.out` 修改时间）、`01_props`、`02_ps`、`03_ksumod.out`（模块激活与软重启输出）、`04_app`（`noh_agent.log` 与 `noh_ui.log`）、`05_lsposed`、`06_modules`、`07_zygisk`、`08_dmesg`、`09_logcat`、`10_pstore`、`11_root_service` 及 `12_hashes`。

实现注意事项：目标设备 `logd` 偶发读取阻塞，因此采集脚本中对 `logcat` 与 `dumpsys` 均配置了执行超时控制；脚本文件必须保持 LF 换行符（混入 CRLF 将在设备 `mksh` 中执行失败），更新后须同步修改 `9-收集日志.ps1` 内嵌副本并重新打包客户端 APK。


### 2.14 永久 Root（FEC 缺陷镜像 + Magisk 31.1 live-boot）

> 完整工程规范、dm-verity/FEC 反汇编核验、EROFS 块映射与救援通道评估详见 [`PERMROOT.md`](PERMROOT.md)。

- **镜像改动（89 个 4K 块）**：在 `/init.rc` 的 `on post-fs-data` 阶段注入 `exec u:r:shell:s0 root shell -- /system/bin/sh -c "/data/adb/noh/boot.sh up"`（块 2 的 inode/索引与块 4–7 共 4 个压缩块）；向 `plat_sepolicy.cil` 追加 5,888 B 规则（含 `magisk_rules()` 等价规则及 Zygisk Next / LSPosed 所需规则；块 223070 的 inode/索引与块 223489–223570 共 82 个 LZ4HC pcluster）；将目录项 `plat_sepolicy_and_mapping.sha256` 原地改名为 `sha257`（块 221532）；**清零 FEC 纠错区 28,090,368 B**。`vbmeta`、dm-verity 哈希树与 footer 均保持原厂未动。
- **开机引导链路**：被修改块哈希校验失败后，全零 FEC 区无法完成纠错还原，华为内核 `verity_handle_err()` 的 `restart_on_corruption` 分支（`oem_verity_handle_err` 恒返回 0）放行读取 → `init` 调用 `/system/bin/secilc` 现场编译定制 `plat_sepolicy.cil` → `post-fs-data` 以 uid 0 与 `u:r:shell:s0`（宽容域）执行 `/data/adb/noh/boot.sh up` → 包装脚本注入 `MAGISK_INIT_BOOT=1` 后执行 `/data/adb/noh/magisk-adb/magisk_live_boot.sh up` → 拉起 `magiskd`（挂载 `/debug_ramdisk` tmpfs 并暴露 `/vendor/bin/su`）。
- **关键工程约束**：live-boot 路径不执行 `magiskinit`，且目标华为内核运行 `magiskpolicy --live` 会在 `policydb_destroy` 触发内核崩溃，因此全部 Magisk 与模块策略均须在镜像构建期固化进 `plat_sepolicy.cil`；同时将脚本与 payload 部署于持久化目录 `/data/adb/noh/`，避免被系统清理 `/data/local/tmp` 误删。
- **启动后守护（`boot.sh` watcher）**：等待 `sys.boot_completed=1` 后执行 `postboot`（`magisk --boot-complete` 并持久化 `settings.zygisk=0` 让位 Zygisk Next），按包名动态读取 `com.noh.root` 与 `com.topjohnwu.magisk` 的 UID 并写入 `magisk.db` 的 `policies` 表预授权（Magisk v31 `policy` 枚举为 Query=0 / Deny=1 / Allow=2 / Restrict=3），运行诊断日志输出至 `/data/adb/noh/boot.log`。
- **块预算与恢复**：单次开机 `verity_handle_err` 累计容错上限为 100 次，当前占用 89 块（余量 11），首次报错会写入持久 NVE `VMODE=1`，**切勿继续追加改动块**；客户端「恢复至原版系统」可写回原厂 89 块与 28 MB 原厂 FEC 数据（`fec_stock_192.bin`，SHA-256 `2ea32b02…8b18`）并清理 `/data/adb/noh`，实测支持「永久 Root → 恢复原版 → 临时 Root → 永久 Root」完整循环；两版 `11.0.0.192` 官方包载荷逐字节一致，对 `NOH-AN00` 与 `NOH-AN01` 通用。

---

## 3. 硬约束与避坑清单

1. `PANIC_ON_OOPS=1`（5s 重启）：一次错误即重启，**同 boot 只跑一条利用链**；依赖 oracle 干净失败。
2. `CONFIG_DEBUG_SPINLOCK=y`：所有伪造 `raw_spinlock_t` 必须写 `magic=0xdead4ead`、`owner_cpu=-1`、`owner=-1`；
   `rt_mutex.wait_lock` 因此占 0x18B。
3. `HARDENED_USERCOPY=y`：configfs kRead 不能读 kernel text；slab/vmalloc/percpu 实测可读。
4. `CFI_CLANG=y`（非 permissive）：fake fops 只能填 thunk 地址（不带 `.cfi` 后缀），落在对应原型区间内。
5. `ARM64_PAN=y`：payload 页必须在内核线性映射（skb frag/order-3 页本身满足）。
6. `REFCOUNT_FULL=y`：cred/task 的 usage 只能在合法区间（1..0x7fffffff）内改。
7. `MODULE_SIG_FORCE=y` + 无 `KPROBES`：不能加载未签名 KO，必须走 keyring 热换；无内核 kprobe 落脚点。
8. `HISI_SELINUX_PROT` / `HKIP`：policydb 区受 EL2 保护（直接改位图会被静默丢弃，必须用 permissive_map 指针热换 + hvc 登记）；
   pid==0 可绕过 HKIP 检查。
9. `KASLR` 每 boot 随机；线性映射基址 `0xffffffc000000000` 且 `memstart_addr` 每 boot 随机偏移（1GB 粒度）；
   内核镜像在独立 KIMAGE 区（`0xffffff8008080000+slide`），不在线性映射里。
10. 成功后**不能杀持有者进程**（stage5 / agent）、**不能对 hfd 做 lseek/close**、**不能 recv reclaim socket**。
11. 幂等/清理：全局 `ashmem_misc.fops` 劫持后立即还原，只保留私有 fd 的假 f_op；触发后必须 `pi_cleanup_self()`。
12. 失败的两种表现：干净未命中（`MISMATCH`/`stage5 FAIL`，无副作用，可在同 boot 重试 2–3 次）；
    panic → 自动重启（等 40–60s 恢复后重试）。建议干净重启后首次成功率最高。

---

## 4. 验证结论摘要（真机 NOH-AN00 / NOH-AN01 · EMUI 11.0.0.192 · 4.14.116）

- 阶段 1 tracefs slide 泄漏与 PRFM 侧信道在两/三个不同 boot 上结果一致、与已知符号核对通过；
- 阶段 2 KernelSnitch 稳定泄漏 `mm_struct` 并经交叉验证；
- 阶段 3/4 `rb_erase` 任意写真机命中（`ORACLE HIT`），竞态优化后冷启动 5/5 PASS；
- 阶段 5 fops 劫持 + configfs kRead/kWrite + 还原 + 读写自检通过；
- 阶段 6 uid=0 子进程（满能力、SELinux permissive、`u:r:shell:s0`）通过，App 一键 root（两种模式）实测通过；
- KernelSU 模式：`kernelsu_noh` 加载成功、`su`/`ksud` 3.1.0、管理器 v3.1.0 超级用户/模块页正常、名单跨重启恢复、
  LSPosed/Zygisk Next/Device Faker 模块激活与软重启正常。
- 永久 Root（FEC 缺陷镜像 + Magisk 31.1 live-boot）：89 块改写 + FEC 清零，2026-12-30 于 NOH-AN01 `11.0.0.192` 真机写入并多次重启验证；`magiskd` 运行、`/vendor/bin/su` 可用、Zygisk Next 注入成功（`Root: ✅Magisk (31100)`）、LSPosed `lspd` 运行；App 内「恢复至原版系统」实测回到官方原版并可再次「进行永久 Root」；NOH-AN00 的 192 固件（system/boot/vbmeta 逐字节一致）通用。

---

## 5. 后续演进方向

1. ~~**升级模块接口至 UAPI v7**~~（**已停用，不再考虑**）：KernelSU 上游自 v3.2.0 之后已停止支持 Android 11 及以下设备，本机为 Android 10；继续使用 UAPI v6 + KernelSU Manager v3.1.0（32302）。
2. **改进模块构建工程化**：当前采用单翻译单元脚本化编译以规避完整的外部内核构建环境依赖，后续可进一步封装符号检查与自动化回归测试。
3. **继续收敛并发时序窗口**：当前冷启动失手率已压降至 20% 以下，后续可通过自适应采样调参进一步降低高负载场景下的未命中率。
4. **永久 Root 持续维护**：跟踪 `11.0.0.192` 后续固件修订包的块校验基线，按需适配其他固件版本，并将原版还原链路纳入常规回归测试；遗留的 Magisk 兼容模式脚本不再演进。
5. **优化客户端交互细节**：增加激活前的系统状态预检提示，并适当放宽低速或高负载场景下软重启轮询的超时阈值（当前为 15 秒 / 10 秒）以减少误报。
