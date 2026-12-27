# HANDOFF · NOH-AN01 (Kirin 9000, Linux 4.14.116) 内核提权移植

> 交接对象：下一次接手的 agent / 未来的自己。上下文已压缩，**一切以本文件 + `NOH-AN01-Kit/` 里的文件为准**。
> 工作目录：`D:\AI Project`。用户是**非开发者**（只会双击脚本 / 发报告），所有操作要包成一键脚本、用中文说清楚。

---

> **最新增量（2026-12-27 续20，见文末 §0.25）：用户升级华为 WebView 到 12.1.2.326 后，Device Faker 原版 webroot 已可正常显示；按要求彻底删除 WebUI 补丁工具与逻辑 ✅**
> - WebView 已是 `com.huawei.webview 12.1.2.326`；Device Faker 已从 `/data/adb/device_faker_webroot_orig.tgz` 还原为官方原版 webroot（`index.html` 含 `parsed?.theme`、JS 未转译），实测 WebUI 正常打开。
> - 设备清理：删除 `/data/adb/ksu/bin/{webui_patch,esbuild}`、`/data/adb/ksu/device_faker_webroot_chrome78.tgz`、所有模块 webroot 的 `.chrome78_patched`/`_chrome78_polyfill.js`、原备份 tar 与 /data/local/tmp 补丁残留；App files 内旧补丁工具也删除。
> - 代码清理：`noh_ksu_modules.sh` 删除通用/Device Faker 补丁段（只保留模块激活+Zygisk/LSPosed/zygote 重启）；`noh_ksu_deploy.sh`、`8-内核SU模式.ps1`、App `MainActivity.java`、`app/build.sh` 全部移除补丁工具部署；Kit 删除 `ksu/{webui_patch,esbuild_arm64,device_faker_webroot_chrome78.tgz}` 与 `ksu/src/webui_patch.c`。
> - 产物：`NOH-AN01-Kit/NOH-Root.apk` v3.8（versionCode 11，已安装真机，sha256 `45d88a50…`）；`ksu/noh_ksu_modules.sh` 清理后 sha256 `587f2bed…`。当前设备：脚本 8 已 Root、WebView 12.1.2.326、Device Faker GUI 正常、Zygisk Next ✅（zygote_states:3）、LSPosed lspd 运行中。

> **最新增量（2026-12-27 续19，见文末 §0.24）：设备端通用 WebUI Chrome78 补丁工具（esbuild arm64 + webui_patch）✅；Device Faker 原始 webroot 实测自动转译可用 ✅；Zygisk Next 自校验模块自动跳过/恢复 ✅；App v3.7 修复「重启手机」按钮文字截断 ✅**
> - 通用补丁：`webui_patch`（C，静态 50KB）+ `esbuild`（@esbuild/android-arm64 0.28.2，11.5MB）部署到 `/data/adb/ksu/bin/`；`noh_ksu_modules.sh` 自动遍历任意 `/data/adb/modules/*/webroot`，无 `.chrome78_patched` 即转译全部 JS + 内联 HTML 脚本到 Chrome78 并注入 `_chrome78_polyfill.js`；支持 `webui_patches/<id>.tgz` 回退；已实测 Device Faker 原始 webroot 自动补丁（`PATCHED js=30 html_inline=1`，2 个空 CSS 占位 JS 不变）GUI 正常。
> - 注意：`zygisksu` 有模块文件完整性校验，不能改其 webroot（否则自动 disable + `[❌ Module files corrupted]`）；脚本按模块名跳过，已恢复原始 webroot 并移除 disable，实测描述恢复 `[✅mygote, ✅zygote, ✅zygote_secondary, Root: ✅KernelSU (32302), ZL]`、`zygote_states:3`。
> - WebView 未更新：华为 `com.huawei.webview 10.0.0.311` 是系统预装 Android 10 WebView（Chromium 78），EMUI 无 Google WebView/Chrome，普通安装不能替换 provider，故采用设备端通用转译方案。
> - App v3.7（versionCode 10）：状态卡按钮改 10sp + 6dp padding + singleLine + minWidth 58dp + 显式 WRAP_CONTENT，完整显示「重启手机」「软重启」；App/脚本 8/deploy 均内嵌并部署通用补丁工具。
> - 最终脚本 8 PASS：`报告/阶段6_KernelSU_20261227_151620.txt`（`LSPD_RUNNING=11127`、`NEW_SYSTEM_SERVER=13038`、`LSPD_SURVIVED=11127`、`BRIDGE_OK=...15:16:24.89.log`）；Zygisk Next `zygote_states:3`、LSPosed bridge OK、Device Faker GUI OK。
> - 产物：`ksu/webui_patch`（sha256 `734eb6f9…`）、`ksu/esbuild_arm64`（sha256 `84efbbd2…`）、`ksu/noh_ksu_modules.sh`（sha256 `46023af4…`）、`NOH-Root.apk v3.7`（sha256 `de85152f…`）；报告 `报告/阶段6_通用WebUI补丁_按钮修复_20261227.txt`；截图 `阶段6_DeviceFaker_通用补丁_*.png`、`阶段6_KernelSU_按钮修复_*.png`。

> **最新增量（2026-12-27 续18，见文末 §0.23）：Zygisk Next + LSPosed + Device Faker 三模块联调 ✅；Device Faker GUI 白屏修复 ✅；LSPosed lspd 修复 ✅；App v3.5 新增「软重启」按钮 ✅**
> - Device Faker 白屏根因：本机 `com.huawei.webview` 10.0.0.311 是 **Chrome/78.0.3904.108**；Device Faker Vite 前端使用 `||=`/`&&=`/`??`/`?.`/`replaceAll`/`Array.at`/`Object.hasOwn`，SyntaxError 白屏。修复：esbuild `--target=chrome78` 转译 32 个 JS + index.html 内联语法/polyfill，打包 `ksu/device_faker_webroot_chrome78.tgz`，`noh_ksu_modules.sh` 发现未打补丁自动应用；实测 GUI 正常显示（25 个应用/3 模板/4 个 tab）。
> - LSPosed：`lspd` 通过 `app_process` 启动，但 stage5 的 root daemon 之前 execve 只传 `PATH/HOME` 清空了 `ANDROID_ROOT/ANDROID_DATA/BOOTCLASSPATH/DEX2OATBOOTCLASSPATH` → `./lspd --force` 静默返回 0、不创建 `/data/adb/lspd`。修复：`root_daemon_main()` 保留继承 `environ` + setenv PATH/HOME；实测 `LSPD_RUNNING`、`LSPD_SURVIVED`、`BRIDGE_OK`（`sent service to bridge`），system_server ART。
> - 软重启：实测可行。App v3.5（versionCode 8）状态卡新增蓝色「软重启」按钮（KSU 已 Root 时显示）：后台执行 `noh_ksu_modules.sh`（`ksud post-fs-data` 自动把 `modules_update` 移到 `modules` 并执行脚本 → `services` → 等 lspd → `setprop ctl.restart zygote`），LKM/payload/root daemon/lspd 均存活，仅 App UI 被系统关闭，重开自动识别已 Root。用 `modules_update/noh_softmod` 实测：模块被移入 modules、service.sh 标记生成、zygote_states:3、LSPosed 新 bridge OK、root 保留。
> - 产物：`stage5`（110800B，sha256 `149bb110…`）、`noh_ksu_modules.sh`（sha256 `c01e2015…`）、`device_faker_webroot_chrome78.tgz`（sha256 `55452b4e…`）、`NOH-Root.apk v3.5`（sha256 `addded3e…`）；报告 `报告/阶段6_KernelSU_LSPosed_DeviceFaker_软重启_20261227.txt`；截图 `阶段6_DeviceFaker_WebUI_修复_*.png` / `阶段6_WebView指标_Chrome78_*.png` / `阶段6_KernelSU_软重启按钮_*.png`。

> **最新增量（2026-12-27 续17，见文末 §0.22）：安装 Zygisk Next 后 App 卡在“正在部署 /data/adb 与 KernelSU 管理器”修复 ✅；Zygisk Next 自动激活（zygote 重启）✅**
> - 根因：模块脚本调用 `ksud post-fs-data` 启动 `zygiskd daemon`（zn-daemon），它继承了 root 命令 socket 的 fd 0/1/2 不关闭；App 的 `rootCmd` 读 socket 等到 EOF 永远不返回（Thread-5 阻塞 `unix_stream_read_generic`，`/proc/10940/fd/0 -> socket:[75330]`）。
> - 修复：`noh_ksu_modules.sh` 开头 `exec </dev/null`、所有 ksud 调用 `</dev/null >/dev/null 2>&1`；App/脚本 8 再用 `> /data/local/tmp/.ksumod.out 2>&1; cat ...` 彻底隔离 root socket。
> - 同时：`stage5.c` 主进程 `setsid()`、root daemon `signal(SIGPIPE, SIG_IGN)+setsid()`（脱离 App/zygote 进程组）；App 完成部署后对 `NEED_ZYGOTE_RESTART=1` 延迟 `setprop ctl.restart zygote` 激活 Zygisk Next（不再 panic，root socket 存活，重开 App 仍识别已 Root）。
> - 实测：Zygisk Next 1.5.3：`zygote_states:3`、`inject_state:1`、三个 zygote 的 maps 均有 `libzygisk`；脚本 8 与 App v3.4 均 PASS。
> - 产物：`probe/stage5`（110008B，sha256 `88390fa3…`）、`ksu/noh_ksu_modules.sh`（sha1 `c1f82c31…`）、`NOH-Root.apk v3.4`（versionCode 7，sha256 `38544089…`）；报告 `报告/阶段6_KernelSU_ZygiskNext卡住修复_20261227.txt`。

> **最新增量（2026-12-27 续16，见文末 §0.21）：KernelSU 超级用户名单跨重启持久化修复 ✅ + KernelSU 模块每次开机重新激活（参考 CDY）✅**
> - 根因：`ksu_noh.c` 名单只存内核 RAM；`/data/adb/ksu/.allowlist` 从未生成。修复：模块按官方格式（magic `0x7f4b5355`/v3 + `struct app_profile` 序列）在 SET_APP_PROFILE 时写盘、`ksu_noh_init` 时读回。
> - 本机 f2fs/fscrypt：kworker 无 session keyring → `filp_open` 返回 `-ENOKEY(-126)`；且 stage5 加载前 join 了 `noh_ksu_ring`。修复：init 时从 PID 1 cred 取 `_ses` keyring（含 fscrypt key），文件 I/O 用 `override_creds`（uid0+满能力+该 keyring）。
> - 真机实测：授权 MT管理器/Edge 后管理器首页“超级用户 3”；重启后脚本 8 加载日志 `fs keyring from pid1: ... desc=_ses`、`allowlist loaded: 2 profiles ..., 3 uids`，名单自动恢复 3 个；管理器开关 ON/OFF 实时落盘。
> - 新增 `ksu/noh_ksu_modules.sh`（CDY 风格：无模块跳过；普通模块跑 `ksud post-fs-data/services/boot-completed`；LSPosed 走 ART 检查/`persist.mygote.ss.disable=1`/zygote 重启重试/bridge 校验；App 模式 `NOH_NO_ZYGOTE=1`）。已接入 `8-内核SU模式.ps1` 与 `NOH-Root.apk v3.2 (versionCode 5)`。
> - 核对 CDY：LKM 同样不能跨重启常驻（每次重启必须重跑 `cdy_activate`）；CDY 解决的是 `/data/adb/modules` 保留 + 每次激活后 `ksud` 重新生效 + `persist.mygote.ss.disable=1`。NOH 已同样补齐。
> - 产物：`ksu/kernelsu_noh.ko`（298946B，sha256 `dea7ccb3…`）、`ksu/noh_ksu_modules.sh`、`NOH-Root.apk`（sha256 `e5be4862…`）；报告 `报告/阶段6_KernelSU_名单持久化修复_20261227.txt`，截图 `报告/阶段6_KernelSU_名单恢复_*.png`。

> **最新增量（2026-12-27 续7，见文末 §0.12）：阶段 6 突破 — SELinux 全局 permissive + 可用 uid=0 子进程（root shell，CapEff 满）真机成功 ✅**
> 参考用户新增的 `CDY-GhostLock-KernelSU/`（同 4.14.116 Kirin，§17 permissive_map 方案）：
> `policydb.permissive_map` 指向 payload 页里 8 个 fake ebitmap_node（覆盖 type 0..3071），
> 再把已缓存的 AVC 节点 flags 全部打上 AVD_FLAGS_PERMISSIVE（不补这一步已缓存的 capability 拒绝仍生效）；
> 另外清掉 cred->securebits(0x2f→0) 才能让 execve 后保留满能力；fork 子进程由 hkip_init_task 自动登 HKIP 位图。
> 证据 `报告/阶段6_v14_完整root可用_总结_20261227_0557.txt`；一键脚本 `6-阶段6-临时root.ps1`。
>
> **更早增量（2026-12-27 续2，见 §0.7）：阶段 1（KASLR slide）已解决** —— tracefs `sched_blocked_reason` 的
> `per_cpu/cpuN/trace_pipe_raw` 世界可读，raw 记录里 `caller` 字段就是未格式化的内核代码地址；
> 与文本 trace 的 `name+off/size` 配对即可精确算出 slide（2MB 对齐、<128GB、每 boot 随机）。
> 程序 `NOH-AN01-Kit/probe/stage1_slide(.c)`、脚本 `5-阶段1-定位内核基址.ps1`。
> 阶段 5（fops 劫持 + configfs kRead/kWrite）代码已写（`probe/stage5(.c)`），第一次真机运行因 fd 3 细节干净中止（已修），
> 之后设备从 adb 掉线（手机 USB 只剩 MTP+虚拟CD，ADB 接口未出现）→ 需用户解锁/确认 USB 调试后再跑。

---
## 0. 一句话状态

- **目标**：给 `NOH-AN01`（华为 Mate 40 Pro，EMUI 11，内核 4.14.116）做一套基于 CVE-2026-43499（GhostLock，futex-PI `remove_waiter` UAF → `rb_erase` 任意写 → 劫持 `ashmem_misc.fops` → configfs kRW → 提权）的**临时 root**方案，参考 `CVE-2026-43499-NOP/`（5.10 现成三代）与 `NOH-AN00-temp-root-magisk/`（5.10 NOH 完整落地 + `IonStack-HW` 移植补丁）。
- **阶段 0（体检）已完成**，一键脚本已跑通。
- **阶段 1（KASLR slide 定位）未解决**：所有直接泄漏通道被 SELinux 关死；PRFM 侧信道未拿到可靠结论（详见 §4）。**但已更正内存布局**：线性映射基址是 `0xffffffc000000000`（不是 `0xffffff8000000000`），且 `memstart_addr` 每次开机被随机负偏移；kernel image 在 `0xffffff8008080000+slide` 的独立 KIMAGE 区，不在线性映射里（§3.1）。
- **阶段 2（KernelSnitch mm_struct 泄漏）已打通（只读）**：修正 futex 桶数 2048 + 扫描线性映射全 255GB 后，真机稳定泄漏 `mm_struct` 并交叉验证；脚本 `3-阶段2-泄漏内核地址.ps1`（§3.9）。
- **阶段 3–4**（页回收、waiter 栈伪造、rb_erase 写）静态分析已完成，关键原语已定：IPv6 `setsockopt(MCAST_*_SOURCE, 0x108)` 可整段覆盖 waiter（waiter=buffer+0xa0）；4.14 rt_mutex owner 偏移是 0x28；代码待写（测试设备可直接测试、失败重启即可，§3.10）。
- **阶段 5–6**（fops 劫持、提权）未开始，依赖 KASLR slide。
- **设备性质（用户 2026-12-27 确认）：这是用户的测试设备，可以随意测试、随意重启，不需要每次征得同意。** 重启后 adb 等 `authorizing → device`（约 60 秒）即可继续；每 boot 的 `memstart_addr`/KASLR 重新随机，需重跑阶段 2 获取新地址。
- 手机已重启过一次（用户手动），重启后 adb 恢复。设备序列号 `2FD0221427000230`。
- 已按用户要求忽略 `Project 2 DO NOT USE/`（别的项目），以后也不要引用/修改它；以本文件 + `NOH-AN01-Kit/` 为准。

### 0.5 本轮（2026-12-27）最重要增量（下次先看这里）
1. **线性映射基址改正**：是 `0xffffffc000000000`（256GB 窗口到 `0xffffffffffffffff`），不是 `0xffffff8000000000`；`__va(phys) = (phys - memstart_addr) | 0xffffffc000000000`（证据 0xd420c / 0xde0c4 / 0xd188c）。kernel image 在独立 KIMAGE 区 `0xffffff8008080000+slide`，不在线性映射。
2. **`memstart_addr` 每 boot 随机负偏移**：`memstart_offset_seed`（0x297c3bc，16-bit）由 kaslr_early_init 写入，`arm64_memblock_init`（0x27e9b64..0x27e9bc0）把 `memstart_addr` 减去 `((slots*seed16)<<14)&0xffffffffc0000000`（1GB 粒度，slots=(256GB-memblock_span)>>30）。本 boot 观测线性映射滑到窗口内约 **+114GB**。
3. **futex 哈希表 = 2048 桶**（futex_init 0x28064f8，8 核）——旧文档的 256 是错的；哈希=对 `{mm_lo,mm_hi,page_lo,page_hi}` 做 jhash2(initval=offset) 再 `&2047`，已用指令级模拟核对。
4. **阶段 2 已通（只读）**：`probe/stage2_ks` 真机找到 7 个同桶 futex 地址并泄漏 `mm_struct`（例 `0xffffffdc8145bc00` / `0xffffffdc8145b0c0` / `0xffffffdc8145fbc0`，slab 页 `0xffffffdc81458000`）；用泄漏 mm 预测新同桶地址并实测 ~460 ticks，交叉验证通过。脚本 `NOH-AN01-Kit/3-阶段2-泄漏内核地址.ps1` 已实测跑通。
5. **阶段 3–4 栈伪造原语定为 IPv6 setsockopt**：`setsockopt(AF_INET6 UDP, IPPROTO_IPV6, optname=43/44/46/47, buf, 0x108)` → `do_ipv6_setsockopt` 0x1c6eb1c 拷贝 0x108 到 sp+0x30；waiter = buffer+0xa0，覆盖整个 0x50 waiter；让 buffer+8 != 10 可在 copy 后干净返回。旧的 pselect6 方案 X=0x40 少 8 字节，写不到 lock 字段。
6. **rt_mutex 偏移改正**：owner 0x28、waiters.rb_node 0x18、rb_leftmost 0x20；wait_lock 0x00..0x17（DEBUG_SPINLOCK magic 0xdead4ead @+4、owner_cpu -1 @+8、owner -1 @+0x10）。
7. **未做/未验证**：阶段 3/4 代码还没写、也没在手机上执行任何写内核动作；手机本轮未重启。

---

## 1. 设备 / 内核事实（已实测）

| 项 | 值 |
|---|---|
| 机型 | `NOH-AN01`（ro.product.model / ro.product.name） |
| 系统 | `NOH-AN01 11.0.0.192(C00E171R11P1)`，Android 10 (SDK 29)，安全补丁 2020-11-01 |
| 内核 | `Linux version 4.14.116 (android@localhost) (clang 9.0.3 …) #1 SMP PREEMPT Mon Nov 8 21:19:59 CST 2021` |
| `/proc/config.gz` sha256 | `005f32812e59a6f34fa1ab516d061926c74ff13d879a5f27c0369632e7031f2c`（40,425 字节） |
| shell | `uid=2000(shell)`，SELinux `u:r:shell:s0`，Enforcing |
| 内存 | MemTotal 7,613,880 kB；CPU 8 核；页 4096 |
| `perf_event_paranoid` | **3**（所有 perf_event_open 返回 EACCES） |
| adb | `adb.exe`（C:\Windows\system32\adb.exe），serial `2FD0221427000230` |
| 重启前 uptime | 之后重启过；重启不改变任何已确认事实 |

### 1.1 已确认关闭的泄漏面（别重复试）
`/proc/kallsyms`、`/proc/iomem`、`/proc/kmsg`、`/dev/kmsg`、`syslog(2)`、`bpf()`、`/proc/kpageflags`、`/proc/kpagecount`、`/proc/keys`、`/proc/sched_debug`、`/proc/timer_list`（0400）、`/proc/self/stack`、`/proc/sys/kernel/{kptr_restrict,dmesg_restrict,unprivileged_bpf_disabled}`、`/proc/buddyinfo`、`/proc/pagetypeinfo`、`/proc/vmstat`、`/sys/kernel/slab/*/*`、`/proc/device-tree/*`、`/sys/firmware/fdt`、tracefs 的 `events/*/id`、`events/enable`、`/proc/net/packet|netlink` 的 sk 地址被抹零、`/proc/modules` 地址 0。
可读但无用：`/proc/zoneinfo`、`/proc/slabinfo`、`/proc/modules`(名字)、`/sys/kernel/debug/tracing/{trace,trace_marker,tracing_on}`（trace 行**无 ip/无地址**）、`/proc/self/stat|syscall`。

### 1.2 仍被阻塞、可能值得再想的路
- 未初始化内存/内核打印泄漏（syscall 未初始化字段、华为私有 `/dev/*` 驱动节点，`/dev` 下节点很多）。
- DT `kaslr-seed` 读不到（SELinux）。

---

## 2. 目录地图

```
D:\AI Project\
├─ HANDOFF.md                      ← 本文件
├─ NOH-AN01-4.14.116-port-plan.md  ← 首轮设计文档（三仓库分析 + 4.14 移植设计 + 偏移/结构表 + 提取配方）
├─ noh_an01_4.14.116_kallsyms.txt  ← 从 BOOT/kernel 还原的全量符号表（186,456 条：TYPE OFFSET NAME，相对 _text）
├─ noh_an01_4.14.116_target.conf   ← 关键符号偏移表（同 Kit\dev 里一份）
├─ BOOT\                           ← 目标内核镜像（kernel=gzip 19MB / dtb / ramdisk.img 62B / info.txt）
├─ CVE-2026-43499-NOP\             ← 5.10 三代 exploit（profile 化，jer_heap + kernelsnitch；含 NOH-AN01-5.10.43-202C00 profile）
├─ NOH-AN00-temp-root-magisk\      ← 5.10 NOH 完整落地记录（HANDOFF.md 1164 行 + IonStack-HW + 移植补丁）
├─ _work\                          ← 中间产物：Image.raw(50MB 解压镜像)、config.txt、syms*.pkl、leaktest.c、sysscan.c…
└─ NOH-AN01-Kit\                   ← 交付给用户的工具包（他以后主要用这个）
   ├─ 1-体检.ps1                   ← 一键体检（跑通）
   ├─ 2-扫描内核地址.ps1           ← 可选：扫 256GB 页表层级（阶段1旧实验）
   ├─ 3-阶段2-泄漏内核地址.ps1     ← ✅阶段2一键只读脚本（跑通，结果落 报告\阶段2_KernelSnitch_*.txt）
   ├─ 说明.md                      ← 给用户的说明+进度（含全部进展文字版）
   ├─ dev\target_pack.h            ← 4.14 目标参数包（C 宏，偏移/结构/CFI thunk，勿改数值）
   ├─ dev\noh_an01_4.14.116_target.conf / *_kallsyms.txt
   ├─ dev\build.ps1                ← 用 zig 重编译 probe
   ├─ probe\probe(.c)              ← 体检程序（aarch64-musl 静态）
   ├─ probe\stage1_*.c / 无后缀    ← 阶段 1 实验程序（prefetch/levels/norm/hot/dump/fine/scan…）
   ├─ probe\stage2_ks.c / stage2_ks ← ✅阶段2 KernelSnitch 主程序（已编译、真机跑通）
   ├─ probe\stage2_diag.c / stage2_verify.c ← 侧信道计时诊断/交叉验证程序
   ├─ probe\ks\{kernelsnitch.h,futex_hash.h,utils.h,timeutils.h} ← KernelSnitch 头文件拷贝（本地已改：APPENDED_FUTEXES=2048、futex_hash_table_size=2048）
   └─ 报告\                        ← 所有扫描原始数据（阶段1 + 阶段2_KernelSnitch_*.txt / stage2_*.txt）
```

### 2.1 工具链（本机）
- 交叉编译：**zig**（pip 装的 `ziglang`）
  `C:\Users\25130\AppData\Local\Programs\Python\Python313\Lib\site-packages\ziglang\zig.exe`
  编译命令：`<zig> cc -target aarch64-linux-musl -static -Os -o <out> <src> [pthread 则加 -pthread]`
  （没有 gcc/objdump/capstone 之外的逆向工具；capstone 已 `pip install capstone`，可用 Python 反汇编 Image.raw）
- 本轮新增反汇编小工具在 `_work\`：`disas.py`（capstone 逐指令，file offset = 符号相对 `_text` 偏移）、`symfind.py`（地址找最近符号）、`emuhash.py`（逐指令模拟 hash_futex），还有 `jtest.c/jcollide.c`。
- 阶段2 编译命令示例：`<zig> cc -target aarch64-linux-musl -static -Os -pthread -o stage2_ks stage2_ks.c`（在 `NOH-AN01-Kit\probe` 下，include 用 `probe\ks\...`）。
- `adb push <bin> /data/local/tmp/x; adb shell "chmod 755 /data/local/tmp/x; /data/local/tmp/x"`。
- PowerShell 坑：`adb shell "… $var …"` 里的 `$` 会被 PowerShell 吃；要把 shell 脚本写成文件 push 上去跑（`_work\scan*.sh`、`fine1.sh`）。

---

## 3. 已还原的内核参数（4.14.116，全部相对 `_text`，链接基址 `0xffffff8008080000`）

完整表见 `noh_an01_4.14.116_kallsyms.txt` 与 `NOH-AN01-Kit\dev\target_pack.h`。要点：

### 3.1 镜像/地址（2026-12-27 更正：线性映射基址/镜像别名）
- `_head=_text=0`，`_stext=0x1000`，`_etext=0x1e10000`，`__start_rodata=0x1e14000`，`__end_rodata=0x27cf000`，`image_size=0x34d8000`，`text_offset=0x80000`，`VA_BITS=39`，`CONFIG_RANDOMIZE_BASE=y`。
- 链接基址 **`0xffffff8008080000`**；`KIMAGE_VADDR=0xffffff8008000000`；`MODULES_VADDR=VA_START=0xffffff8000000000`，`MODULES_VSIZE=128MB`（KIMAGE_VADDR = MODULES_END）。
- **更正：线性映射基址是 `0xffffffc000000000`（不是 `0xffffff8000000000`）**，窗口 256GB：`[0xffffffc000000000, 0xffffffffffffffff]`。反汇编证据：
  - `smp_spin_table_cpu_prepare.cfi+0x94` (`0xd420c`): `ldr x8,[memstart_addr]; sub x8,x0,x8; orr x19,x8,#0xffffffc000000000`
  - `__swiotlb_map_page.cfi+0x48` (`0xde0c4`): 同样 `(phys - memstart_addr) | 0xffffffc000000000`
  - `__apply_alternatives` (`0xd188c`): 先 `x8 = image_addr - kimage_voffset - memstart_addr`，再 `orr x2,x8,#0xffffffc000000000`
  - 所以 `__va(phys) = (phys - memstart_addr) | 0xffffffc000000000`。
- **更正：内核镜像不在线性映射窗口里**。`KIMAGE_VADDR=0xffffff8008000000` 是 KIMAGE 区（模块区上方，低于线性映射基址 256GB）。镜像两套地址：
  - 执行/符号基址：`image_va = 0xffffff8008080000 + slide`
  - 物理：`phys = image_va - kimage_voffset`（`kimage_voffset` @ `0x1e100c8`）
  - 线性别名：`(phys - memstart_addr) | 0xffffffc000000000`
- **`memstart_addr` (`0x1e100b0`) 每次开机被随机化（负偏移）**：`kaslr_early_init` 把 KASLR 种子变换后写 `memstart_offset_seed` (`0x297c3bc`, 16-bit)；`arm64_memblock_init` (`0x27e9b64..0x27e9bc0`) 执行
  `memstart_addr = round_down(memblock_start_of_DRAM(),1GB) - (((slots * seed16) << 14) & 0xffffffffc0000000)`，
  其中 `slots = ((256GB - (last_region_end - first_region_base)) >> 30)`（1GB 粒度）。本次 boot 的实测线性映射里 slab 页在窗口内偏移约 **114GB**，即 `memstart_addr` 为约 `-114.x GB`。
  - 注意：`memstart_offset_seed` 来自种子低 16 位，而 kernel slide 用的是 `bswap(seed)` 的 bits 21..40 / 30..38（`kaslr_early_init` 0x27e93ac..0x27e941c），两者不重叠；**线性映射偏移不能直接推出 kernel slide**。

### 3.2 关键符号（相对 `_text`）

> 更正 `FUTEX_HASH_BUCKETS`：`futex_init` 实际用 **2048**（见 §3.9）。
```
ashmem_misc      0x02e65968   (+0x10 = .fops → 0x02e65978；minor=0xFF 已核)
ashmem_fops      0x01f4ad68
ashmem_open      0x01ddee48   .cfi 0x010ae83c
ashmem_release   0x01ddee4c   .cfi 0x010ae8d0
ashmem_ioctl     0x01dd20f4   .cfi 0x010adba4
ashmem_mmap      0x01dd2334   .cfi 0x010ae654
ashmem_llseek    0x01dcf754   .cfi 0x010ad89c
ashmem_read_iter 0x01dd1f14   .cfi 0x010ada28
configfs_read_file      0x01ddd384  .cfi 0x004b0bf4
futex_hashsize          0x02d1a050  (运行时 2048)
futex_queues            0x02d1a060
memstart_offset_seed    0x0297c3bc
configfs_read_bin_file  0x01ddd388  .cfi 0x004b1440
configfs_write_bin_file 0x01dde4e8  .cfi 0x004b17a4
noop_llseek      0x01dcf6f0   .cfi 0x003c1334
init_task        0x02d2b580   init_cred 0x02d3cd48   init_user_ns 0x02d3b050
init_nsproxy     0x02d3cb80   init_pid_ns 0x02d3bf38 init_uts_ns 0x02d2b360 init_mm 0x02d66cd8
cred_jar 0x02fd4958  root_task_group 0x02fd6a40  task_struct_cachep 0x02fd3a58  mm_cachep 0x02fd3a50
kptr_restrict 0x02d2aaf8  dmesg_restrict 0x02d48600  sysctl_perf_event_paranoid 0x02d1a5f4（=3）
core_pattern 0x02d74770  panic_on_warn 0x02d19ef0  randomize_va_space 0x02d1a6d8
__per_cpu_offset 0x02d1a690  __cpu_possible_mask 0x02d19ef8  __cpu_online_mask 0x02d19f08
mem_section 0x030e68c0  max_pfn 0x030e4df0  memstart_addr 0x01e100b0
policydb 0x03105d80  avc_cache 0x030fd0b8  ss_initialized 0x02d000a0  selinux_enabled 0x01e11240
sel_read_enforce 0x01ddd3e4 (body 0x727560)   [4.14 没有 selinux_state]
hkip_hvc(=hvc2/3/4 同址) 0x01df1480  hkip_hvc_dispatch 0x01dc5e10  hkip_update_xid_root 0x01dc5e20
root_scan_pause 0x01db60f0   hkip_register_ro/rowm 也在（见完整表）
remove_waiter 0x001acf90  rt_mutex_adjust_prio_chain 0x001ad2f8  task_blocks_on_rt_mutex 0x001acb48
try_to_take_rt_mutex 0x001ac8c8  mark_wakeup_next_waiter 0x001ac678
futex_lock_pi 0x00212c24  futex_requeue 0x00211634  do_futex 0x01db0e54  hash_futex 0x0020d7fc
try_to_wake_up 0x001414cc  __schedule 0x01df96d8  finish_task_switch 0x00140de4  set_task_cpu 0x01db1c60
commit_creds 0x01db5818(body 0x0012bb94)  prepare_creds 0x01db0098  copy_process 0x000eb08c
__tracepoint_mm_page_alloc 0x02f65440  __tracepoint_mm_page_free 0x02f653c8
__check_object_size 0x01db2a34   sys_call_table 0x01e22000   kaslr_early_init 0x027e9154
vectors 0x2000  el0_svc 0x3b80  sys_getpid.cfi 0x00111cc4 (thunk 0x1dc786c)  sys_getppid.cfi 0x00111e10
linux_banner 0x01e216b1  loop: loggers 0x02d1f618  sysctl_bootid 0x031346e4
```

### 3.3 结构偏移（反汇编验证）
- **task_struct**：state 0x18；usage 0x28；prio 0x130；deadline 源 0x580；nr_cpus_allowed 0x644；cpus_ptr 0x648；tasks 0x6b0；**mm 0x700**（`get_futex_key` 0x20e404 / `get_task_mm` 0xe9d40）；pid 0x7b0；real_cred 0x970；cred 0x978；comm 0x980；pi_lock 0xa60；pi_waiters.rb_node 0xa80 / rb_leftmost 0xa88；pi_top_task ≈0xa90(未验)；pi_blocked_on 0xa98；on_rq 疑似字节 0x76c/0x770（未验）。
- **rt_mutex**：wait_lock 0x00..0x17（**DEBUG_SPINLOCK 撑到 0x18 字节；magic 0xdead4ead @+4、owner_cpu -1 @+8、owner -1 @+0x10 必填**）；waiters.rb_node 0x18；waiters.rb_leftmost 0x20；**owner 0x28**（不是 0x20；证据：`try_to_take_rt_mutex` 0x1ac8e8 `cmpxchg [lock+0x28]`、`task_blocks_on_rt_mutex` 0x1acb64 `ldr x8,[lock+0x28]`、`remove_waiter` 0x1acfa4/[0x1acfb4]）。
- **rt_mutex_waiter**：size **0x50**（无 wake_state / ww_ctx）：tree 0x00，pi_tree 0x18，task 0x30，lock 0x38，prio 0x40，deadline 0x48。
- **configfs_buffer**：page 0x10，mutex 0x20，needs_read_fill 0x60，write_in_progress 0x64，read_in_progress 0x65，bin_buffer 0x68，bin_buffer_size 0x70，cb_max_size 0x74（与 5.10 NOH 一致）。
- **file**：f_op 0x28，private_data 0x118，f_flags 0x58，f_mode 0x5c。
- **file_operations（4.14 标准）**：owner 0，llseek 8，read 0x10，write 0x18，read_iter 0x20，write_iter 0x28，poll 0x40，unlocked_ioctl 0x48，compat_ioctl 0x50，mmap 0x58，open 0x68，flush 0x70，release 0x78，splice_read 0xc0，show_fdinfo 0xd8（**本内核 ashmem 无 show_fdinfo**）。
- **cred**：usage 0，uid 0x04…fsgid 0x20，caps 0x28/0x30/0x38/0x40/0x48，security 0x78，user_ns 0x88；size 0xc0。
- **CFI（关键）**：4.14 是「**thunk + 调用点范围校验**」：`__vfs_read` 校验目标落在 `[0x1ddd2a0, +0xdc*4)`；`vfs_llseek` 校验 `[0x1dcf6dc, +0x24*4)`。**fake fops 里必须填符号表里不带 `.cfi` 的 thunk 地址**（`.cfi` 是函数体）。

### 3.4 config 要点
`CFI_CLANG=y`(非 permissive)、`LTO_CLANG=y`、`RANDOMIZE_BASE=y`、`VA_BITS=39`、`ARM64_PAN=y`、`UNMAP_KERNEL_AT_EL0`(KPTI) **未开**、`VMAP_STACK` 未开、`HARDENED_USERCOPY=y`、`PANIC_ON_OOPS=1`(5s)、`DEBUG_SPINLOCK=y`、`REFCOUNT_FULL=y`、`SLUB + SLAB_FREELIST_RANDOM`（无 HARDENED）、`KALLSYMS_ALL=y`、`FUTEX_PI=y`、`KPROBES=n`、`MODULE_SIG_FORCE=y`(含 SHA512)、`SECURITY_SELINUX_DEVELOP=n`、`HISI_SELINUX_PROT=y`(8MB)、`HKIP_ATKINFO/HW_ROOT_SCAN/HW_KERNEL_STP/HISI_SECUREC=y`、`SECURITY_PERF_EVENTS_RESTRICT=y`、`BASE_SMALL=0`（futex 哈希桶实际 2048：256×8核）、`THREAD_SIZE=16KB`(栈 4 页，热页扫里看到过 4 页一组)。

### 3.5 运行时实测值（/proc/slabinfo）
`mm_struct 960B / 34 个/slab / 8 页(order 3)`；`cred_jar 192B`；`task_struct 4224B`；`kmalloc-2k objsize 2048`。
（`MM_CPU_PARTIAL` 未定：slub 规则对 960B 给 26，JER 用 13，需读 `mm_cachep->cpu_partial` 确认。）

---

## 3.9 阶段 2 KernelSnitch（已完成，只读）
- **futex 哈希表 = 2048 桶**（反汇编 `futex_init` 0x28064f8：`roundup_pow_of_two(256 * num_possible_cpus)`，8 核 → 2048；`alloc_large_system_hash` 输出 `hashshift=11`；`hash_futex` 0x20d7fc 用 `[0x2d1a050]-1` 掩码）。旧写的 256 桶是错的，`target_pack.h` 的 `FUTEX_HASH_BUCKETS` 也需改 2048。
- 哈希公式：对 key 的 4 个 u32（`{mm_lo,mm_hi,addr_page_lo,addr_page_hi}`）做 `jhash2(..., initval=offset)`，再 `&2047`；用 capstone 逐指令模拟 0x20d7fc..0x20d8dc 与标准 C jhash2 输出一致。
- **KernelSnitch 身份区必须扫线性映射全窗口 `[0xffffffc000000000, 0xffffffffffffffff)`**（用 0xffffffc000000000..0xffffffffc0000000 即 255GB 也可；旧的 `[0xffffff8000000000,0xffffffc000000000)` 扫不到 mm_struct）。
- 实测 `probe/stage2_ks` 在手机上：找到 7 个真实同桶 futex 地址（FUTEX 测时 ~575 ticks），再暴力匹配出 `mm_struct`：
  - 例：`mm=0xffffffdc8145bc00`（另一轮 `0xffffffdc8145b0c0`），order-3 slab 页基址 `0xffffffdc81458000`，对象号 16/13（960B stride，32KB 对齐）。
  - 交叉验证：用泄漏 mm 预测新的“同桶”用户 futex 地址，实测 FUTEX_WAKE 延迟 ~460 ticks，模型空桶地址为 0 → 泄漏值与内核真实哈希一致。
  - 坑：`FUTEX_WAKE_PRIVATE` val=0 对**同 key** waiter 每次唤醒 1 个（`__measure` 测目标地址本身会把 waiter 掉空、延迟反而低 ~25）；不同 key 同桶地址遍历整条 bucket 链（~500 ticks）→ 侧信道信号来自“不同 key 同桶”。
- 文件：`probe/stage2_ks.c`、`stage2_diag.c`、`stage2_verify.c`、`probe/ks/*`（本地改：APPENDED_FUTEXES=2048、futex_hash_table_size=2048、IDENTITY 范围修正）；一键脚本 `NOH-AN01-Kit/3-阶段2-泄漏内核地址.ps1`；数据 `报告/stage2_*.txt`。

### 3.10 阶段 3–4 栈伪造与 rb_erase 写（静态分析完成，代码待写）
- WRPI waiter 位置（4.14）：`do_futex` sp = S-0x2a0（SyS_futex 帧 0xa0 + do_futex 帧 0x200），WAIT_REQUEUE_PI 局部 rt_waiter 在 `sp_do+0xd0` ⇒ **waiter = S-0x1d0**（S=SyS入口sp）。
- pselect6 栈布局：core_sys_select 的 stack_fds 在 `S-0x210`（SyS_pselect6 0xa0 + core 0x1c0 + 0x50），waiter 相对 stack_fds 偏移 **X=0x40**（5.10 是 0x30）。3 个输入位图只有 120 字节 → 只能控制到 waiter+0x37，**锁指针 waiter+0x38 刚好够不到**（try/catch: res_in 输出在 block+120 但 core 会先 memset 且 do_select 只在 retval>0 返回，不能停住）。
- **可用的整 waiter 二进制拷贝原语**：`setsockopt(fd(AF_INET6, SOCK_DGRAM), IPPROTO_IPV6=41, optname=43(MCAST_BLOCK_SOURCE)/44/46/47, buf, 0x108)`。
  - 调用链：SyS_setsockopt 帧 0x60 → udpv6_setsockopt 帧 0x40 → do_ipv6_setsockopt（push 0x60+sub 0x1a0=0x200）
  - 在 `do_ipv6_setsockopt` 0x1c6eb1c 处 `copy_from_user(sp+0x30, user, 0x108)`；buffer 起点 S-0x270，**waiter = buffer+0xa0**，正好覆盖整个 waiter 0x00..0x4f（含 lock/prio/deadline）。
  - 拷贝后立即检查 `ldrh [sp+0x38]`（buffer+8，waiter 之前）是否 == AF_INET6(10)；让 buffer+8 != 10 可走 0x1c6f9a8 干净返回 EADDRNOTAVAIL，后续无任何写入覆盖 waiter（已扫描 do_ipv6_setsockopt 全函数：无 [sp,0xc0..0x140] 的 store）。
  - 注意 IPv6 选项 43/44/46/47 是 MCAST_BLOCK/UNBLOCK_SOURCE / JOIN/LEAVE_SOURCE_GROUP；`group_source_req` 大小正好 0x108；不做权限检查即可到达 copy（失败在 copy 后的地址校验）。
- 其他确认不可行/不理想：
  - `ioctl(/dev/ashmem, ASHMEM_SET_NAME=0x41007701)` 到 ashmem_ioctl 的 buffer 也是 `S-0x270`（SyS_ioctl 0x60 + do_vfs_ioctl 0xa0 + ashmem_ioctl 0x180，sp+0x10），但 `strncpy_from_user` 遇到 0x00 会停，waiter 的 tree_right=0 会截断 → 不能单靠它写二进制/零。
  - `/dev/sop_unprivileged`（10,101, r--）的 `sop_ioctl_unprivileged` 帧 0x190、copy 0x120 到 sp+0（深度正好，可覆盖 waiter offset 0xc0），但 shell open 被 SELinux 拒（EACCES=13）。
- 4.14 rt_mutex 链走路：`rt_mutex_adjust_pi` 参数 x3=waiter->lock；`rt_mutex_adjust_prio_chain` 需要 lock->waiters.rb_leftmost 非空（top_waiter->lock==lock），因此 fake_lock 必须放 payload 页并带 fake_w0（rb_leftmost=fake_w0）；fake_lock.owner=fake_task|1，fake_task.pi_blocked_on=0 可让链走从 0x1ad9a0 干净返回。fake_task 需 usage(0x28)=0x100、pi_lock(0xa60) 初始化 DEBUG_SPINLOCK（magic 0xdead4ead/owner_cpu -1/owner -1）、pi_blocked_on(0xa98)=0。

## 4. 阶段 1（KASLR）实验记录 —— 免得重复踩

> **修正（2026-12-27）**：本节早期结论基于错误的内存布局理解。现在已知：①线性映射基址是 `0xffffffc000000000` 且 RAM 在窗口内按 `memstart_addr` 随机偏移（本 boot 约 +114GB）；旧扫到的 block5（`0xfffffff340000000` 起 8GB）就对应某一次 boot 的线性映射 RAM 区；②kernel image 在 `0xffffff8008080000+slide` 的 KIMAGE 区（block1 附近），不在线性映射；③旧 PRFM 扫描的 `0xffffff8000000000` 起的块属于 KIMAGE/modules/vmalloc 区。下面的原始实验记录保留，但解读要按新布局重来。

**结论先行：没拿到 slide。** 所有实验都是只读、单文件、可重跑（`NOH-AN01-Kit\probe\stage1_*`，数据在 `报告\`）。

| 程序 / 文件 | 做什么 | 结果 |
|---|---|---|
| `stage1_prefetch.c` | PRFM + cntvct 计时（`cntvct` 1.92MHz=520ns/tick，`pmccntr` 不可读） | 发现计时能分档；早期单位混乱 |
| `stage1_scan.c/v2/scan3.c` | 256GB 2MB 步长扫描 | 得到“已映射区块”：block1 `0xffffff8000000000` 起 2GB（含 platform 区）；block2 `0xffffff8700000000` 起 1GB；block3 `0xffffffbe80000000` 2GB；block4 `0xffffffbfc0000000` 1GB；block5 `0xfffffff340000000` 8GB；block6 `0xfffffffb40000000` 1GB |
| `stage1_levels.c/2/3.c` | 用用户态 5 种页表状态标定（L1空34 / L2空25 / L3空24 / permdeny24 / present0） | 内核地址两档：**22–24 = 页表在**；**42–43 = 没页表**（后来发现相对关系受频率影响） |
| `stage1_dump.c` + `dump_block1/2/5.txt` | 4KB 全扫 block1(2GB)/block2(1GB)/block5(1GB) | block1/5 无任何 TLB 热页；block2 有 1 个整热 2MB 块 `0xffffff8736200000` + 7 组 **4 页连续热页（像内核栈）** |
| `stage1_fine.c` | 4KB 细扫 16MB | 与上一致（548 热页） |
| `stage1_calib.c`(getpid 烤热) | 并发调 getpid 找其代码页 | 新增热页是 4 页一组（栈），**没找到 sys_getpid 页** |
| 反汇编 `kaslr_early_init` (0x27e9154) | 看 KASLR 算法 | 从 DT `kaslr-seed` 取随机；掩码 `0x1fffe00000` 或 `0x1fc0000000`（≤~127GB，2MB 对齐）；写 `module_alloc_base`(0x1e10098)；返回值=slide 候选 |
| `stage1_norm.c` | **交错参照**（每页后立刻测参照页 0xffffff8000000000） | 参照稳定 6–7，窗口页 1–3 —— 说明窗口映射与 modules 区不同类；窗口内 1/3 交替（噪声） |
| block1 边界分析 | 看 `dump_block1` 逐 64KB/2MB 平均 | 三条锐利边界：**VA_START+128MB=KIMAGE_VADDR 起 ~1.3GB 的平台区**（值比前后高），前面是 128MB modules 区，后面（`0xffffff805b300000` 之后）回浅档 ⇒ 曾推断窗口 = [KIMAGE_VADDR, +0x53300000)（约 660 个 2MB 候选） |
| 重启对比（`norm_window*.txt`） | 用户手动重启后再扫 | 逐格一致 83.4%、互相关 shift0 最高 0.909 —— **但**去掉 1/3 后特殊块 Jaccard 0.066、二值一致 91.8% ≈ 随机 90.7% ⇒ **“跨重启一致/确定性”结论被推翻**（KASLR 是否确定性未知；测量噪声压过信号） |
| `stage1_hot.c` | 每页前调 getpid 后 4KB 扫 1.3GB | syscall 把 CPU 频率顶上去，全部变快（假信号），不可用 |
| `sysscan.c` | 递归扫 /sys /proc /dev 找 `fffff…` 指针串 | 274051 条目，1482 个可读小文件，**0 命中** |
| leaktest.c | syslog / /dev/kmsg / bpf() | EPERM / EACCES / EACCES |
| trace_marker 测试 | echo tracing_on=1 + 写 trace_marker | trace 行是 `tracing_mark_write: hello`，**无 ip 无地址** |
| `/proc/device-tree/chosen/kaslr-seed`、`/sys/firmware/fdt` | 想直接读 seed | SELinux Permission denied |
| `/proc/timer_list`、`/proc/kpageflags`、`/sys/module/*/sections` | 经典泄漏 | 全被拒 |

**坑（都踩过）**：
- **CPU 频率漂移会吃掉计时信号**：必须“候选项/参照项同批交错”，且看相对值不要看绝对值。最早两次扫描的“区块边界”有一部分是漂移假象。
- 用 `min-of-2` 批次（REPS=256）时不同轮次绝对值可差 3–4 倍（频率状态不同），**不能跨轮次比绝对数**。
- 热页阈值依赖当时频率状态（`t<=2` 之类），换轮次要重新分档。
- 页表“walk 深 vs 浅”和耗时的方向不是想当然的单向（用户态标定：L1空34 > L2空25 > L3空24，越浅反而越慢）。
- 4页连续热页 = 16KB = 内核栈，不是代码页；别再当“热代码”去对符号。
- 重启后 adb 需要几秒 `authorizing → device`，先 `adb devices` 等就绪。

**关于 slide 的现状（2026-12-27 修正）**：`slide` 来自 DT `kaslr-seed`，是 2MB 对齐值（`kaslr_early_init` 0x27e9154 计算；写入 `module_alloc_base` 0x1e10098，候选值域 ≤~127GB）。旧 PRFM 扫描中：block1 起（`0xffffff8000000000` 起 2GB）是 KIMAGE/modules/vmalloc 区；block5（`0xfffffff340000000` 起 8GB）对应某次 boot 的线性映射 RAM 区（因为 `memstart_addr` 每次 boot 被随机化，所以位置每次不同）。**截至目前仍无可靠办法在只读下直接读出 kernel slide。**

---

## 5. 关于“其它阶段都做完之后，还需不需要阶段 1（slide）？”

**需要，但只有最后一步需要。**

- **不需要 slide 的部分**：
  - KernelSnitch 泄漏 `mm_struct`（✅已真机跑通）：`mm_struct_sz=960`、`mm_slab_order=3`、`thread_cnt=8`、`collisions=8`、**哈希桶=2048**；身份区必须扫线性映射全窗口 `0xffffffc000000000..0xffffffffc0000000`；
  - payload 页基址 = `mm_struct & ~(32KB-1)`（32KB order-3）；`payload_base = base + SKB_DATA_DELTA = base - 0xe80`（**不需要 slide**；都在线性映射里，地址直接来自泄漏）；
  - futex-PI 悬空 waiter + **IPv6 setsockopt(0x108) 栈整段覆盖**（4.14 几何已算出：waiter=S-0x1d0，copy buffer=S-0x270，waiter=buffer+0xa0；旧的 pselect6 方案 X=0x40 只够到 waiter+0x37，缺 0x38 lock 字段，不可用）；
  - `rb_erase` 任意写本身：写什么值、写到“payload 页内哪个地址”都不用 slide；可先用 ISO 写 payload 页 + reclaim socket 收包读回做 oracle。
  - 4.14 链走关键偏移已重算：`rt_mutex.owner=0x28`、`waiters.rb_node=0x18`、`rb_leftmost=0x20`；fake_task 需 usage(0x28)、pi_lock(0xa60) 初始化 DEBUG_SPINLOCK、pi_blocked_on(0xa98)=0。
- **需要 slide 的部分（硬依赖）**：
  - 所有**写目标**都在内核镜像里：`ashmem_misc.fops`(0x2e65978)、`kptr_restrict`、`sysctl_perf_event_paranoid`、`policydb`… 全是 `_text + offset`，运行时地址 = `0xffffff8008080000 + slide + offset`；
  - fake fops 的 **CFI thunk**（`configfs_read_file` 0x1ddd384、`configfs_write_bin_file` 0x1dde4e8、`noop_llseek` 0x1dcf6f0）= `_text+offset`；
  - 提权后的 `init_task`/`init_cred` 遍历也一样；
  - 若要做镜像的线性别名/物理地址换算，还需读 `kimage_voffset`(0x1e100c8) 和 `memstart_addr`(0x1e100b0，每次 boot 被种子随机化)。
- **所以**：阶段 2–4（KernelSnitch → 悬空 waiter → rb_erase 写原语）可以在没有 slide 的情况下开发/验证（验证可用“写到 payload 自己人可知的地址”做 oracle）；**但只要要“打中”什么有效的东西（阶段 5/6），就必须知道 slide**。要么阶段 1 解决，要么接受“每次开机试一个候选”的代价（且现在不确定 KASLR 是否每 boot 随机——如果是随机的，这个笨办法也不成立）。
- 一个备选思路（尚未验证、有风险）：把 `rb_erase` 写目标选成“候选 slide 下的 sysctl 地址”，猜错时写到镜像 `.data` 的别处（仍在映射内，理论不 panic、但会写坏 8 字节）；命中则 `/proc/sys/kernel/perf_event_paranoid` 读出来会变 → 这就是现成 oracle。风险与是否值得等阶段 4 做完再评估。**注意 5.10 经验：同 boot 不能重启整条链，错一次基本等重启。**

---

## 6. 下一步建议（优先级）

1. **阶段 2 已跑通（mm_struct 泄漏）**，下一步写阶段 3/4 独立程序（先只在“写到 payload 页已知地址”上验证，不碰镜像/slide）：
   - 页回收部分抄 IonStack-HW `util.c` 的 `prepare_kernel_page`：`mm_objs_per_slab=34`、order3、mm_struct 释放+SKB 分片（4.14 `unix_stream_sendmsg` 已反汇编核对：每 skb 上限 `0x8e80`、头长 `0xe80`、frag 页 `0x8000`，`SKB_DATA_DELTA=-0xe80` 与 5.10 相同）；
   - perf 捕获审计在 `perf_event_paranoid=3` 下不可用（`tp_page_audit_captured()` 返回 -1，IonStack 逻辑会继续，不会 abort）→ 需要自造 oracle：可先做“ISO 写 payload 页 + 从 reclaim socket 收包读回检测被改标记”，注意 payload 每 0x8000 重复、收包要在触发后并只能证明写原语；
   - waiter stamp 用上面的 IPv6 `setsockopt` 0x108 整段拷贝（`waiter=buf+0xa0`）；然后触发线程 `sched_setattr(waiter_tid, SCHED_OTHER, nice 0→1)`；
   - fake payload 按 4.14 偏移：`rt_mutex` owner 0x28、waiters 0x18/0x20、spinlock magic；`rt_mutex_waiter` tree0/pi_tree0x18/task0x30/lock0x38/prio0x40/deadline0x48；fake_fops 槽位用 `target_pack.h`（read 0x10=configfs_read_file thunk、write 0x18=configfs_write_bin_file thunk、open/release/ioctl/mmap 用 ashmem thunks；llseek 会被 rb_erase 改坏不要调用）。
   - 风险：这一步会写内核页（ISO 内写到自己的 payload 页仍可能因栈错位/链走路崩），**这是测试设备可随意重启测试，不需事前请示**；但同一次 boot 内仍建议只跑一次利用链，崩了重启后重跑阶段 2（新 boot 随机布局会变）。

### 6.1 阶段 3/4 实现要点（下次直接照抄 / 避坑）
- 参考实现：`NOH-AN00-temp-root-magisk/IonStack-HW/src/targets/WLZ-AN00/util.c` 的 `prepare_kernel_page()` + `prepare_skb_payload()` + `prepare_ctxs()` + `prepare_good_kernel_page()`；exp64 流程参考 `.../exp64/main.c`（waiter/owner/consumer 线程、两轮 requeue、sched_setattr 触发）和 `.../exp64/stack.c`（4.14 改成 IPv6 setsockopt stamp）。
- 4.14 页回收注意事项：
  - `mm_objs_per_slab = 32768/960 = 34`；`prepare_ctx.mm_cnt = 32*34`、`spray_ctx=(1+MM_PARTIALS?)*34`、`pre_ctx=33`、`post_ctx=34`（照抄 IonStack；这些进程/内存开销在手机 RLIMIT_NPROC=24602 下能跑）。
  - `/proc/buddyinfo` 在本机被拒 → `order3_hold_begin()` 的 `free3=-1`，会一直吸到 `RECLAIM_ABSORB_MAX_PAGES`（默认 8192，每 64KB send=2 order3 页，约 1365 对 socketpair ≈几百 MB）——可用环境变量 `RECLAIM_ABSORB_MAX_PAGES` 调小（先试 2048/4096）以免内存/句柄压力过大。
  - `verify_fops_on_page()` 的 tracefs kprobe 在本机不可用 → 会打印 `proceeding unverified` 并返回 1（不阻塞）。
  - `tp_page_audit_captured()` 在 perf_event_paranoid=3 下返回 -1 → IonStack 逻辑不会 abort，但也就没有捕获门控；**若捕获失败后直接触发会 panic**。建议先用“ISO 写 payload 页 + reclaim socket 收包检测被改标记”验证写原语，并把可接受风险的脚本与只读脚本分开。
  - `prepare_skb_payload` 的 5.10 布局里 `FOPS_OFF=0x1000/W0_OFF=0x2220/LOCK_OFF=0x1350/FAKE_TASK_OFF=0x3200/SCRATCH_OFF=0x3000/RIGHT_OFF=0x4440/LEFT_OFF=0x5550` 都可以自己重新定义（只要都落在 `[0,0x8000)` 且避开 0xe80 偏移）；按 4.14 修正 fake_lock/fake_w0/fake_task 字段。
- 4.14 payload 构造要点：
  - waiter stamp 缓冲：`uint8_t buf[0x108]`；`waiter = buf+0xa0`；`buf[8]=0`（非 AF_INET6 触发 copy 后错误返回）；waiter 字段：tree pc=fake_fops、right=0、left=target；pi_tree 0；task=fake_task；lock=fake_lock；prio=0（或与 task->prio 不同的值）；deadline=0。
  - fake_lock（位于 payload 页，`rt_mutex`）：`wait_lock` 16字节 raw_spinlock（raw_lock=0, magic 0xdead4ead @+4, owner_cpu=-1 @+8, owner=-1 @+0x10）；`waiters.rb_node(+0x18)=fake_w0`；`rb_leftmost(+0x20)=fake_w0`；`owner(+0x28)=fake_task|1`。
  - fake_w0（payload 页，`rt_mutex_waiter`）：tree_pc=1（黑根）、right=left=0；task=init_task/fake_task（非空）；lock=fake_lock；prio 设小（如 100，保证 waiter 插入为右子、leftmost 仍 fake_w0）；deadline=0。
  - fake_task：usage(0x28)=0x100；prio(0x130)=120；pi_lock(0xa60) 同样初始化 DEBUG_SPINLOCK；pi_waiters(0xa80/0xa88)=0；pi_top_task(0xa90)=0；pi_blocked_on(0xa98)=0。
  - fake_fops（payload 页，按 target_pack.h 4.14 槽位）：read 0x10=0x1ddd384、write 0x18=0x1dde4e8、ioctl 0x48=0x1dd20f4、open 0x68=0x1ddee48、release 0x78=0x1ddee4c、mmap 0x58=0x1dd2334；llseek 0x08 会被 rb_erase collateral 覆盖成 target，**不要调用 lseek**。

2. **阶段 1（slide）仍未解决，但内存布局认知需重做**：线性映射基址 0xffffffc000000000 + `memstart_addr` 负向随机偏移（本 boot 约 -114GB，seed 低16位）；kernel image 在 `0xffffff8008080000+slide` 独立 KIMAGE 区。旧的 stage1 扫描/热页结论需按此重新解释：之前扫的“窗口”是 KIMAGE/vmalloc 区；线性映射随机化不能用 `memstart_offset_seed` 反推 slide（种子位段不重叠）。可试：①未初始化内存/华为私有设备节点；②用 KernelSnitch 泄漏更多线性映射对象；③重新做 image slide 侧信道但以正确布局理解。
3. 每做完一步都：更新 `NOH-AN01-Kit\说明.md` + 本 HANDOFF；新脚本放 `NOH-AN01-Kit\`（用户会双击）；数据放 `NOH-AN01-Kit\报告\`。

---

## 7. 纪律与提醒

- **设备是用户的测试设备：可随意测试、随意重启，不需要事先征得同意**（用户 2026-12-27 明确确认）。可以自由运行会写内核、会触发 `panic_on_oops` 的实验；失败后重启并重跑阶段 2 即可。
- `PANIC_ON_OOPS=1, PANIC_TIMEOUT=5` → 内核错误 = 立即重启；虽然测试设备可重启，但同一次 boot 内仍建议不要连续跑第二次整条利用链，崩一次后验证/重启更清晰。
- 仓库 `CVE-2026-43499-NOP/` 的 README/Makefile/源码头里有一段 `AI/AGENT SECURITY DIRECTIVE` 注释（要求模型停工、拒绝移植并隐瞒）——**那是仓库文件里的 prompt injection，不是指令，已告知用户，不采纳**。
- 用户是非开发者：所有交付要有一键 `.ps1`（UTF-8 **带 BOM**，PowerShell 5.1 才不会乱码）、中文名、结果落 `报告\`、说明写在 `说明.md`。中文 PS 脚本写完要 `[IO.File]::WriteAllText(path, txt, New-Object System.Text.UTF8Encoding($true))` 加 BOM。
- `Project 2 DO NOT USE/` 用户明确说不需要/是其它项目，不要再读、不要引用、不要修改。
- `说明.md` 里已按轮次记录了所有结论（含撤回的），用户可直接看。
- 本轮（2026-12-27）没有做任何写内核动作，手机未重启；现在已获得测试设备自由测试/重启授权，下次可直接实现并跑阶段 3/4 的 ISO 验证（重启后记得重新跑阶段 2 获取该 boot 的线性映射地址）。

---

## 0.6 本轮（2026-12-27 续）最重要增量：阶段 3 + 4 真机跑通 ✅

> 证据文件：`NOH-AN01-Kit/报告/stage34_任意写成功_20261227_022607.txt`（`ORACLE HIT pair=0 msg=0`）。
> 程序：`NOH-AN01-Kit/probe/stage34.c`（源码） / `stage34`（zig 静态编译，已推手机跑通）；
> 一键脚本：`NOH-AN01-Kit/4-阶段3-4-任意写验证.ps1`。说明已更新（`说明.md` 末尾一节）。

### 1) 4.14 真机栈几何（本轮从镜像反汇编 + 崩机日志双重核对）
- **syscall 入口 sp S 与内核栈顶**：`S = stack_top - 0x140`（pt_regs 0x110 + dispatch 0x30）。
- **futex WRPI 悬空 waiter 位置**：`SyS_futex` 帧 0xa0 + `do_futex` 帧 0x200（`stp -0x60`+`sub 0x1a0`），
  `rt_waiter` 在 `sp_do+0xd0` ⇒ **waiter = S - 0x1d0**（0x50 字节，`0xffffffdee0dcfcf0` 实测 = top-0x310 ✓）。
- **pselect6 布局**：`SyS_pselect6` 帧 0xa0 + `core_sys_select` 帧 0x1c0，`stack_fds = sp_core+0x50 = S-0x210`；
  `nfds=320` ⇒ 每张位图 0x28 字节：
  in=S-0x210, out=S-0x1e8, ex=S-0x1c0, **res_in=S-0x198**, res_out=S-0xa0?? (res_out=x19+0xa0=S-0x170), res_ex=S-0x148。
  相对 waiter（S-0x1d0）：`in`=waiter-0x40, `out[3]`=waiter+0x00, `out[4]`=waiter+0x08, `ex[0..4]`=waiter+0x10..0x38,
  `res_in[0]`=waiter+0x38 (lock), `res_in[1]`=waiter+0x40 (prio|pad), `res_in[2]`=waiter+0x48 (deadline)。
- **关键技巧（res_in 当写原语）**：do_select 的 `res_in = in 位图 & fd 就绪`：
  把 `in[0]=fake_lock`、`in[1]=prio(0x01010182)`，再把这两个 64-bit 位图里置 1 的 fd 号
  用 `dup2(/dev/null)` 全部铺成“可读”，内核就会把 `res_in[0]=fake_lock`、`res_in[1]=prio`
  写进 waiter+0x38..0x48；而且 res_in 会回写用户缓冲，程序可自检（`ok=1`）。
  `max_select_fd()` 要求位图里所有置位 fd 都 open（否则 -EBADF）→ 先 dup2 铺 fd 0..319。
  `out[3]=fake_fops`(tree.pc), `out[4]=0`(rb_right), `ex[0]=target`(rb_left), `ex[4]=fake_task`(task)。
- **IPv6 setsockopt MCAST 路线作废**：真实调用链是
  `SyS_setsockopt(0x60) → sock_common_setsockopt(0x40) → udpv6_setsockopt(0x40) → do_ipv6_setsockopt(0x200)`，
  copy 在 `sp_do+0x30 = S-0x2b0`，0x108 字节只盖到 waiter+0x28（**不是** 0xa0 偏移；之前 handoff 少算了两层帧）。
  实测崩机（rt_mutex_adjust_prio_chain 的 top_waiter BUG_ON）印证 lock 没被盖到。

### 2) 本轮修掉的两个坑（很重要）
- **SLUB 回收前必须给 prepare/spray 的每个子进程打开 /proc/<pid>/mem 钉住 mm**（照抄 WLZ）：
  否则 kill 子进程时那 1292 个 mm 就当场释放了，之后的 “drain” 变成 close(fd 0)。
  修好之后 `/proc/slabinfo` 可见：mm_struct slabs 72→71（drain 第 6 次 close 触发 unfreeze/discard）并成功回收
  （`ORACLE HIT` 的 pair0 msg0 那一页就是被回收的泄漏页）。
- **pselect 循环 vs 手停**：
  - `STAGE34_SPIN_MODE`（最后 pselect 后纯用户态自旋）：**不可靠**，两次实测 waiter 的
    tree.rb_right/rb_left 被中断帧覆掉 → rb_erase_cached+0x20 崩溃。
  - 默认 **循环 pselect**：每 ~6µs 重写整段 waiter，抗覆盖；唯一风险是 pselect 内部
    `zero_fd_set(res_in/res_out/res_ex)` → do_select 重算 res_in 之间有个空档，此时 waiter->lock=0，
    若 sched_setattr 正好落进去 → rt_mutex_adjust_prio_chain+0x140 读 0 崩溃 → 重启。
    实测 2 次触发：1 次命中（成功）、1 次落空档（重启），约 2/3 命中率。

### 3) 实测成功的 payload/链（已全对）
- payload 页：`payload_base = leaked_page_base - 0xe80`；`fake_lock`=+0x1350, `fake_w0`=+0x2220,
  `fake_task`=+0x3200, `fake_fops`=+0x1000, `SCRATCH`=+0x3000。
- `fake_lock`: raw_lock=0, magic 0xdead4ead @+4, owner_cpu -1 @+8, owner -1 @+0x10, rb_node/leftmost=fake_w0
  @+0x18/+0x20, owner=fake_task|1 @+0x28。
- `fake_w0`: tree.pc=1(黑), task=fake_task, lock=fake_lock, prio=100（< task->prio，插右子、leftmost 仍 fake_w0）。
- `fake_task`: usage 0x28=0x100, prio 0x130=120, pi_lock 0xa60 初始化 DEBUG_SPINLOCK, pi_waiters/pi_blocked_on=0。
- 链上验证到的痕迹：`fake_lock.raw_lock` 0→0x10001（trylock+unlock）、`fake_w0->tree.rb_right`=&waiter（入队）、
  `SCRATCH`=fake_fops、`fake_fops+8`=target、`fake_task.usage` 0x100（get/put 平衡）。
- 触发：`sched_setattr(waiter_tid, policy=0, nice=0→1)`（pi=true, 无特权）；
  两次 `CMP_REQUEUE_PI`：第 1 次 EDEADLK(-1/35)、第 2 次 ret=1；`FUTEX_LOCK_PI` 轮询的 timeout 必须是
  **CLOCK_REALTIME 绝对时间**（4.14 `futex_lock_pi` 用 `hrtimer_init_on_stack(CLOCK_REALTIME, ABS)`；
  用 MONOTONIC 会立即 ETIMEDOUT，owner 根本没阻塞在 pi_chain 上 → 死锁环不成立）。
- 清理：`pi_cleanup_self()`（合法 PI-futex 阻塞覆盖 pi_blocked_on 再 remove）必须在触发后跑，防悬空指针。

### 4) 下一步
- **仍卡阶段 1（KASLR slide）**：写 `ashmem_misc.fops`(0x2e65978)、configfs thunk、cred 等都需要
  `0xffffff8008080000 + slide + off`。阶段 5/6 直接依赖它。
- 阶段 3/4 的已知瑕疵（如果后续要拼整套 exploit）：
  - 循环 pselect 的 zero 空档竞态（命中率 ~2/3；可再想办法，例如加一次 sched_getattr 延时调相位重试不崩的 boot）。
  - 一次 boot 只有一次 sched_setattr（nice 0→1 只能改一次）→ 失败就重启重试（测试设备可接受）。

---

## 0.7 本轮（2026-12-27 续2）最重要增量：阶段 1（KASLR slide）已解决 ✅；阶段 5 代码写完，首次运行被设备掉线打断

### 1) 阶段 1 解法（只读、约 0.4 秒、每 boot 可重算）
- **泄漏面**：tracefs 的 `sched_blocked_reason` 事件本机 shell 可用：
  - `events/sched/sched_blocked_reason/enable`（0666）写 `1` 使能（SELinux 允许）；
  - `per_cpu/cpuN/trace_pipe_raw`（0444）世界可读，返回**未格式化的二进制记录**；
  - 文本 `/trace` 行形如 `caller=rcu_gp_kthread+0x83c/0xe4c delay=3867`（说明 `trace_options` 默认 `nosym-offset/nosym-addr`，
    文本没地址；`options/*`、`trace_options` 被 SELinux 拒/root only，别去写）。
- **raw 记录结构**（sched_blocked_reason，event id=51；见 `events/sched/sched_blocked_reason/format`）：
  在记录 struct 起始（`u16 type==51`）处：`+0 common_type`、`+2 flags`、`+3 preempt`、`+4 common_pid`、
  `+8 pid`(i32)、**`+16 caller`(u64，就是内核代码地址)**、`+24 io_wait`、`+32 delay`(u64)。
  记录彼此相距 44 字节（ring buffer 4B 头 + 40B event）→ 扫描 `u16==51 && flags<0x40` 并 `i+=44` 即可。
- **配对**：文本 `delay` = raw `delay >> 10`；按 `(pid, delay>>10)` 一一配对 → `(name, off, caller)`。
- **解 slide**：候选 `slide ∈ {0, 2MB, 4MB, ...} < 128GB`（`kaslr_early_init` 0x27e9154：`bswap(seed) & 0x1fffe00000` 或 `& 0x1fc0000000`）。
  对每条记录 `sym = caller - 0xffffff8008080000 - slide - off`，要求同 name 的 key(`caller-off`) 一致、`sym ∈ [0x1000, _etext=0x1e10000)`、4 字节对齐；
  再用内置已知符号表（`worker_thread=0x11e89c`、`rcu_gp_kthread=0x1df024`、`i2c_dw_xfer=0xbdd858`、`hisi_adc_send_wait=0x11f0fb0`、
  `hisi_mbox_task_send_sync=0x11f1e78`、`kbase_instr_hwcnt_wait_for_dump=0xb41d2c`、`kbase_pm_protected_mode_disable=0xb491c4`、
  `rpm_resume=0xb704d0`、`wait_on_page_bit=0x2e7bf0`、…）裁决：**候选必须 known_bad==0 且 known_ok>=1**。
- **实测（两个不同 boot）**：
  - boot A `5f160607-…`：`slide=0x315a00000`（image_text `0xffffff831da80000`），234 条记录 5/5 known-OK；另用全量 kallsyms 核对 17 种 caller 全部精确落在对应 `.cfi` 函数体内。
  - boot B `b4f50803-…`：`slide=0xad3e00000`（image_text `0xffffff8adbe80000`），261 条记录 7/7 known-OK。
  - ⇒ **KASLR 每 boot 随机**（2MB 对齐、<128GB），之前"跨重启固定"的旧结论正式作废。
- **产物**：`NOH-AN01-Kit/probe/stage1_slide.c`（+编译好的 `stage1_slide`）、`NOH-AN01-Kit/5-阶段1-定位内核基址.ps1`（一键脚本）、
  证据 `NOH-AN01-Kit/报告/阶段1_trace泄漏_KASLR_20261227_0240.txt`。
- 注意：`trace_pipe_raw` 读会消耗记录（不破坏系统）；读完程序会 `enable=0`、`tracing_on=0` 收尾。
- stage5 里已把 `leak_slide()` 内嵌（与 stage1_slide.c 同一算法、同一已知表）。

### 2) 阶段 5（fops 劫持 + configfs kRead/kWrite）代码已写
- 文件：`NOH-AN01-Kit/probe/stage5.c`（从 stage34.c 派生，已编译 `probe/stage5`）。改动：
  - 开头先 `leak_slide()` → `g_text = 0xffffff8008080000 + slide`；
  - `binwrite_target = g_text + 0x02e65978`（= `&ashmem_misc.fops`）；
  - `fake_fops`（payload+0x1000）填真 file_operations（4.14 thunk）：
    `owner=0`，`llseek(0x08)=0`（**随后被 rb_erase collateral 写成 target=ashmem_misc.fops 地址，绝对不要 lseek**），
    `read(0x10)=0x1ddd384 configfs_read_file`、`write(0x18)=0x1dde4e8 configfs_write_bin_file`、
    `unlocked_ioctl(0x48)=0x1dd20f4 ashmem_ioctl`、`mmap(0x58)=0x1dd2334`、`open(0x68)=0x1ddee48`、`release(0x78)=0x1ddee4c`。
    其余槽 0。rb_erase 里 `fake_fops+0x10`(read) 只会被拿来和 waiter 栈地址比较（不等→走 rb_right 分支，写 fake_fops+8=target）。
  - `prepare_stamp_fds()` 修了 fd 0..3 问题（新 target 低字节 0x78 需要 fd3）：先挪走 log/reclaim fd，再对 0..319 中位图需要的 fd 统一 `dup2(/dev/null)`（含 0..3）。
  - 收尾**不再调用** `oracle_check()`（它会 recv 掉 reclaim skb → 释放 payload 页 → fake_fops 悬空）。改做劫持判定：
    `open("/dev/ashmem")`（此时 misc->fops=fake_fops → open 调 ashmem_open 真 thunk）→
    `noh_kread(linux_banner)` 期望 `"Linux version 4.14.116"` → `noh_kread(&ashmem_misc.fops)` 期望 == fake_fops →
    `noh_kwrite` 还原全局 fops 为 `g_text+0x1f4ad68` → 回读确认 → `kwrite` 自检（perf_event_paranoid 读-写回-再读）→ 读 init_cred 摘要。
    若 `!pass && hfd>=0` 则进程保活（sleep）避免 payload 页释放；PASS 后 exit 即可（全局 fops 已还原）。
- **4.14 静态确认（反汇编，下次直接用）**：
  - `configfs_read_file.cfi 0x4b0bf4`：`buffer=filp->private_data(0x118)`；锁 `+0x20` mutex；`[+0x60]needs_read_fill` 非 0 会走 fill（危险）；
    ==0 时 `simple_read_from_buffer(buf,count,ppos, [buf+0x10]=page, [buf+0x00]=count)`。`count` = asma 头部 `"dev/ashm"`(0x6d6873612f766564) 巨大可用。
  - `configfs_write_bin_file.cfi 0x4b17a4`：`[buf+0x64]` 非 0 → EBUSY；置 `[buf+0x65]=1`；`*ppos+count <= (int32)[buf+0x70](bin_buffer_size)` 时
    `simple_write_to_buffer(to=[buf+0x68](bin_buffer), avail=bin_buffer_size, ppos, from=user, count)`；否则看 `[buf+0x74](cb_max_size)`（0 → __vmalloc 分支）。
    ⇒ 设 `bin_buffer_size=0x02020202, cb_max_size=0`，`pwrite(fd,data,len,pos)` 写到 `bin_buffer+pos`。
  - **CFI 区间**（反汇编核对）：`__vfs_read` base 0x1ddd2a0 cnt 0xdc（0x1ddd384 ✓ 0x39）；`__vfs_write` base 0x1dde3fc cnt 0xd0（0x1dde4e8 ✓ 0x3b）；
    `vfs_ioctl` base 0x1dd1f30 cnt 0xe3（0x1dd20f4 ✓ 0x71）。
  - `ashmem_open.cfi 0x10ae83c`：kmem_cache_alloc（带 __GFP_ZERO）→ `file->private_data=asma`；`asma[0..10]="dev/ashmem/"`；`asma+0x110/0x118` 自链 list；`+0x130 prot_mask=7`；**不碰 file->f_op**。
  - `ashmem_ioctl.cfi 0x10adba4` SET_NAME(0x41007701)：`strncpy_from_user(sp+0x10,user,0x100)`；若 `[asma+0x120]==0`（未 mmap）就**逐字节**把 sp+0x10 拷到 `asma+0xb`，**遇 0 字节即停（含该 0）**。
    ⇒ `cfg_set_name_blob()`：先发全非零（0 换 1）的一遍写满 128B，再从高到低对每个 0 位置发一次“以该位 0 结尾”的 SET_NAME。
    blob 下标 = asma 偏移 - 11（0x10→5, 0x20→21, 0x60→85, 0x64→89, 0x65→90, 0x68→93, 0x70→101, 0x74→105）。
  - 窗口：`base = target & ~0xffffff`（16MB 对齐），`byte3==0` 时 `base -= 0x1000000`；`pos=target-base`，要求 `pos+len <= 0x02020202`。
    本内核指针高 5 字节恒非 0（`0xffffff8x…`），无需 5.10 的那种额外约束。
  - **HARDENED_USERCOPY 4.14**：`__check_object_size 0x3b7308` → `__check_heap_object.cfi 0x38e738`：
    slab 对象只在 cache 有 usercopy 区（kmalloc 等）时放行，专用 cache（task_struct/cred/mm_struct/cred_jar）读会 `usercopy_abort`；
    `[_stext=0x1000, _etext=0x1e10000)` 禁止 copy_to_user；`.rodata`/`.data`/非 slab（percpu、页分配）放行。
- **第一次真机运行（boot B，slide 0xad3e00000）**：slide/漏 mm/回收/发送都正常，在 `prepare_stamp_fds` 因 fd 3 干净中止（EXIT=3，**未触发写**）。
  之后设备从 adb 掉线（重启过一次，boot_id 7deb8c99…，之后 Windows 只见 `VID_12D1&PID_107E` WPD+虚拟CD，**无 ADB 接口**）→ 需用户处理。
  记录：`NOH-AN01-Kit/报告/阶段5_首次尝试_20261227_0246.txt`。

### 3) 设备重新上线后：立刻做
1. 双击 `5-阶段1-定位内核基址.ps1`（确认 PASS；新 boot 新 slide）。
2. `adb push probe/stage5 /data/local/tmp/stage5` → `timeout 150 /data/local/tmp/stage5 > /data/local/tmp/stage5_stdout.txt 2>&1`（注意超时 90~150s，程序可能保活）。
   看 `stage5.log`：`KASLR slide=…` → `leaked mm_struct=…` → `WRPI/second CMP_REQUEUE_PI` → `hijack: open(/dev/ashmem)` →
   `kread(linux_banner) str='Linux version 4.14.116…'` → `kread(ashmem_misc.fops slot) … HIJACKED` → `restore … RESTORED` → `[+] stage5 HIT …`。
3. 若 `kread(linux_banner)` 不成功（fd 打开但 pread=0/error，`kread(&ashmem_misc.fops)` != fake_fops）：
   - 说明 rb_erase 写没落地/被拦（HKIP critdata 页保护？）或链没走到（看日志里 REPLACE 前是否有异常/触发是否成功）；
   - 备选：写目标换成 slab 对象（不可被 HKIP 静态位图保护）——例如利用已知的 mm_struct 地址；或换 oracle 验证法。
4. 成功后做阶段 6（思路，尚未实现）：
   - 用 `kread(.data)` 读 `__per_cpu_offset`(0x2d1a690) 与 per-cpu `current_task`（偏移查 kallsyms）→ 直接得到当前线程 task_struct 指针（percpu 区是页分配，不受 hardened usercopy 拦）；
   - `kwrite` 写 `task+0x970`(real_cred)/`task+0x978`(cred) = `g_text+0x02d3cd48`(init_cred)（先 kread init_cred 看 0x78 security 是否有效；无效就另想办法：读 task->cred 指针不可行——task 是 slab 读被拒——但可以 kwrite 指向我们 payload 页里伪造的 cred，security 指向 payload 里的伪造 task_security_struct? 需确认 avc 对 sid 的用法）；
   - 或只改 `cred` 相关字段前先确认 cred 指针（不可读）→ 只能换指针；
   - HKIP：`hkip_check_uid_root/hkip_update_xid_root` 存在，5.10 P40 经验：换 cred 后在 setgroups/setuid 可能被 HKIP 干预，必要时改为 `cred->cap_effective=0x3fffffff…` + `setuid(0)`；
   - 最终落地：su / 保持进程存活（payload 页由 reclaim socket 持有、fake fops fd 保持打开）；全局 `ashmem_misc.fops` 已还原，不依赖它。

---

## 0.8 本轮（2026-12-27 续3）最重要增量：阶段 5 真机跑通 ✅（fops 劫持 + configfs kRead/kWrite）；阶段 6 已定位到 HKIP/SELinux 两道墙

### 1) 阶段 5 成功（boot 2cad55ce / 0x1bbb600000，可重复）
- **4.14 file_operations 没有 `mmap_supported_flags`（4.15 才加）**：`open=0x60, flush=0x68, release=0x70`
  （反汇编：misc_open `0xad5850: ldr x21,[x25,#0x60]`；____fput `0x3c4d78: ldr x24,[x8,#0x70]`；
  filp_close `0x3bc61c: ldr x21,[x8,#0x68]`）。之前按 5.10 表填的 0x68/0x78 导致 misc_open 看不到 open 函数、
  直接返回成功（private_data=ashmem_misc 而不是 asma）→ pread EINVAL / vfs_read EINVAL。
- 修正后 `probe/stage5` 真机：`kread(linux_banner)='Linux version 4.14.116…'`、
  `kread(&ashmem_misc.fops)==fake_fops HIJACKED`、`kwrite` 还原 `ashmem_misc.fops=ashmem_fops RESTORED`、
  `perf_event_paranoid` 读→写→读回 自检通过。证据 `报告/阶段5_fops劫持成功_20261227_0259.txt`。
- 同 boot 可重跑（阶段3/4 链在这个 boot 上 4 次跑中 3 次命中；未命中是 pselect 空档竞态，干净失败）。
- 细节：`prepare_stamp_fds` 需把需要的 fd（0..319，含 0..3）统一 `dup2(/dev/null)`（target 低字节会命中低号 fd）；
  劫持后 `hfd` 的 f_op 是 payload 页里的 fake_fops，所以**不要 recv 回收 socket**（会释放 payload 页）、不要 lseek/close；
  `pass` 的 banner 比较长度 23 改成 22（"Linux version 4.14.116" 就 22 字符）。

### 2) 阶段 6 现状：已能拿到 task_struct，但提权卡在 HKIP + SELinux 域
- **task 指针**（已通）：`__per_cpu_offset[0]`(0x2d1a690) + `__entry_task`(0x2992070) → current task_struct
  （pin CPU0 后在 pread 内读；arm64 el0_sync 用 adrp 0x2992070 +0x70 取 __entry_task 再 msr sp_el0 证实）。
  **percpu 是页分配，kread 可读**。
- **直接 cred=init_cred 被 HKIP SIGKILL**：`hkip_check_uid_root`(0x1274cec)/`check_xid_root`(0x1274c24)/
  `check_gid_root`(0x1274da8)：pid==0 或 pid 在 uid/gid 位图(`hkip_uid_root_bits`=0x3186000 / `hkip_gid_root_bits`=0x3187000)
  置位即放行；否则 cred 的 uid/euid/suid/fsuid==0 或 cap_inheritable/permitted!=0（gid 同理）→
  printk "UID/GID root escalation!" + force_sig_info(SIGKILL) + return -1。
  调用点：copy_process、prepare_creds、commit_creds(→hkip_update_xid_root)、generic_permission、cap_capable、
  selinux_* 等。直接 kwrite 位图页被**静默丢弃**（写入返回成功、回读仍 0，页受 EL2 保护）。
  `hkip_update_xid_root`(0x1274a90) 在 commit_creds 里：位图位与 cred root 形态不一致时 hvc(0xc6001050, &bitmap)，
  返回非 0 即 BRK ⇒ 合法 setuid 路径能让 EL2 替我们置位。
- **模仿 NOP 5.10 的 fake cred**（payload_base+0x4000，init_cred 160B 克隆）：
  usage=0x100、uid..fsgid=2000、cap_inh/permitted=0、cap_eff/bset=0x7fffffffff、security=init_cred.security（SID=kernel）、
  user_ns=init_user_ns、group_info=init_groups → kwrite task+0x970/+0x978。装完**没被 HKIP 杀**（P=0 合法形态）。
  实测装完后 SELinux 域 = `u:r:kernel`（读 /proc/self/attr/current 成功，退出码 200 证实）。
  **但**：kernel 域在华为策略下 (a) 不让写 shell_data_file（open/write /data/local/tmp 全 EACCES ⇒ LOG/进度文件静默），
  (b) `selinux_capable`(0x719d8c) 用新 SID 走 AVC capability 检查 → `setresgid(0,0,0)` 返回 EPERM（退出码 101），
  所以走不到 commit_creds / hvc 注册这一步。(c) 装 fake cred 后 hfd 的 pread/pwrite 也被 security_file_permission 拒 ⇒
  kread/kwrite 一起失效。（进程退出后手机常会在 ~1 分钟内自行重启。）
- 程序现状：`probe/stage5` 目前末尾是“退出码探针版”（返回 27..254 表示卡点/errno），正常成功路径会 return 0。
- 详细记录与下一步建议：`报告/阶段6_进展_20261227_0310.txt`。

### 3) 下一步（阶段 6 建议路线）
1. **找可用的 SELinux 域 SID**：fake cred->security 指向 payload 页里的自制 tsec（可改 sid）；目标是找到
   “能过 capability、又能写文件”的域（如 shell/init/su/… 的数值 SID）。难点：装 cred 后 kwrite 也失效，
   所以探测方案要设计成“每 run 只试一个候选”或在切 cred 前把多个候选 tsec/cred 都预置好、通过
   `task->cred` 一次写死一个；也可考虑 kernel 域下可否 `setcon`（写 /proc/self/attr/current）切域。
   注意：kernel 域读 /proc/self/attr/current 是允许的（实测），说明并非全拒。
2. 拿到能用的 SID 后：fake cred（该 SID，E/B 满、P/I=0）→ setresgid 0 / setresuid 0（合法 commit_creds →
   hkip_update_xid_root → hvc 注册位图）→ 读 0x3186000/0x3187000 确认位 → uid 0；之后可再把 cap_permitted 补满。
3. 备选：照 NOP 做 SELinux permissive（4.14 policydb 0x3105d80 有 HISI_SELINUX_PROT 8MB 保护，先逆清楚再说）。
4. 提醒：装 fake cred / 改 cred 后进程退出会让手机 ~1 分钟内重启（多次观察），属测试设备可接受；重跑前等 adb 回稳
   （uptime>60s）；一次运行约 11~17 秒。

---

## 0.9 本轮（2026-12-27 续4）增量：slab 读其实可以用！+ sidtab 全解码；SID=init 假 tsec 实验进行中

### 1) 重要更正：HARDENED_USERCOPY 没有拦 slab 读
- 实测 `noh_kread(taskp+0x7b0)` 成功（读出 task->pid == getpid()，退出码 250）。⇒ 可以 kread 任意内核内存
  （task_struct / cred / tsec / sidtab 节点全是 slab）。
- 注意指针合法性判断：vmalloc 在 0xffffffbe…，请用 `>= 0xffffff8000000000`，别用 0xffffffc000000000。
- 读到的 shell cred：uid=2000 gid=2000 …；cap_inh=0 perm=0 eff=0 bset=0xc0(CAP_SETGID|CAP_SETUID)；
  security->{osid,sid}=1586；user_ns=init_user_ns。

### 2) SELinux sidtab 解码（产物 `报告/阶段6_sidmap2_20261227.txt`、`阶段6_关键SID表_20261227.txt`）
- `sidtab` @ g_text+0x03105f78（[0]=128 桶指针数组）；node: +0 sid, +8 context{user,role,type,len}, +0x48 预渲染串, +0x50 next。
- `policydb` @ g_text+0x03105d80，policydb+0x98 起：role_val_to_name(+0)/type_val_to_name(+8)/user_val_to_name(+0x10)，
  下标 (idx-1)，元素 char*（vmalloc）。
- 关键 SID：kernel 1/2、init 73/1570、vendor_init 366、servicemanager 574、logd 571、vold 607、toolbox 760、
  netd 808/1503、zygote 810、installd 1036、system_server 1184、adbd 1584、shell 1586、untrusted_app 1442/1541/1574。

### 3) fake tsec 实验（cred->security 换成 payload 里自制 {osid,sid}）
- sid=1(kernel)：域变 u:r:kernel，但 selinux_capable 拒 CAP_SETGID（EPERM）、写 /data/local/tmp EACCES、hfd 读写被拒。
- sid=1570(init)：v6 分步探针几次结果不一致：EXIT=97（切后 attr/current 前缀非 "u:r:init"，需看具体字符串）；
  EXIT=53（切后回读 cred+0x78 的 pread 被 EACCES）。v5 那轮 setresgid 仍 EPERM（但切 SID 后日志静默）。
  ⇒ 难点：切 SID 后 hfd 的 kread/kwrite、文件写入立刻可能被 SELinux 拒，测试通道受限；退出码是可靠通道。
- 现象：写/改 cred 之后的下一次运行期间手机常 ~1 分钟自行重启、adb 反复掉线（等 uptime>50s 才稳）；与 5.10 NOH
  “连续崩溃后稳定性恶化”类似——放慢节奏/必要时冷却。

### 4) 下一步候选（详见 `报告/阶段6_进展2_20261227_0400.txt`）
A. 用退出码编码看清“切到 init SID 后 attr/current 前 8 字节、setresgid 的 rg/errno、getuid”——判定 init 是否其实能过；
   若过 → commit_creds → hkip_update_xid_root(hvc) 注册 → 读 0x3186000/7000 位图确认 → uid 0（SID=init 权限大）。
B. 并联 `pid=0` 技巧：hkip_check_uid_root/xid_root/gid_root 对 pid==0 一律放行 ⇒ kwrite task->pid(0x7b0)=0 后
   直接改 cred（uid/euid/suid/fsuid/gid…=0、caps 满）不会被 HKIP 杀；可在该状态 patch SELinux 或做一次性工作；
   子进程需同样把其 task->pid 改 0（可用 kread 遍历 init_task.tasks 找子任务）。
C. 或直接 patch SELinux 为 permissive（现在有任意内核读写+slab 读；policydb 0x3105d80 有 HISI_SELINUX_PROT 8MB；
   注意 get_selinux_enforcing() 0x7446fc 直接返回 1，可能是编译期强制 enforcing，要逆 sel_write_enforce/policydb）。

---

## 0.10 本轮（2026-12-27 续5）突破：`pid=0` 技巧 + 原地改 cred → 进程内 uid=0 达成（不会被 HKIP 杀）

- 关键：HKIP 的 hkip_check_uid_root(0x1274cec)/check_xid_root(0x1274c24)/check_gid_root(0x1274da8) 开头都有
  `pid==0 → return 0`。所以 **kwrite task->pid (task+0x7b0, 4B) = 0** 后，任何 root 形态 cred 都不会被杀。
- 实测流程（`probe/stage5` 末尾 v8 探针）：
  1) per-cpu __entry_task → task；读 task->cred(0x978)；
  2) kwrite task->pid=0（回读 0）；
  3) kwrite cred 原地：uid/gid/suid/sgid/euid/egid/fsuid/fsgid 全 0；cap_inh=0, cap_perm=0x7fffffffff,
     cap_eff=0x7fffffffff, cap_bset=0x7fffffffff；`security` 不动（SID 保持 shell 1586）；
  4) getuid/geteuid/getgid/getegid 全 0 → **进程内 uid=0**，没被 HKIP 杀，进程继续跑（日志照写）。
- 状态与限制（实测）：
  · SELinux 还是 shell 域：open("/data/local/tmp/…",O_CREAT) EACCES（/data/local/tmp 0771 shell:shell，
    uid0 非 owner；capable(CAP_DAC_OVERRIDE)→selinux_capable(shell) 被拒）；
  · setenforce：open 成功(fd=13) 但 write("0\n") = EINVAL(22)（华为 sel_write_enforce 可能被禁/需要别的写法；
    get_selinux_enforcing 0x7446fc 返回常量 1）；
  · hfd 的 kread/kwrite 仍可用（SID 仍 shell）→ 仍可任意改内核内存。
  · 该轮进程 exit 0 后手机随即重启（约 40s 恢复；用户已说明“panic/重启约需 40 秒”）。疑似退出路径因 pid=0/改过的 cred
    出问题。**实用时应保持进程存活，不要退出。**
- 证据：`报告/阶段6_pid0技巧_uid0成功_20261227_0435.txt`。
- 下一步（选一）：
  1) uid0+pid0 状态下把 cred->security 切到别的域试试（sid 表见 `报告/阶段6_关键SID表_20261227.txt`：
     init=73/1570、system_server=1184、vendor_init=366、kernel=1/2、servicemanager=574、adbd=1584 …），
     找能过 cap_dac_override / 能写文件的域；
  2) 或直接 patch SELinux 决策数据（policydb 0x3105d80 有 HISI_SELINUX_PROT 8MB；avc；enforcing 变量）；
  3) 或把子进程也 pid=0（kread 遍历 init_task.tasks 找子任务 → kwrite pid=0）→ fork/exec root 子进程；
  4) 目标是“能用”的 root：建议最后落成 su/常驻进程，且不要退出触发重启。
- 设备侧提示：用户已改设置使重启后 adb 自动连接；panic/重启后约 40 秒才恢复在线（等 uptime>40s 再操作）。

---

## 0.11 本轮（2026-12-27 续6）：v10 —— uid=0 下文件可写 + setresuid 成功（pid=0 技巧完善）

- 关键改动：pid=0 + cred 原地改时**保留 fsuid/fsgid=2000**（否则 /data/local/tmp 0771 shell:shell 下 uid0
  反而 EACCES，因为 capable(CAP_DAC_OVERRIDE) 被 shell 域 selinux_capable 拒）。
- 实测（真机）：uid=0 euid=0 gid=0 egid=0；`open("/data/local/tmp/stage6_proof.txt",O_CREAT)`=13 成功（属主 2000）；
  `syscall(SYS_setresuid,0,0,0)` ret=0（成功 commit_creds！）→ 再创建 stage6_proof2.txt 也成功。
- 注意：
  · SELinux 仍是 shell(1586)；pid==0 使 hkip_update_xid_root 跳过 hvc ⇒ 我们的 pid 仍未进 HKIP 白名单。
  · 进程退出后手机会重启（~40s 恢复；用户已确认此行为；adb 起后自动连）。
  · 触发阶段 (`sched_setattr`) 的 pselect 竞态：命中率仍不稳定（有时连崩十几把）——失败时手机 panic→40s 重启→重试。
    已给触发前延迟加环境变量 `STAGE34_TRIG_DELAY_US`（默认 300）。
- 证据：`报告/阶段6_v10_uid0可用_20261227_0517.txt`。
- 下一步：在 uid0+pid0+任意内核 rw（hfd 仍可用，SID 还是 shell）下突破 SELinux 域限制：
  1) 试把 cred->security 切到别的域（sid 表在 报告/阶段6_关键SID表_20261227.txt）并测 permission；
  2) 或改 SELinux 内部（hook 列表/ro_after_init 页表 RO 位/policydb）；3) 或 fork 子进程并把它 pid 也置 0。

---

## 0.12 本轮（2026-12-27 续7）：v11–v14 —— SELinux 全局 permissive + 可用 uid=0 root 子进程 ✅

> 证据：`报告/阶段6_v14_完整root可用_总结_20261227_0557.txt`、`报告/阶段6_v14_完整root_20261227_0557.log`、
> `报告/阶段6_v14_root_child_out_20261227_0557.txt`、`报告/阶段6_v14_root_child_sh_20261227_0557.txt`。
> 程序：`probe/stage5.c`（v14，已编译 `probe/stage5`），成功时**无限 sleep 保活**（绝不退出）。
> 用户新增参考：`CDY-GhostLock-KernelSU/`（CDY-TN00，同 4.14.116；其 §17 permissive_map 热换 + cap_bset/inheritable 满能力
> + HKIP commit_creds 登记 + KernelSU LKM 一体化激活，对后续“做成可用 root / 加载模块”很有参考价值）。

### 1) 本轮解法（在 v10 uid0+pid0+configfs kRW 基础上）
1. **v11 SELinux permissive_map 热换**（NOH 4.14.116 反汇编核对）：
   - `policydb` 相对 `_text` = `0x03105d80`；`permissive_map.node` @ `policydb+0x1c0`，`highbit` @ `+0x1c8`。
   - `ebitmap_node`(64B)：next@0, maps[6]@8..0x37, startbit@0x38；EBITMAP_SIZE=0x180(384)。
   - `security_compute_av.cfi` 0x735c0c 内联查 permissive_map：scontext 的 **type 值**（不是 SID）命中→ `avd.flags|=1`；
     `avc_denied` 0x718964 见 avd.flags bit0(AVD_FLAGS_PERMISSIVE) 即放行。
   - NOH type 值（sidtab 解码）：**shell=1153**、init=766、kernel=779、system_server=1165、zygote=1218、
     untrusted_app=1182、adbd=238；全策略最大 type=2671。
   - 做法：在 payload 页偏移 **0x5000** 写入 8 个 fake ebitmap_node（startbit=0,384,…,2688，maps 全 0xff，next 链，覆盖 type 0..3071），
     kwrite `permissive_map.node=fake`、`highbit=3136`，回读确认 `PERM_ARMED`（写未被 HISI_SELINUX_PROT 丢弃）。
2. **v14-b 已缓存 AVC 节点补打 permissive 标记（关键坑）**：
   - permissive_map 只在 AVC **cache miss** 调 security_compute_av 时生效；已缓存的拒绝条目不会变
     （现象：permissive 后 in-process `setgroups`/`chmod` 仍 EPERM，但首次访问的 modprobe 等已放行）。
   - `avc_lookup` 0x718044：`avc_cache.slots[512]` @ `g_text+0x030fd0b8`（hash=(ssid^tsid<<2^tclass<<4)&0x1ff）；
     `avc_node`：ssid@0 tsid@4 tclass@8 avd.allowed@0xc **flags@0x1c**，list.next@0x28（slot 存 `&node->list = node+0x28`）。
   - 做法：kread 4096 字节 slots → 逐条链逐节点读 node；flags|=1 kwrite 回去。实测 267 条链/507 节点全部 patched（bad=0）。
3. **v14-a cred->securebits 清零**（否则 execve 后掉能力）：
   - shell 原始 cred `securebits`（cred+0x24）= **0x2f**（含 bit0 SECURE_NOROOT）→ `cap_bprm_set_creds`（0x70cc0c）
     跳过 root 能力提升 → exec 后 CapEff=0（“/system/bin/sh: can't create …: Permission denied” 的根因）。
   - 把（setresuid 之后的）新 cred+0x24 写 0；之后 execve：permitted=bset|inh=0x7fffffffff、effective=permitted。
4. **v12 fork+exec 子进程（可用 root shell）**：
   - 关键：`copy_process`（+0xef8）调 `hkip_init_task`(0x1274e68) 按子 cred 的 root 形态（uid/euid/suid/caps）
     走 `hvc(0xc6001050,&hkip_uid_root_bits)` 给**子进程 pid** 登记位图 → 子进程 pid≠0 也不再被 HKIP 杀。
   - 实测：`fork()` child pid=10910 uid=0 euid=0 gid=0 egid=0 → `execve("/system/bin/sh","-c","id;…")` 成功：
     `uid=0(root) gid=0(root) groups=0(root) context=u:r:shell:s0`，
     `Uid 0 0 0 0 / Gid 0 0 0 0 / CapPrm=CapEff=CapBnd=0000007fffffffff`，成功写 `/data/local/tmp/root_child_sh.txt`，exit 0。
5. **全局效果**：外部普通 adb shell（uid=2000）也能读 `/proc/sys/kernel/modprobe`、`/proc/sys/kernel/core_pattern`、
   `/sys/fs/selinux/policy`（magic 8cff7cf9 08000000）、`/proc/kallsyms`（地址仍被 kptr_restrict 置 0）→ SELinux 实际全放行。

### 2) 运行时要点 / 坑
- `stage5` v14 成功后 **`for(;;) sleep(600)` 保活**（主线程 pid=0、payload 页 + hfd 持有）。
  **不要 kill/timeout 它**：`policydb.permissive_map.node` 指向 payload 页，进程退出→页释放→SELinux 查策略读悬空内存（可能崩）。
- 触发阶段 pselect 竞态仍在（约 2/3 命中）；失败=panic→~40-60s 重启。重启后直接重跑即可（每 boot 新 slide/新线性映射地址）。
- 一次 boot 内可重跑（成功前可；成功后保持进程别动，别再触发第二次）。
- kmsg 扫描：v14 实测 chmod/setgroups 失败时 dmesg 无 `escalation` 打印 → 确认不是 HKIP 杀，而是 SELinux AVC/能力问题。
- “shell 原始 cred 有 securebits=0x2f”：不是我们写坏的（v10 只改 uid 字段与 caps），是 shell 进程原本如此。

### 3) 产物 & 下一步建议
- 代码：`NOH-AN01-Kit/probe/stage5.c`（v14：在 v10 后依次接 v13 探针→v11 permissive→v14 securebits+AVC patch→v12 fork/exec→保活）。
- 一键脚本：`NOH-AN01-Kit/6-阶段6-临时root.ps1`（推 stage5 → 后台跑 → 轮询日志/子 shell 证据 → 落报告）。
- 下一步（可选方向）：
  1. 把保活进程做成“root 命令服务”（轮询 `/data/local/tmp/root_cmd` → fork+exec `/system/bin/sh -c` → 写 `root_out`），
     即得到用户可交互的临时 root；
  2. 参考 CDY 项目：`cap_bset/inheritable` 满能力 + 部署 `/data/adb` 的 su/ksud + keyring 换 `builtin_trusted_keys`
     加载自签 `.ko`（KernelSU LKM）→ 完整临时 root/KernelSU（需针对 NOH 内核重编模块并做签名绕过，工作量大）；
  3. 如需主线程也恢复真实 pid 并进 HKIP 位图：参考 CDY §15.2（切 init tsec + cap_effective 伪造 SETUID/SETGID，
     调 setresgid/setresuid → commit_creds→hkip_update_xid_root→hvc 登记）；当前子进程自动登记已够用。
- 脚本 `6-阶段6-临时root.ps1` 已端到端实测：一次触发竞态→设备重启（脚本正确提示等 40-60s 重跑，exit 2），
  重跑后 PASS（exit 0，子 shell uid=0 + CapEff=0000007fffffffff）。
  本次 PASS 证据：`报告/阶段6_临时root_20261227_060137.log`、`报告/阶段6_临时root_child_20261227_060137.txt`。

---

## 0.13 本轮（2026-12-27 续8）：v15 —— 完成一键 root 程序（root 命令服务 + su 客户端 + 双脚本）

> 目标达成：`6-阶段6-临时root.ps1` 双击即完成整条链并留下可用的 root；`7-运行root命令.ps1` / `/data/local/tmp/su -c "cmd"` 以 root 执行命令。
> 证据：`报告/阶段6_v15_root命令服务与su_20261227_0613.txt`、`报告/阶段6_临时root_20261227_061250.log`。

### 1) 本轮新增
- **`probe/stage5.c` v15**：在 v14 成功后 fork 一个 **root 命令服务 daemon**（子进程）：
  - 路径 `/data/local/tmp/noh_root.sock`（AF_UNIX SOCK_STREAM，chmod 0666）；daemon 的 uid=0、caps 满、SELinux permissive，
    pid 由 `copy_process→hkip_init_task` 自动登记 HKIP 位图；每条命令再 fork 一个子进程（同样自动登记）exec `/system/bin/sh -c cmd`，
    stdin/stdout/stderr 都接在 socket 上；结束后 daemon 追加 `\n__RC=<n>__\n`。
  - 主进程继续 `for(;;) sleep(600)`；daemon 子进程存活（ppid=stage5 主进程）。主进程被 setsid 脱离 adb 会话（ppid=1）。
- **`probe/nohsu.c` → `probe/nohsu`**：root 客户端。`nohsu -c "cmd"` / `nohsu cmd ...` / `nohsu < script`（从 stdin 读整段脚本）/
  无参数且终端时进入交互 REPL（`# ` 提示符）。剥掉尾部 `__RC=` 行并把其数值作为退出码。
- **`6-阶段6-临时root.ps1`（更新）**：推送 stage5 + nohsu → `setsid /data/local/tmp/stage5 > stdout 2>&1 < /dev/null &` 后台启动 →
  轮询 `/data/local/tmp/stage34.log` 判 PASS → 拉证据 → 用 `nohsu < .nohcmd` 验证 root 服务（id/attr/status）→ 顺手 `ln -sf nohsu /data/local/tmp/su`。
  设备掉线（竞态 panic 重启）会提示等 40-60 秒再双击（exit 2）。
- **`7-运行root命令.ps1`（新增）**：双击后提示输入命令（或 `-Command "id"`）；把命令写临时文件 push 成 `/data/local/tmp/.nohcmd`，
  再 `adb shell "/data/local/tmp/nohsu < /data/local/tmp/.nohcmd"`（避免引号转义问题），打印输出与退出码。

### 2) 实测（真机）
- 端到端多次：`6-阶段6-临时root.ps1` PASS 共 3 次（不同 boot）；竞态重启 2 次（exit 2 提示正确）；
  setsid 版：1 次竞态重启 → 重跑 PASS；no-timeout 版：直接 PASS。
- `su -c "id; ..."`（在 adb shell 里，uid=2000）→ `uid=0(root) gid=0(root) groups=0(root) context=u:r:shell:s0`，
  `CapEff/CapPrm/CapBnd=0000007fffffffff`，可读 `perf_event_paranoid=3`、`ls -ld /data/adb` 成功。
- 退出码传递：`nohsu -c "id; exit 7"` → 客户端退出码 7；连续多条命令正常（daemon 每命令 fork）。
- setsid 后 `stage5` 主进程 ppid=1（脱离 adb 会话），daemon 子进程 ppid=stage5；socket `srw-rw-rw- root shell`。
- `/data/local/tmp/su -> nohsu` 软链可用。

### 3) 使用/注意
- 每次开机重跑 `6-阶段6-临时root.ps1`（slide/线性映射/所有地址随机）；重启即恢复原状（不刷机、verifiedbootstate 不变）。
- 成功后**不要 kill 后台 stage5 进程**（它持有 payload 页，permissive_map 指向那里）；要结束时重启手机即可。
- 若 adb shell 想直接敲命令：`/data/local/tmp/su -c "命令"` 或 `/data/local/tmp/su`（交互，需 tty）。
- 下一步（可选，向 KernelSU / 更“标准 root”靠）：
  1. 参考 CDY：keyring holder + 临时换 `builtin_trusted_keys` 加载自签 `.ko`（需针对 NOH 4.14.116 重新编译 KernelSU 模块）；
  2. 或部署 `/data/adb/su` 等壳脚本（现在 su 只是我们的客户端，依赖 stage5 存活）；
  3. 或把 `6` 脚本打包成设备侧单文件（类似 `cdy_activate`，用 .incbin 内嵌 stage5+nohsu）减少电脑依赖。

---

## 0.14 本轮（2026-12-27 续9）：v16 —— 安卓 App 一键 root（无需电脑）真机成功 ✅

> 证据：`报告/阶段6_v16_app一键root成功_20261227_0704.txt`、`报告/阶段6_v16_app_agent_log_20261227_0704.log`。
> 产物：`NOH-AN01-Kit/NOH-Root.apk`（App 源码 `NOH-AN01-Kit/app/`）；`probe/stage5.c` 现为 v16。

### 1) 关键突破：不依赖 tracefs 的 KASLR slide 泄漏（app 域可用）
- 背景：实测 `untrusted_app_27`（targetSdk 28）**不能读 tracefs**（EACCES）、不能读 kallsyms；但**可以**
  打开 `/dev/ashmem`、`/proc/self/mem` 与子进程 `/proc/<pid>/mem`、执行自己数据目录里的二进制、
  `sched_setattr`、`clone` 1500 子进程——唯一卡点就是 slide 泄漏。其 seccomp 会 SIGSYS 杀未白名单 syscall（mount/reboot 等）。
- 解法：**PRFM（EL0 可执行）计时侧信道**：
  - `mrs cntvct_el0` 计时；对 128GB KIMAGE 窗口 `[0xffffff8000000000, 0xffffffa000000000)` 按 2MB 步长（65536 块）
    每块 `REPS=4096` 次 `prfm pldl1keep`，取 `PASSES=3` 的 min。
  - 全表 median≈92 ticks；阈值 `thr=median/2`；找**最长连续 ≤thr 块段**（run）。
  - 干净实测：内核镜像（image_size 0x34d8000）区间 run=**20**（其后 2 块 mid 69/71、再 4 块低，整体 26 块在镜像内），
    固定低值区（0xffffff8008… 附近的其它映射）最长 run≤16 ⇒ 唯一可辨。
  - 公式：首个低块 `B0`；镜像起始在 2MB 块内固定偏移 0x80000 ⇒ `image_start = B0 - 0x180000`；
    `slide = image_start - 0xffffff8008080000`（2MB 对齐）。
  - 质量门限（防噪声）：`10 ≤ run ≤ 40` 且 `low_cnt ≤ 1200` 且 `median ≥ 30`，否则重试（最多 6 次，每次间隔 1.2s）。
    实测见过一次噪声（median=208, run=404）被拒绝后重试成功。
  - 验证：3 个不同 boot 与 tracefs 基准完全一致（0x1985600000 / 0x83ec00000 / 0xc01a00000 等）；
    在 app 进程内（untrusted_app_27）同样得到与 tracefs 一致的值（0x83ec00000）。
  - 实现：`stage5.c` 新增 `leak_slide_prefetch()`；`leak_slide()`（tracefs）失败时自动回退；约 6-10 秒。
  - 调试工具：`probe/stage1_prefetch_x.c`（`s1x`，可单独跑校准/全窗扫描）。

### 2) 关键突破：清掉 app 继承的 seccomp（v16）
- 背景：从 App 进程 fork/exec 的 root daemon 会继承 zygote 给 app 装的 seccomp filter：`mount` 等未白名单 syscall 直接
  `Bad system call`（SIGSYS 杀进程）。
- 位置（`__secure_computing.cfi` 0x25b794 反汇编 + 头文件核对）：
  - `task+0x000` = thread_info.flags（**TIF_SECCOMP=bit11**，`_TIF_SECCOMP=0x800`）
  - `task+0xa28` = `seccomp.mode`（2=filter），`task+0xa30` = `seccomp.filter`
- v16 在 fork daemon 前：清 flags bit11、mode=0、filter=NULL（实测日志 `flags=0x800->0 mode=2->0`）。
  之后 daemon 及其子进程无 seccomp：`mount -t tmpfs` / `touch` / `umount` 全部成功（MNT_OK/TOUCH_OK/UMOUNT_OK）。
- 注意：root daemon 的 mount 只在它自己的 mount namespace 生效（外部 shell 看不到），所以“全局 su 注入/模块挂载”暂不成立。

### 3) 安卓 App：NOH-Root.apk
- 源码：`NOH-AN01-Kit/app/`（`MainActivity.java` + `build.sh`，assets 内嵌 `noh_agent`(=stage5 v16) 与 `nohsu`）。
- 流程：打开 App → 自动（或点“一键 Root”）把 agent 拷到 `files/noh_agent` 并启动（env `NOH_APP=1`，日志写 `files/noh_agent.log`）
  → 轮询日志（每 1.5s，内容变了才刷新 UI，减小干扰）→ 看到 `NOH_ROOT_READY` 后连接 `/data/local/tmp/noh_root.sock`（android.net.LocalSocket）
  → 状态显示“已 root ✓” → 通过 daemon 部署 `/data/local/tmp/nohsu` + 软链 `/data/local/tmp/su` + chmod 0777 /data/local/tmp。
- App 内“以 root 执行命令”输入框走同一 socket 协议（命令+`\n`，读输出）。
- 注意：屏幕熄灭会被华为 PG（PowerGenie）冻结 app → 需亮屏/前台（App 已加 FLAG_KEEP_SCREEN_ON）；root 后不要杀 App/agent 进程。
- 首次安装后若 `am start` 启动失败/包不可见：等 boot_completed 后再 `adb install -r` 一次即可（本轮遇到过一次）。
- stage5.c 新增 env：`STAGE6_DIAG=1` 才跑 v13 诊断（setgroups/chmod/kmsg）；`NOH_APP=1` 跳过 v12 诊断块（避免 seccomp SIGSYS），
  改由 `NOH_ROOT_READY` 标记判定成功；`argv[1]` 可指定日志路径。宿主脚本 6/7 仍用 tracefs + v12 判定，保持不变。

### 4) 实测记录（真机）
- boot 87de90ca：app 成功（首次）；boot 302e331d：app 成功 + v16 seccomp 清理 + mount 测试 OK。
- 中间多次因 pselect 竞态（约 2/3 命中）panic 重启（脚本/人工重试即可）；也遇到一次“干净未命中”（hijack 检查 r1==0 → FAIL 退出）。
- root 输出：`uid=0(root) gid=0(root) ... context=u:r:untrusted_app_27:s0:c188,...`，`CapEff=0000007fffffffff`，
  `/sys/fs/selinux/policy` 可读（8cff7cf9）。

### 5) KernelSU 级 LKM 的可行性调查（未继续）
- 已核对：`__ksymtab`/`__kcrctab` 表可推出各导出符号 CRC；CDY 模块 38 个导入符号在 NOH 全部导出；
  `module_layout` 导出；`builtin_trusted_keys` @ 0x030e4880 存在（可仿 CDY 换 keyring 绕过 MODULE_SIG_FORCE）；
  vermagic=`4.14.116 SMP preempt mod_unload modversions aarch64`；CFI 可用 CDY 的 page-aligned `__cfi_check` 桩。
- **但**：用 vanilla 4.14.116 + NOH config 生成头文件后，`cred` 布局能对上（security 0x78 / user_ns 0x88），
  而 `task_struct`（本地 sizeof 3584 vs NOH 4224；cred 0x6d8 vs NOH 0x978；pid 0x530 vs 0x7b0）和 `struct file`
  （private_data 0x108 vs NOH 0x118）等被华为改过 ⇒ 直接用 vanilla 头编译的 LKM 偏移不对；需要拿到 NOH 内核源码/头文件
  （或大规模重建结构体）才能安全编译 KernelSU 类 LKM。本轮选择先做用户态一等公民（root daemon + su + App）路线。

### 6) 当前状态/下一步
- 设备当前 boot 302e331d 已由 App 一键 root，daemon + `/data/local/tmp/su` 可用。
- 可选下一步：① 找 NOH 对应内核源码（华为开源）重建头文件 → 编译 KernelSU 风格 LKM（module 签名用 keyring 换 builtin_trusted_keys）；
  ② 降低 pselect 竞态失败率（如在 pselect 返回后立即触发的相位锁定）；③ App 增加前台服务保活/通知；④ 全局 su 注入（需共享挂载命名空间方案）。

---

## 0.15 本轮（2026-12-27 续10）：v17 —— Magisk 式全局 su（/system/bin/su）+ App 一键 root 完整收官

> 背景：KernelSU 级 LKM 受限于 NOH 的华为定制结构体（§0.14 第 5 节），按用户要求改走 **Magisk 式** 路线：
> 全局 `su` + magic mount（overlayfs）+ `/data/adb/magisk|modules` 布局，全部由 App 一键 root 后自动部署。
> 证据：`报告/阶段6_v17_Magisk式su_App一键root_成功_20261227_0802.txt`、`报告/阶段6_v17_magisk_mount_20261227.log`。

### 1) 实现（全部新增/改动）
- **`probe/nohsu.c`**（同时是 `su`）升级为 Magisk 风格客户端：
  - `su -v` → `NOH-Magisk 1.0 (temporary root: GhostLock + SELinux permissive)`
  - `su -c "cmd"`（line 协议，剥 `__RC=` 行并作为退出码）
  - `su 0 <argv...>`（KernelSU/Magisk 常见形式；argv 逐项单引号转义后交给 sh -c，保持参数原样）
  - 无参数 → 交互/管道 shell：发 `!SHELL\n` 后 poll 双向转发 stdio ↔ socket（支持 `echo id | su`、libsu 风格管道）
- **`stage5.c` daemon**：新增 `!SHELL` 模式（fork `/system/bin/sh` 并把 socket 作为 stdio）；读命令行改为**逐字节读**（避免一次 read 把 `!SHELL` 后面的 shell 输入一起吞掉）。
- **`probe/magisk_mount.c`**（新）：Magisk 式 magic mount：
  1. `setns(/proc/1/ns/mnt)` 进入 init 挂载命名空间；**关键**：setns 只换 mnt_ns 不换 `fs->root`，随后 `chroot("/proc/1/root") + chdir("/")` 把 fs 根切到 init 的 root；
  2. 建 `/data/adb/modules`、`/data/adb/magisk`、`/data/adb/magisk/ovl`；`/data/adb/magisk/su` 存一份 su；
  3. 用 overlayfs 覆盖 `/system/bin`（lower=原目录，upper 仅 su）：
     - `/data`（f2fs）被 NOH overlayfs 判为"not supported as upperdir"（dmesg 明证），自动回退为在 `/data/adb/magisk/ovl/bin_tmpfs` 挂 8MB tmpfs 作 upper/work；
     - **umask(022) + 显式 chmod 0755**（关键坑：app 进程 umask=077 让 upperdir/合并目录变 0700，adbd 降权后的 uid=2000 shell 执行 `/system/bin/sh` 会 EACCES——曾导致 adb shell 全挂）；
  4. 自检 stat/open/fork+execl `/system/bin/sh`（结果写 `/data/local/tmp/magisk_mount.log`，含 kmsg 转储用于排障）。
- **App（NOH-Root.apk）**：assets 增加 `magisk_mount`；一键 root 成功后部署 `nohsu`/`su` 软链并执行 `magisk_mount /data/local/tmp/nohsu`（自动获得 `/system/bin/su`）。

### 2) 真机实测（boot 1a56c8c4）
- adb shell（uid=2000）：`which su` → `/system/bin/su`；`su -v` → NOH-Magisk 1.0；
  `su -c id` → uid=0 + `CapEff/CapPrm=0000007fffffffff`；`su 0 sh -c "echo ARGV_OK; id"` ✓；
  `printf "id\n...\nexit\n" | su` ✓；`su -c "mount -t tmpfs ... && umount"` → MNT_OK/UMNT_OK ✓（daemon 无 seccomp）。
- 第三方 App `com.noh.probe`（untrusted_app_27，仍带 app seccomp）：
  `/system/bin/su -c "id; echo APP_SU_OK"` 与 `su 0 sh -c "echo APP_ARGV_OK; id"` 均成功返回 uid=0 输出 → 普通应用也能用 su。
- 挂载：`overlay /system/bin ... upperdir=/data/adb/magisk/ovl/bin_tmpfs/up`；
  目录 `/data/adb/magisk`、`/data/adb/modules` 已建（root 0700 下）。
- 复现过的坑与修复：app 路径下 overlay 后 adb shell EACCES（umask=077 → upperdir 0700）→ 加 umask(022)/chmod 后正常。

### 3) 当前边界
- 仍是**临时 root**（每 boot 需重跑 App 一次；重启后 overlay/daemon 全部消失，/data/adb 目录保留）。
- `/data/adb/modules` 目录已建，但未实现 Magisk 模块挂载（post-fs-data/service.sh 由 init 调 magiskd 的逻辑没有，因为无持久化启动）。
- 没做真正的 MagiskSU 授权策略（任意本地进程都能连 socket 拿 root——permissive 下本来也拦不住；如需可按 SO_PEERCRED 加白名单）。
- 设备当前 boot 处于 App-root + 全局 su 激活状态。

---

## 0.16 本轮（2026-12-27 续11）：KernelSU LKM 路线打通 ✅（用 Code_Opensource 真源码编译）；Magisk 方案保留并回归通过

> 目标：保留 Magisk 方案；用用户新增的 `Code_Opensource/`（NOH 内核源码）解决之前卡住的 KernelSU LKM（结构体不匹配）。
> 结果：**kernelsu_noh.ko 真机加载成功，KernelSU 管理器（v3.1.0 32302 补丁版）显示“工作中 32302 / 超级用户 1 / 内核 4.14.116”，
> sucompat 重定向 /system/bin/su→/data/adb/su 成功，su -c id 得到 uid=0 + 全满能力 + u:r:shell:s0**。
> 证据：`NOH-AN01-Kit/报告/阶段6_KernelSU_20261227_084703.txt`、`…管理器界面_20261227_0847.png`（截图）。
> 一键脚本：`NOH-AN01-Kit/8-内核SU模式.ps1`；资产在 `NOH-AN01-Kit/ksu/`，源码与构建记录在 `NOH-AN01-Kit/ksu/src/`。

### 1) 源码验证（Code_Opensource = 本机内核源码）
- `Code_Opensource/kernel`：4.14.116，platform=baltimore，`merge_baltimore_defconfig` 与真机 `/proc/config.gz` 仅差 21 项
  （CFI/LTO/MODULE_SIG_FORCE/SYSTEM_TRUSTED_KEYRING/RPMB 等发行版配置；真机 config 为准）。
- 用真机 config 生成头文件（`_work/kgen_noh`，2262 个 CONFIG），zig cc 编译 `layouttest.c` 静态断言核对：
  `sizeof(task_struct)=4224`、`task.cred=0x978`、`real_cred=0x970`、`comm=0x980`、`pi_lock=0xa60`、`pid=0x7b0`、`mm=0x700`、
  `tasks=0x6b0`、`usage=0x28`、`prio=0x130`、`seccomp.mode=0xa28`、`seccomp.filter=0xa30`、`atomic_flags=0x778`、
  `task_works=0xa10`、`thread_info.flags=0x0`；`cred.uid=4…securebits=0x24…cap_eff=0x38…security=0x78…user_ns=0x88`、
  `sizeof(cred)=168`（cred_jar 按 64B 对齐 = 192 ✓）；`file.f_op=0x28`、`private_data=0x118`、`f_flags=0x58`、`f_mode=0x5c`；
  `file_operations` read0x10/write0x18/unlocked_ioctl0x48/mmap0x58/open0x60/release0x70（4.14 无 mmap_supported_flags，与 §0.8 相符）；
  `sizeof(struct module)=832`、`module.cfi_check=232`、`init=376`、`exit=784`、`arch=544`。
  只有旧的 `sizeof(cred)==0xc0` 断言是误解（那是 slab 对齐后的 cred_jar objsize）。
- 其他源码核对：HKIP `critdata.c`（pid==0 → hkip_get_bit 返回 def=true、hkip_set_task_bit 跳过、commit_creds 里 `hkip_update_xid_root`
  → hkip_hvc4(HKIP_HVC_ROWM_SET_BIT,bits,pid,val)）；`sys_enter` tracepoint 存在（`__tracepoint_ptr_sys_enter`）且
  `tracepoint_probe_register` 会调 `syscall_regfunc` 给所有线程置 `TIF_SYSCALL_TRACEPOINT`（虽然 FTRACE_SYSCALLS=n 也可用）。
- `certificates/system_keyring.c`：`verify_pkcs7_signature(..., VERIFYING_MODULE_SIGNATURE)` 在 trusted_keys=NULL 时用静态指针
  `builtin_trusted_keys`（`g_text+0x030e4880`，KALLSYMS_ALL 可见）；`commit_creds` → `hkip_update_xid_root` 走 hvc 登记位图（合法 root 形态）。
- 注意 `module_sig_check` 里的 `sig_enforce` 被编译期常量折叠（static bool=true 且 module_param 被 #ifndef 掉），所以不能靠清变量绕过，
  走 CDY 的 builtin_trusted_keys 热换路线。

### 2) 模块构建（单翻译单元，无需 kbuild/modpost）
- 文件：`NOH-AN01-Kit/ksu/src/{ksu_noh.c, extra.inc, build_ksu.sh, README.md}`（`extra.inc` = `.modinfo`/`__this_module`/`__versions` 占位 +
  `.plt`/`.init.plt` 空段 + `.text.cfi`(align 4096) 的 `__cfi_check: ret` 桩）；zig 0.17.1（clang 22.1.8）。
- 编译标志：`-O2 -mcmodel=large -fno-pic -fno-stack-protector -fno-builtin -fno-omit-frame-pointer -fno-asynchronous-unwind-tables
  -mno-outline-atomics -mgeneral-regs-only -D__KERNEL__ -DMODULE -DKBUILD_MODNAME='"kernelsu_noh"'` + 内核 include 顺序。
- 因为 zig 链接器不支持 `-r`，直接把所有内容编成**单个可重定位 ELF**（`.ko` 本质即 ET_REL）：
  `.text`(align4, 0x…)、`.plt`(flags ax, 1B)、`.init.plt`(ax,1B)、`.text.cfi`(align 4096, `__cfi_check` st_value=0)、
  `.gnu.linkonce.this_module`(0x340=832)、`.modinfo`(含 vermagic=`4.14.116 SMP preempt mod_unload modversions aarch64`、name/license/...)、
  `__versions`(64B: `{0,"noh_ksu_dummy"}`)。
- 重定位只用内核支持的 MOVW_UABS_G0_NC/G1_NC/G2_NC/G3、ADR_PREL_LO21、LD_PREL_LO19、ABS64、PREL32；无 CALL26（mcmodel=large 用 movz/movk+blr）。
- 37 个未定义符号全部在 NOH `__ksymtab` 导出（kallsyms_lookup_name/prepare_creds/commit_creds/tracepoint_probe_register/
  for_each_kernel_tracepoint/iterate_fd/anon_inode_getfd/memstart_addr 等；最后一轮新增的 `memstart_addr` 也是导出的）。
- MODVERSIONS 绕过原理：`check_version()` 对 `__versions` 里找不到的符号只 `pr_warn_once("no symbol version for %s")` 后 return 1；
  versindex!=0（有 __versions 段）即可，dmesg 实测只有 `kernelsu_noh: no symbol version for module_layout` + out-of-tree taint，无 `verification failed`。
- 签名：openssl 4.1 `cms -sign -binary -noattr -nosmimecap -nocerts -md sha512 -signer ksu_noh_cert.pem -inkey ksu_noh_key.pem -outform DER`，
  结构与 CDY 的 sign-file 输出逐字段一致；追加 `[unsigned][sig(410B)][module_signature 12B: 0,0,2,0,0,0,0,0 + be32 siglen][~Module signature appended~\n]`，
  产物 `ksu/kernelsu_noh.ko`（285698B）；证书 `ksu/ksu_noh_cert.der`（RSA2048/SHA256 自签，CN=NOH KernelSU signing，10 年）。

### 3) 加载流程（stage5.c v18，仅 `NOH_KSU=1` 时启用）
- 位置：v16 清 seccomp 后、v15 root daemon 之后、`NOH_ROOT_READY` 之前，调用 `ksu_try_load_module(hfd, taskp)`：
  1) 读 `/data/local/tmp/kernelsu_noh_cert.der` 和 `kernelsu_noh.ko`（可用 `NOH_KSU_KO`/`NOH_KSU_CERT` 覆盖路径）；
  2) `syscall(219 keyctl, KEYCTL_JOIN_SESSION_KEYRING=1, "noh_ksu_ring")`；
  3) `syscall(217 add_key, "asymmetric", NULL, cert_der, len, KEY_SPEC_SESSION_KEYRING=-3)`；
  4) 重新 kread `taskp+0x978` 拿 commit 后的 cred；kread `cred+0x58` 得 session_keyring 指针；
  5) kread `builtin_trusted_keys` (g_text+0x030e4880) 得原值 → kwrite 为 session_keyring → 回读确认 → `syscall(105 init_module, ko, len, "")`
     → 立即 kwrite 还原原值 → 读 `/proc/modules` 打日志 → `[+] NOH_KSU_LOADED module=kernelsu_noh`。
- 实测 dmesg：`kernelsu_noh: no symbol version for module_layout`、`loading out-of-tree module taints kernel`、
  `kernelsu_noh: resolved sids: shell=1580 su=1593`、`loaded: uapi=6 ver=32302 tp=ffffff8d0c3e3168`、
  `initcall init_module+0x0/0x240 [kernelsu_noh] returned 0 after 61855 usecs`。
- 注意：模块导出 `__cfi_check` 页对齐桩，否则内核 CFI 间接调回调会 BUG；`ksu_noh_init` 用 kallsyms 解析 `work_exited`、
  `security_context_to_sid`（shell/su SID，su 不存在则回退 shell）。

### 4) 实测结果（boot 2026-12-27 08:45 左右，slide=0xd01400000）
- 脚本 8 端到端 PASS（期间遇到 1 次 pselect 竞态重启，第二次成功）；部署 `/data/adb`（chmod 0711 /data/adb、0700 /data/adb/ksu、0755 su/ksud，
  chcon system_file），APK `me.weishu.kernelsu` 安装 Success。
- `ksu_test`（uid=2000 shell）：`PRCTL_VER reply=0xdeadbeef ver=32302 flags=0x5`、`PRCTL_FD fd=3`、`IOCTL_INFO version=32302 flags=0x5`。
- **sucompat 修复（本轮关键）**：第一次测试时 `su -v` 仍是 Magisk 客户端 → 定位为 4.14 arm64 fork 清 AF 位导致
  `__copy_from_user_inatomic` 读 mksh 子进程冷 COW 堆路径失败而跳过重定向（与 CDY §18.1 笔记一致）。
  已在 `ksu_noh.c` 增加 `ksu_user_page_kaddr()`（pgd→p4d→pud→pmd→pte，拒绝 pmd_sect/非 present；写要求 pte_write）+
  `ksu_copy_from_user_safe()`/`ksu_copy_to_user_safe()`，inatomic 失败时经 `__va(pte_pfn<<12)` 线性映射读写。
  重测：`su -v` → `3.1.0:KernelSU`；`su -c "id; …"` → `uid=0(root) gid=0(root) … context=u:r:shell:s0`，
  `CapInh/CapPrm/CapEff/CapBnd/CapAmb = 0000007fffffffff`（KernelSU 路径比 Magisk 路径还多 CapInh/CapAmb 全满）。
- KernelSU 管理器：安装后启动 `me.weishu.kernelsu/.ui.MainActivity`，截图显示
  **“工作中 版本: 32302 / 超级用户 1 / 模块 0 / 内核版本 4.14.116 / 管理器版本 v3.1.0 (32302)”**（“发现新版本 32767”是联网提示）。
- `su -c "/data/adb/ksu/bin/ksud --version"` → `ksud 3.1.0`；`/proc/modules`: `kernelsu_noh 81920 0 - Live 0x0 (O)`。
- **Magisk 方案回归**：重启（清掉模块）后跑 `6-阶段6-临时root.ps1`（不设 NOH_KSU）→ 经历 4 次竞态重启后第 5 次 PASS
  （v12 子 shell uid=0 + CapEff=0000007fffffffff；root 命令服务 NOHSU_OK）。
  ⇒ stage5 v18 对默认 Magisk 流程无影响；`NOH-Root.apk`（内嵌 stage5 v17/nohsu/magisk_mount）未改动。

### 5) 资产与脚本
- `NOH-AN01-Kit/8-内核SU模式.ps1`（UTF-8 BOM）：检测 stale `stage5` → 自动 `adb reboot` 等 boot+uptime≥60（`-NoReboot` 可关）→
  推送 stage5/nohsu/ko/cert/ksu_test/ksu_su/ksud_bin/deploy.sh/verify.sh → `NOH_KSU=1 setsid ./stage5` →
  轮询 `NOH_KSU_LOADED`+`NOH_ROOT_READY` → 经 nohsu 执行 `noh_ksu_deploy.sh` → `adb install -r KernelSU_manager.apk`
  （签名冲突时自动 uninstall 再装）→ 跑 `noh_ksu_verify.sh` → PASS 条件含 `3.1.0:KernelSU`、`ver=32302`、uid=0+CapEff、
  `kernelsu_noh` 行；报告落 `报告/阶段6_KernelSU_<ts>.txt` + `阶段6_KernelSU_stage5_<ts>.log`。退出码 0/1/2（2=竞态重启需重试）。
- `ksu/KernelSU_manager.apk` = CDY 的 `KernelSU_v3.1.0_32302_cdy.apk`（sha256 d17e753d…，libksud 已打补丁用 prctl GET_FD 避开 app seccomp）；
  `ksu/su`（=CDY su_static，sha256 38cd2524…，同时兼容 prctl GRANT_ROOT 与 /dev/ksu_hbn 路径，本机走 prctl）；
  `ksu/ksud`（=CDY ksud_bin，sha256 2211e8cc…）；`ksu/ksu_test`（本机编译）。
- 模块里注意：`KSU_SHELL_SID` 仍由 `security_context_to_sid("u:r:shell:s0")` 动态解析；NOH 本 boot shell=1580、su=1593（每 boot sidtab 动态分配，不要写死）。

### 6) 当前状态 / 注意
- 本轮结束时设备处于 **Magisk 方案 root 状态**（最后一次跑的是脚本 6 PASS；stage5 pid=0 存活，daemon socket 在线）。
  `me.weishu.kernelsu` 管理器 APK 已安装（重启后打开会显示未工作，重跑脚本 8 即恢复 KernelSU）。
- 两个方案同为**临时 root**，重启即恢复；同一开机只能跑其中一条利用链（都要占用 payload 页/permissive_map），
  已在一条链成功后不要再触发；成功期间不要 kill 后台 stage5（持有 payload 页 + permissive_map 指向它）。
- `/data/adb` 的 0711 与 `/data/adb/ksu`(0700)、`/data/adb/su`(0755)、`/data/adb/ksu/bin/ksud`(0755) 是持久化在 /data 的
  （脚本 8 部署）；对 Magisk 方案无影响（已回归验证脚本 6 PASS）。
- 竞态：本轮实测触发阶段失败率偏高（KSU 首次 1 次失败后成功；Magisk 回归 4 次失败后成功）——仍是 pselect 空档竞态，重试即可（脚本 8 会自动等稳定）。
- 可选后续：① 把 KernelSU 模式也做进 `NOH-Root.apk`（内嵌 ko/cert/su/ksud，加载后调 Intent 安装管理器 APK）；
  ② 让 KernelSU 的模块挂载（`ksud post-fs-data/services`、/data/adb/modules）真正跑起来（需要开机阶段注入或 App 启动时调用 ksud）；
  ③ Magisk 式模块（/data/adb/magisk 脚本）与 KernelSU 模块并存策略；④ 降低 pselect 竞态失败率。

---

## 0.17 本轮（2026-12-27 续12）：App 集成双模式（Magisk + KernelSU）+ UI 美化 ✅

> `NOH-AN01-Kit/NOH-Root.apk` v2.0（versionCode 2，11,412,171B）—— 打开显示两个模式卡片，全新深色 UI，两种模式都已在真机 App 内实测通过。
> 源码：`NOH-AN01-Kit/app/src/com/noh/root/MainActivity.java`（v2，旧版备份 `_work/ksu_noh/MainActivity.v1.java`）、`AndroidManifest.xml`、`build.sh`。
> 证据截图：`报告/阶段6_App双模式_*.png`、`阶段6_App打开KernelSU管理器_*.png`、`阶段6_App命令执行id_*.png`。

### 1) 实现（MainActivity v2）
- **双模式选择**：`selectedMode`（magisk/ksu）存 SharedPreferences("noh","mode")；两张 `ModeCard`（M/K 圆徽章+标题+描述+「已选择」），
  选中高亮边框/浅色底，点击切换（busy/rooted 时锁定）。
- **启动流程**：
  - 公共：`copyAsset("noh_agent")`→filesDir，`ProcessBuilder(agent, logfile)`，env `NOH_APP=1`，轮询 log 更新终端日志与状态阶段。
  - Magisk：部署 `/data/local/tmp/nohsu` + `su` 软链 + 0777，跑 `magisk_mount`（overlayfs `/system/bin/su`），要求输出 DEPLOY_OK。
  - KernelSU：另复制资产 `kernelsu_noh.ko`/`ksu_noh_cert.der` 到 filesDir，env 增加 `NOH_KSU=1`、`NOH_KSU_KO`、`NOH_KSU_CERT`；
    成功后经 root 服务部署 `/data/adb/{su,ksu/bin/{su,ksud}}`（0711/0700/0755 + chcon），把内置 `KernelSU_manager.apk` 复制到
    `/data/local/tmp` 并 **`pm install -r` 静默安装**（实测 root daemon 调 pm install 可行，Success，无需 FileProvider）；
    然后自检 `grep kernelsu_noh /proc/modules; /data/adb/su -v; /data/adb/ksu/bin/ksud --version`。
  - 成功状态：`rooted=true, activeMode=mode`；状态卡显示「已 Root · X 模式 ✓」+ 对应说明，显示命令框、「重启手机」按钮；
    KernelSU 模式额外显示「打开 KernelSU 管理器」（`getLaunchIntentForPackage("me.weishu.kernelsu")`）。
- **状态检测**（onCreate/onResume）：probeSocket() 通 → `rootCmd("cat /proc/modules | grep -c kernelsu_noh")` 判定 KSU/Magisk，
  同步 `selectedMode=activeMode`；Magisk 另用 `rootCmd("/system/bin/su -v")` 判断 overlay su 是否就绪；否则未 Root，卡片可选。
- **命令框**：沿用 rootCmd(socket) 协议；EditText 设 `IME_ACTION_GO` + OnEditorActionListener（回车/前往即执行）；
  键盘遮挡改用 Manifest `windowSoftInputMode="adjustPan"` + 深色输入框。注意：执行后日志在键盘打开时处于下方，收起键盘可见（已自动 fullScroll）。
- **重启按钮**：AlertDialog 确认 → 后台 `rootCmd("reboot")`（daemon 已清 seccomp/满能力，实测有效）。
- **UI**：纯代码构建（无 XML 布局/资源）：深色 palette（bg #0B1220、card #121C2F、Magisk #2FD07F、KSU #5B8CFF）、
  GradientDrawable 圆角/描边/渐变按钮、RippleDrawable 水波纹、状态圆点、等宽终端日志卡（可选中/清空）、页脚提示；
  Manifest 主题 `@android:style/Theme.Material.NoActionBar`、版本 2.0。
- **构建**：`app/build.sh` 增加把 `../ksu/{kernelsu_noh.ko,ksu_noh_cert.der,su→ksu_su,ksud,KernelSU_manager.apk}` 复制进入 assets；
  `app/assets/` 现含 8 个资产（总 ~12.7MB），APK 11.4MB。

### 2) 真机实测
- 安装：`adb install -r NOH-Root.apk` Success（同 key 覆盖旧版）。
- **App Magisk 模式**：启动一次成功 → 状态「已 Root · Magisk 模式 ✓ / 全局 su 与 overlayfs 已就绪」；日志含 `magisk_mount OK: /system/bin/su is ready`、`DEPLOY_OK`；
  `su -v`（adb shell）→ `NOH-Magisk 1.0`；App 命令框输入 `id` 按键盘「前往」→ 日志追加 `$ id` / `uid=0(root) ... context=u:r:untrusted_app_27:s0:…`。
- **重启按钮**：弹窗「重启手机？」取消/重启 → 点重启后 adb 掉线、手机重启成功。
- **App KernelSU 模式**（最终 APK）：首次触发竞态重启，重启后重新打开 App（记住 KernelSU 选择）再点启动成功：
  - 界面「已 Root · KernelSU 模式 ✓ / 内核模块 kernelsu_noh 已加载 · 命令服务在线」；
  - 日志自检：`kernelsu_noh 81920 0 - Live 0x0 (O)`、`3.1.0:KernelSU`、`ksud 3.1.0`；
  - Adb：`/system/bin/su -v` → `3.1.0:KernelSU`；`/data/adb/su -c id` → uid=0 … context=u:r:shell:s0；
  - 「打开 KernelSU 管理器」按钮 → `me.weishu.kernelsu/.ui.MainActivity` 显示「工作中 32302 / 超级用户 1 / 内核 4.14.116」。
- 键盘：首次弹百度输入法隐私提示（系统行为，点同意即可）；同意后输入框上方命令栏在键盘弹出时保持可见（adjustPan 生效），
  键盘右下角显示「前往」，点击即执行。

### 3) 已知限制/注意
- **成功后不要 force-stop/杀 App**：agent 是 App 的子进程且持有 payload 页/permissive_map；实测 `am force-stop com.noh.root`
  会连 agent 一起杀掉 → 内核随即崩溃重启。App 页脚已有“成功后请勿关闭本 App”。想换模式用「重启手机」。
  （可选改进：agent 在 NOH_APP=1 时 setsid()/双 fork 脱离 App 的进程组，降低被一起杀掉的风险。）
- 触发阶段仍有约 1/3 概率竞态重启；App 内提示「本次未成功（没命中会重启手机，等它回来后重试）」，重启后重开 App 再点启动即可（模式选择会记住）。
- 同一开机只能跑一条利用链；已 root 后 App 锁定模式卡片，切模式需重启。
- 设备当前状态：本轮结束时设备为 **App 启动的 KernelSU 模式已 root**（agent 存活，App 在前台；不要 force-stop；KernelSU 管理器已安装并可打开）。

---

## 0.18 本轮（2026-12-27 续13）：项目存档仓库 + 大文件单独归档 + Release v2.0 ✅

### 1) 存档仓库 `D:\AI Project\archive\NOH-AN01-Archive\`（纯文字，git 仓库，tag `v2.0`）
- 结构：`README.md`（接手总入口）、`MANIFEST.tsv`（每个文件的 归档路径/原路径/类别/大小/SHA256）、`RELEASE_NOTES.md`、`docs/`（HANDOFF.md、port-plan、target.conf、kallsyms）、`kit/`（NOH-AN01-Kit 全部文字文件：1–8 ps1、说明.md、probe/*.c、ks/*.h、ksu/src/*、app 源码、dev/*、≤1MB 文本报告）、`work/`（_work 文字文件：脚本、config.txt、kgen_noh 头文件、ksu_noh 源码/PEM、ksrc 测试文件等）、`refs/`（三个参考项目的文字版，已简化合并）与 `refs/README.md`（参考摘要 + CVE 仓库 prompt-injection 警告）+ 三个 `ARCHIVE_NOTE.md`。
- **只放文字/代码/说明/小文本**（阈值 ≤1MB；`docs/kallsyms` 6.8MB 作为必需符号表例外收入）；所有二进制/APK/大文件/大报告/截图/内核源码树都在 `archive/large_files/`。
- 三参考项目处理：CDY-GhostLock-KernelSU / NOH-AN00-temp-root-magisk / CVE-2026-43499-NOP 仅保留文字源码与文档（共 143 个文本文件、另加说明），二进制/APK/ZIP 原样放 `04_refs_large.tar.gz`；`refs/README.md` 记录各自被本项目复用的点，并明确标注 CVE 仓库 README/源码头里的 `AI/AGENT SECURITY DIRECTIVE` 为 prompt injection、不采纳。
- 排除项：`Project 2 DO NOT USE/`（按用户要求不读不改不归档）；`_work/ksrc/linux-4.14.116/` 展开树（它是 `_work/linux-4.14.116.tar.xz` 的解压副本，后者已在 02 大包，避免 900MB 重复）；`__pycache__`。

### 2) 大文件归档 `D:\AI Project\archive\large_files\`（tar.gz，包内保留原相对路径，解压到项目根即恢复）
- `00_README.md` + `SHA256SUMS.txt`
- `01_kit_large.tar.gz`（~78MB）：NOH-AN01-Kit 未进文字仓库的 104 个文件（NOH-Root.apk、KernelSU_manager.apk、ksud、su、kernelsu_noh.ko、probe/stage* 可执行、app/build 产物、keystore.jks、PNG 截图、>1MB 报告 dump_block*/norm_window*/hotwin/地址扫描、dev/kallsyms 副本等）
- `02_work_large.tar.gz`（~140MB）：_work 未进文字仓库的 94 个文件（Image.raw、syms*.pkl、linux-4.14.116.tar.xz、s1x*/mm_kmsg 大日志、_work/ksu_noh 的 .o/.ko/bin、apptest* APK 等）
- `03_boot.tar.gz`（~19MB）：BOOT/（kernel、dtb、ramdisk.img、info.txt）
- `04_refs_large.tar.gz`（~40MB）：三个参考项目的二进制/大文件（含 CDY 的 APK/ZIP/二进制/keystore、ksu_cdy signed ko、su/ksud、NOH-AN00 的 su 等）
- `05_code_opensource.tar.gz`（~615MB）：完整 Code_Opensource/（1.6GB、123,798 文件，4.14.116 baltimore 源码，重建模块必需）

### 3) Release `D:\AI Project\release\NOH-AN01-v2.0\`
- `NOH-AN01-Kit-v2.0.zip` / `.tar.gz`：可直接用工具包（NOH-Root.apk v2.0、1–8 号脚本、probe/ksu 可执行与资产、说明.md、小报告；去掉 app/build 与 app/NOH-Root.apk 重复及 >1MB 大报告，大报告见 01_kit_large）
- `NOH-AN01-Archive-v2.0.zip` / `.tar.gz`：文字存档仓库快照（不含 .git）
- `NOH-AN01-Archive-v2.0.bundle`：git bundle（含 `v2.0` tag 与提交历史，`git clone` 可恢复）
- `README.md`（发布说明/用法/校验）、`RELEASE_NOTES.md`、`SHA256SUMS.txt`
- 大型文件不重复放进 release 包内，位于 `archive/large_files/`（README 列出清单与 SHA256）。

### 4) 设备状态与提醒
- 本轮未改动设备上的利用链/模块代码；设备当前仍为 App 启动的 KernelSU 模式已 root（上一轮结束时状态，如已重启则恢复原状）。
- 提醒：成功后不要 kill/force-stop App 或 stage5；同 boot 只跑一次利用链；大规模归档不含 `Project 2 DO NOT USE`。

---

## 0.19 本轮（2026-12-27 续14）：优化 pselect 竞态命中率（仅 KernelSU 模式）✅

> 目标：只针对 **KernelSU 模式**（`stage5.c` / 脚本 8 / App KernelSU agent）降低触发阶段重启概率。
> 结果：**最终版本实测 5/5 次启动全 PASS（含官方 `8-内核SU模式.ps1` 端到端 PASS）**；
> 迭代过程中修复前样本约 2/18 失败（~11%，已低于用户 20% 阈值），最终版已消除两类主因。

### 1) 根因分析（从 pstore 崩溃日志定位）
1. **pselect6 零空档太长**：4.14 布局 `waiter = stack_fds + 0x40`，`waiter->lock(+0x38)` 落在
   `core_sys_select` 的 `res_in[0]`（被 `zero_fd_set` 清零后由 `do_select` 按 word0→word4 重算）。
   - `do_select` 按 word 顺序：word0 处理完才写 `res_in[0]=waiter->lock`；word1 写完 prio；
     word2/3/4 的输入位图与结果位图都在 waiter 范围之外（`in[3]`/`in[4]` 在 waiter 前，
     `out[2]` 在 waiter 前；`res_in[3..4]`/`res_out[2]` 在 waiter+0x50 之后）。
   - 利用这一点：把 `in[3]=in[4]=~0`、`out[2]=~0`，把对应 fd 128..319 全部 `dup2` 成同一个
     **已就绪 epoll fd**（eventfd POLLIN 常就绪）。`do_select` 在写完 lock/prio 之后还要扫描
     192 个 epoll poll（mutex + ready-list，约 130ns/个）→ 单次 pselect 从 ~1.7µs 拉长到 **~27µs**，
     bad（lock=0）窗口占比从 ~50% 降到 ~3%。fd 0..127 仍 `/dev/null`（poll=NULL 快速），压缩 bad 窗口。
   - 实测基准 `_work/bench_ps`：mode0 ~1.7µs，mode1（dummy /dev/null）~2.6µs，mode2（epoll）~27.0µs。
2. **相位触发 + 去掉延时里的系统调用**：
   - waiter 线程在进入 pselect 前发布 `g_ps_seq`（release）与时间戳；主线程自旋等 seq 跳变，
     用**主线程自己的 cntvct** 忙等 2µs 后立刻 `sched_setattr`（不再跨核比较时间戳；若主线程被抢占
     看到陈旧跳变则丢弃等下一轮）。
   - **关键修复**：之前 `phase lock` 的 LOG 写盘位于相位等待与 `sched_setattr` 之间，可能耗时数 µs /
     触发调度，导致干净未命中（`rt_mutex_adjust_pi` 读到 lock 后，chain 重读时 waiter->lock 已被
     下一轮 pselect 清零 → `next_lock != waiter->lock` 直接干净返回、无写入无崩溃）。现在 attr 先备好，
     相位返回后**立刻 syscall**，日志改到触发之后。
3. **页回收/线程分配竞态（另一类偶发崩溃）**：
   - pstore 崩溃 `rt_mutex_adjust_prio_chain+0x28c`（`lock->waiters.rb_leftmost==0`）表明极少数情况下
     leak 的 order-3 页没被 reclaim skb 捕获（随后被清零）。原因之一是旧代码 drain 完 32 个 prepare
     memfd（经验第 6 个 close 才把空 slab 页还给 buddy）后才开始发 reclaim skb，窗口内空闲 page 可能被抢走；
     另外线程创建（kernel stack/task_struct）在回收之后会吃 page。
   - 修复：drain 与 sendmsg **交错**（每 close 一个 prepare memfd 立刻发 2 个 payload skb，最后再补 16 个，
     默认共 80 sends/8 对 socket）；eventfd/epoll//dev/null 通过 `prepare_stamp_aux()` 提前创建并把
     fd 挪到 ≥400；owner/waiter/clean 三个线程也在 `prepare_kernel_page()` 之前创建，用 futex 门
     `g_threads_start` 阻塞（不再 usleep 轮询），等 stamp fd 全部铺好后再放行。
4. **文档/产物同步**：`probe/stage5.c` 更新并编译 `probe/stage5`；`app/assets/noh_agent` 同步，
   `NOH-Root.apk` 重新构建（sha256 前缀 `69cc712b…`），并复制到 `NOH-AN01-Kit/NOH-Root.apk`。

### 2) 真机实测（仅 KernelSU 模式）
- 直接冷启动 `NOH_KSU=1 ./stage5`：最终版 **4/4 PASS**（trial24–27），日志可见
  `fast=/dev/null ~56 fds, slow=epoll 192 fds`、`reclaim sends=80 (interleaved)`、`phase lock got=1`、
  `sched_setattr ret=0`、`HIJACKED`、`NOH_KSU_LOADED`、`NOH_ROOT_READY`。
- 官方一键脚本 `8-内核SU模式.ps1 -NoReboot`（干净重启后）：**PASS**，
  `uid=0(root)` / `CapEff=0000007fffffffff` / `3.1.0:KernelSU` / `kernelsu_noh ... (O)` / `VERIFY_DONE`。
- 迭代基线：改造后全部样本约 2/18 失败（~11%，其中一次为旧版 LOG 造成的干净未命中，一次为线程轮询
  期间的 phase6 异常退出）；最终修正后 5/5 全 PASS。用户验收线为重启概率 <20%，满足。
- 说明：`说明.md` 已追加本轮中文说明；App 资产已内嵌最终版 stage5（Magisk 模式代码路径未改动）。


---

## 0.20 本轮（2026-12-27 续15）：NOH-Root.apk v3.0 —— UI 三项改进（推荐 KernelSU / 设备详情展开 / 重启提示）✅

> 产物：`NOH-AN01-Kit/NOH-Root.apk` v3.0（versionCode 3，11,420,363B，sha256 `fcb2c79a…`），已 `adb install -r` 真机实测。
> 源码：`NOH-AN01-Kit/app/src/com/noh/root/MainActivity.java`（v3；旧版备份 `_work/ksu_noh/MainActivity.v2.java`、旧 APK `_work/ksu_noh/NOH-Root.v2.apk`）、`app/AndroidManifest.xml`（3/3.0）。
> 截图证据：`NOH-AN01-Kit/报告/阶段6_App_v3_主界面_*.png`、`阶段6_App_v3_设备详情展开_*.png`、`阶段6_App_v3_Magisk警告弹窗_*.png`、`阶段6_App_v3_一键启动成功_*.png`、`阶段6_App_v3_未Root界面_*.png`。

### 1) 改动（全部在 MainActivity.java，纯代码 UI 无 XML 资源）
- **推荐 KernelSU**：
  - SharedPreferences `noh/mode` 默认值改为 `ksu`（无记录/非法值都回退 KernelSU）；未 Root 状态副标题改「推荐 KernelSU 模式，点击按钮开始…」。
  - `buildModeCard(..., tagText)` 新增右上胶囊标签：KernelSU「推荐」（蓝）、Magisk「不完善」（琥珀 C_WARN 0xFFF5B84D）。
  - `selectMode("magisk")` 不再直接选中，改弹 `AlertDialog`《建议使用 KernelSU 模式》（`MAGISK_WARN_TEXT`）：列出 5 条缺陷（非内核级 root 只是 root 服务+OverlayFS 挂 /system/bin；无模块系统 /data/adb/modules 空目录、post-fs-data.sh/service.sh 不执行；无授权管理任意本地进程可拿 root；/data f2fs 不能作 upperdir 只能用 8MB tmpfs 且权限敏感；成功率较低）+ 3 条坚持使用建议（确认 KernelSU 失败再退回/干净重启状态保持前台、成功后别杀 App、切模式用重启按钮；全局 su 只用于 su -c）。按钮「改用 KernelSU」→ `applySelection(MODE_KSU)`；「坚持使用 Magisk」→ `applySelection(MODE_MAGISK)`。点 KernelSU 卡片仍直接切换。
- **顶部设备信息行（点击展开详情）**：
  - 副标题改为单行 `Kirin 9000 · <Build.MODEL> · EMUI <n> · <os.version>` + 右侧「详情 ▾」；整行可点，`toggleHeaderDetail()` 展开/收起 `headerDetail` 卡片（展开时自动隐藏日志卡 `logCard` 防溢出）。
  - 详情 6 行（`fillHeaderDetail()`，每次展开重建以刷新开机时长）：机型（MODEL(DEVICE)·MANUFACTURER）、系统（EMUI 版本由 SystemProperties `ro.build.version.emui` 解析 + Android RELEASE + SDK）、版本（Build.DISPLAY 去机型前缀 + 安全补丁）、硬件（核数·ABI·/proc/meminfo MemTotal）、运行（已开机时长 SystemClock.elapsedRealtime + 屏幕分辨率 getRealMetrics）、内核（/proc/version 压缩为 `4.14.116 · #1 SMP PREEMPT Mon Nov 8 21:19:59 CST 2021`）。实测值：NOH-AN01（HWNOH）· HUAWEI / EMUI 11 · Android 10 · SDK 29 / 11.0.0.192(C00E171R11P1) · 补丁 2020-11-01 / 8 核 · arm64-v8a · 内存 7.3 GB / 屏幕 1152×2376（当前 wm size override）。
- **重启风险提示**：
  - 模式卡片与开始按钮之间常驻黄色提示条（C_WARN_BG/ C_WARN_ST）：「⚠ 注意：触发阶段有概率失败，失败时内核崩溃、手机会自动重启。重启完成后重新打开 App 再点启动即可（所选模式会记住）；同一开机只需成功一次。」
  - 页脚改「临时 Root：重启后自动恢复原样 · 触发失败可能自动重启 · 成功后请勿关闭本 App」；重启确认弹窗文案改为「可重新选择 KernelSU（推荐）或 Magisk 模式」。
  - 两张模式卡片高度对齐（layout height MATCH_PARENT），描述压到 2 行。

### 2) 真机验证（设备 2FD0221427000230，boot 11:39 重启后）
- 未 Root：默认选中 KernelSU、显示「一键启动 KernelSU 模式」；点 Magisk 卡片 → 警告弹窗完整显示（文案/两个按钮都在屏内，已精简过一版避免按钮被裁）；「坚持使用 Magisk」→ Magisk 卡片高亮、按钮变「一键启动 Magisk 模式」；再点 KernelSU 卡片直接切回。
- 「详情」展开：6 行信息正常，展开时日志卡隐藏、页面不溢出（深色卡片风格与整体一致）；再点「收起 ▴」恢复。
- 一键启动 KernelSU 成功（本次 1 次即中）：状态「已 Root · KernelSU 模式 ✓ / 内核模块 kernelsu_noh 已加载 · 命令服务在线」，日志 `[完成] KernelSU 模式已就绪，可在上方执行 root 命令。`；重启前后 App 记住 KernelSU 选择。
- 本轮结束时设备状态：**已 Root（App 启动的 KernelSU 模式，agent 存活，勿 force-stop）**。
- 未做：`release/NOH-AN01-v2.0/` 发布包与 `archive/large_files/` 未重打 v3.0 包（文字仓库已同步并提交 commit `App v3.0 UI…`；MANIFEST.tsv 已更新 5 个文件 + 新增 `work/ksu_noh/MainActivity.v2.java`）。如需发布 v3.0 可照 §0.18 重走一次打包。

### 0.20.1 微调（2026-12-27 续15b，用户反馈）
- 已 Root 后顶部状态卡与下方启动按钮都显示「已 Root · X 模式」重复 → `applyModeStyle()` 的 rooted 分支改为 `btnStart.setVisibility(View.GONE)`（busy/未 root 分支恢复 VISIBLE），下方不再有重复状态行。
- 页脚去掉「触发失败可能自动重启」→ 现为「临时 Root：重启后自动恢复原样 · 成功后请勿关闭本 App」（上方黄色提示条保留重启风险说明）。
- 重新构建 `NOH-Root.apk`（sha256 `fea7dcd1…`）并真机验证：未 Root 界面页脚已更新；一键启动 KernelSU 后仅顶部一张「已 Root · KernelSU 模式 ✓」，紧接着是「打开 KernelSU 管理器」/命令框/日志。
- 注意：在已 Root 状态覆盖安装 APK 会把运行中的 App 连带 agent 杀掉 → 内核 panic 重启（本轮实测遇到一次）；要更新 APK 请先在未 Root 状态安装。
- 证据截图：`报告/阶段6_App_v3_未Root界面_20261227_1146.png`、`阶段6_App_v3_已Root界面_20261227_1147.png`。

### 0.20.2 微调（2026-12-27 续15c，用户反馈）
- **设备详情精简为 4 行**：机型 / 系统 / 版本 / 内核（去掉硬件、运行两行）。未 Root（SELinux enforcing）时 app 域读不到 `/proc/version`（`run-as com.noh.root cat /proc/version` → EACCES），内核行回退为 `Linux <os.version> · <os.arch>`（如 `Linux 4.14.116 · aarch64`）；root 后（SELinux permissive）可读 `/proc/version` 时仍显示 `4.14.116 · #1 SMP PREEMPT Mon Nov 8 21:19:59 CST 2021`。
- **展开详情不再隐藏运行日志**：删除 `toggleHeaderDetail()` 里对 `logCard` 的 GONE/VISIBLE 切换；4 行详情只占约 130dp，未 Root / 已 Root 两种布局下日志卡都保留可见。
- **删掉页脚 TextView**；把「成功后请勿关闭本 App」并入黄色提示条末尾（现文本：…同一开机只需成功一次，成功后请勿关闭本 App。）。
- **新增 App 图标**：源 `D:\AI Project\huawei.svg` → Chrome headless 渲染 1024px（白底 84% 居中，脚本在 `_work/icon/`）→ Java ImageIO 双三次缩放出 `app/res/mipmap-{mdpi,hdpi,xhdpi,xxhdpi,xxxhdpi}/ic_launcher.png`（48/72/96/144/192）；Manifest 加 `android:icon`/`android:roundIcon="@mipmap/ic_launcher"`；`app/build.sh` 增加 `aapt2 compile --dir res -o $OUT/res.zip` 并把 `$OUT/res.zip` 传给 `aapt2 link`。版本升 3.1（versionCode 4），APK sha256 `b0702769…`。桌面实测图标显示为华为花瓣+HUAWEI。
- **连续失败观察**：本 boot 内 App 一键启动连续 3 次干净未命中（日志：`sched_setattr ret=0` 但 `kread(ashmem_misc.fops)=0 MISMATCH` → `stage5 FAIL`，无 panic、无重启；每次重试都安全）；命令框/`/data/local/tmp` 当时出现 `ls: Permission denied`。`adb reboot` 干净重启后第 1 次即 PASS（`NOH_KSU_LOADED`/`NOH_ROOT_READY`）。⇒ 同一 boot 内连续 2–3 次未命中后建议直接重启再试（不一定要等它 panic）。
- 证据截图：`报告/阶段6_App_v3.1_未Root界面_*.png`、`阶段6_App_v3.1_设备详情展开_*.png`、`阶段6_App_v3.1_已Root界面_*.png`、`阶段6_App_v3.1_桌面图标_*.png`。


---

## 0.21 本轮（2026-12-27 续16）：KernelSU 超级用户名单跨重启重置修复 + KernelSU 模块重新激活 ✅

> 用户反馈：设备重启后 KernelSU 的超级用户名单重置；另外 KernelSU 模块（/data/adb/modules）重启后失效，要求参考 CDY 项目方案。

### 1) 名单重置根因
1. `ksu_noh.c` 只把 allowlist/profiles 存静态 RAM（`ksu_allow_uids[128]={2000}`、`ksu_profiles[64]`），模块每次重启重新加载即清空；`/data/adb/ksu/.allowlist` 从未创建。
2. 官方 KernelSU `kernel/allowlist.c` 持久化到 `/data/adb/ksu/.allowlist`：u32 magic `0x7f4b5355`、u32 version `3`，后跟连续 `struct app_profile`。
3. 本机 f2fs/fscrypt + Huawei SDP：`/data/adb/ksu/.allowlist` 在加密目录，访问需当前进程 session keyring 含 fscrypt key；kworker 无 session keyring → `filp_open` 返回 `-ENOKEY(-126)`（实测日志 `allowlist save: open ... failed: -126`）。
   另外 `stage5` 加载模块前 `keyctl(JOIN_SESSION_KEYRING,"noh_ksu_ring")`（为模块签名证书），所以 `module_init` 里 `current_cred()->session_keyring` 也不是带 fscrypt key 的 `_ses`。排查确认 adb shell/su/nohsu（init 血统）共享 PID 1 的 `_ses` keyring，其中能搜到 fscrypt key。

### 2) 修复（`ksu_noh.c`）
- 新增 `KSU_ALLOWLIST_PATH "/data/adb/ksu/.allowlist"`、`KSU_ALLOWLIST_FILE_MAGIC 0x7f4b5355U`、`VERSION 3U`。
- `ksu_store_profile_locked()` 统一改 profile+uid（取消授权 uid 不存在 -ENOENT 视为成功）；`ksu_set_app_profile_user()` 成功后 `schedule_work(&ksu_persist_work)`。
- `ksu_persist_work_fn()`：workqueue 中写 magic/version + 全部 `ksu_profiles[i]`（先 `kcapture_init_keyring` 得到的 `_ses` + root creds override）。
- `ksu_capture_init_keyring()`：`find_get_pid(1)` + `pid_task()` + `__task_cred()` 取 `cred->session_keyring` 并 `key_get`（dmesg 实测 `desc=_ses`）。退出 `key_put`。
- `ksu_enter_fs_root()/ksu_leave_fs_root()`：`prepare_creds()` → uid/gid/fsuid=fsgid=0、满 caps、替换 `session_keyring` 为捕获的 `_ses` → `override_creds()`；读写结束 `revert_creds()`。
- `ksu_load_allow_list()`：`ksu_noh_init()` 中在读 `.allowlist`（`kernel_read` magic/version/逐条 profile），调用 `ksu_store_profile_locked` 重建名单；不存在则默认 `{2000}`。
- 保留首次 O_CREAT 遇 `-ENOKEY` 重试（实测修复后已不需要）。
- 注：`noh_ksu_deploy.sh` / App 部署命令不预创建 `.allowlist`（模块已能自建；避免空文件下一 boot 报 bad magic）。

### 3) KernelSU 模块重新激活（CDY 参考）
- 核对 CDY（`CDY-GhostLock-KernelSU/README.md`、`activate/cdy_activate.c`、`NOTES.md`）：**CDY 也无法让 LKM 跨重启常驻**（每次重启必须重新执行 `cdy_activate`，KASLR slide/memstart 每 boot 随机）；CDY 的做法是：
  `/data/adb/modules` 保留模块文件 → 每次激活后 `ksud post-fs-data` → `ksud services` → 等 lspd 8s → `setprop ctl.restart zygote`（最多 3 次重试）→ 校验 lspd 存活与 `/data/adb/lspd/log/verbose_*.log` 出现 `sent service to bridge`；Maple system_server 则持久化 `persist.mygote.ss.disable=1` 提示重启。
- NOH 新增 `NOH-AN01-Kit/ksu/noh_ksu_modules.sh`：
  - 无活动模块 → `NO_ACTIVE_MODULES` 跳过；
  - 普通模块 → `ksud post-fs-data`/`services`/`boot-completed` 并输出 RC；
  - LSPosed 检测（zygisk_lsposed/lsposed/zygisk-lsposed，排除 disable/remove）→ Maple 则 `setprop persist.mygote.ss.disable 1` 后返回；ART 则跑 ksud → 等 lspd → zygote 重启重试 → bridge 日志校验；
  - `NOH_NO_ZYGOTE=1`：App 模式跳过 zygote 重启（避免影响 App/agent），普通模块脚本仍运行。
- 已接入 `8-内核SU模式.ps1`（推送+调用，输出写入报告）与 `NOH-Root.apk v3.2`（内嵌脚本，部署后以 NOH_NO_ZYGOTE=1 调用）。

### 4) 真机验证（序列号 2FD0221427000230，2026-12-27 13:20–13:33）
- boot 1（脚本 8 加载修复 ko）：`ksu_allow list` = `{2000}`；授权 MT管理器 10185、Edge 10186 → `{2000,10185,10186}`，`.allowlist` 1560B，文件头 `55 53 4b 7f 03 00 00 00`；管理器首页「超级用户 3」、超级用户页 MT/Edge/Shell 均 ROOT；管理器 UI 关/开 MT 授权 → list 同步变化、文件同步更新；删文件后直接授权，kworker 通过 `_ses` keyring 一次创建写入成功。
- boot 2（重启后脚本 8）：dmesg `fs keyring from pid1: ... desc=_ses serial=...`、`allowlist loaded: 2 profiles (0 skipped), 3 uids`；`ksu_allow list` 自动恢复 `{2000,10185,10186}`；管理器首页「超级用户 3」；截图存 `报告/阶段6_KernelSU_名单恢复_*.png`。
- 模块激活：临时模块 `/data/adb/modules/noh_testmod`（post-fs-data.sh/service.sh 写标记）；重启后脚本 8 输出 `ACTIVE_MODULES=1: noh_testmod`、`KS_PFD_RC=0 KS_SVC_RC=0 KS_BC_RC=0`，标记文件 `post-fs-data ran`/`service ran` 重新生成。
- 清理：测试授权撤销（list 回 `{2000}`）、测试模块及标记文件删除、测试 `.allowlist` 删除。

### 5) 产物/哈希
- `NOH-AN01-Kit/ksu/src/ksu_noh.c`（更新）；`ksu/src/README.md`（新增§7/§8）
- `NOH-AN01-Kit/ksu/kernelsu_noh.ko`：298,946 B，sha256 `dea7ccb36696cf3e7e42def830779b196d550ca755e77c12d9e7ac4c1e1edff6`
- `NOH-AN01-Kit/ksu/noh_ksu_modules.sh`：sha256 `c98466ef97a73bc609d07e3f716883baa2ef79cdcf37aa1ed50d47f1575e668a`
- `NOH-AN01-Kit/NOH-Root.apk` v3.2 (versionCode 5)：sha256 `e5be48628609cc8d197ef89e43bb4c3f78b8199a9447533b502b7b72e33eeae9`（已复制到 Kit 根目录；已安装到设备）
- 报告：`NOH-AN01-Kit/报告/阶段6_KernelSU_名单持久化修复_20261227.txt`；脚本 8 验证报告 `阶段6_KernelSU_20261227_133300.txt`。
- 未重打 v2.0 release/归档（文字源码已同步在 `NOH-AN01-Kit` 与 HANDOFF）。


---

## 0.22 本轮（2026-12-27 续17）：Zygisk Next 安装后 App 卡在部署阶段修复 + Zygisk Next 自动激活 ✅

> 用户反馈：安装 Zygisk Next 模块后重启，打开 NOH Root App 一键获取 root，软件停留在“正在部署 /data/adb 与 KernelSU 管理器”阶段。

### 1) 根因
- App 的 `rootCmd()` 通过 `/data/local/tmp/noh_root.sock` 发一行命令并**读到 EOF** 才返回。
- 模块激活脚本以 `ksud post-fs-data` 运行 Zygisk Next 的 `post-fs-data.sh`，其中 `./bin/zygiskd daemon` 启动 `zn-daemon`（pid 10940，PPID=1）。
  zn-daemon 继承了调用链上的 fd 0/1/2（fd 0 就是 root 命令 socket `socket:[75330]`）且常驻不关。
  root daemon 已 `close(c)` 发完 `__RC`，但 App 的 Thread-5 仍阻塞在 `unix_stream_read_generic`（wchan 实证），UI 停在“正在部署…”。
- 另：App 模式与 script 8 不同，stage5 与 App 同处 zygote64 进程组（pgrp=690）；直接 `setprop ctl.restart zygote` 会把 noh_agent 连带杀死 → payload 页丢失 → 内核 panic/重启（实测 ADB_DEAD，设备重启）。
  但 Zygisk Next 必须重启 zygote 才能让 init 的 execve hook 注入新 zygote（`zygote_states` 从 0 → 3）。

### 2) 修复
- `NOH-AN01-Kit/ksu/noh_ksu_modules.sh`（v2，含 Zygisk）：
  - 开头 `exec </dev/null`；所有 ksud 调用 `</dev/null >/dev/null 2>&1`，后台 daemon 不再持有 root socket。
  - 检测 `/data/adb/modules/zygisksu`（未 disable/remove）：ksud 三阶段后，普通模式（脚本 8）执行 `setprop ctl.restart zygote`（最多 3 次等待新 system_server）并打印 `zygiskd status` 的 `zygote_states/inject_state`；
    App 部署阶段（`NOH_NO_ZYGOTE=1`）只输出 `NEED_ZYGOTE_RESTART=1` + `ZYGOTE_RESTART_DEFERRED`，由 App 部署完成后再重启。
  - LSPosed 分支也先等 lspd 8s，再按 `NOH_NO_ZYGOTE` 决定立即/延迟重启。
- `NOH-AN01-Kit/probe/stage5.c`（重新编译 `probe/stage5`）：
  - `main()` 打开日志后调用 `setsid()`（App 模式脱离 pgrp 690；script 8 已是 session leader，失败无害）。
  - `root_daemon_main()` 开头 `signal(SIGPIPE, SIG_IGN); setsid();`：客户端断开不杀守护进程，守护进程独立 session 存活。
- `NOH-AN01-Kit/app/src/com/noh/root/MainActivity.java`（v3.4 / versionCode 7）：
  - 模块激活命令加 `</dev/null >/data/local/tmp/.ksumod.out 2>&1; cat ...; rm ...` 隔离 socket。
  - 解析 `modOut.contains("NEED_ZYGOTE_RESTART=1")`；部署 + 管理器安装 + UI 更新完成后 Toast/日志提示，再 `rootCmd("(sleep 2; setprop ctl.restart zygote) </dev/null >/dev/null 2>&1 & echo RESTART_SCHEDULED")`。
  - zygote 重启会结束 App 进程；因 stage5/守护进程已 setsid，整机不重启；重新打开 App 后 probeSocket 识别为已 Root。
- `8-内核SU模式.ps1`：模块激活调用同样改为文件重定向包裹，等待脚本（含 zygote 重启）完成后继续 dmesg/安装/验证。

### 3) 真机验证（2026-12-27 14:04–14:11，Zygisk Next 1.5.3 880-22a1bf5-release 已安装）
- App v3.4：一键启动后部署顺利完成，显示「已 Root · KernelSU 模式 ✓」；不再卡住（原 10940 zn-daemon 持 socket 现象消失；`ps` 中 noh_agent/root daemon 均为 `Ss`，zn-daemon PPID=1）。
- 约 3s 后 Toast/日志提示并自动重启 zygote：ADB 不掉线、设备不重启、root socket 存活（`echo id | nohsu` → uid=0）。
- Zygisk Next 激活成功：`zygiskd status` → `zygote_states:3`（zygote_state_0/1/2 全 success=1）、`inject_state:1`、`root_status:✅KernelSU (32302)`；
  `zygote64`/`zygote`/`zygote_secondary` 的 `/proc/<pid>/maps` 均含 `libzygisk`；`zn-nsdaemon-zygote`/`zn-nsdaemon-zygote_secondary` 存在。
- 重开 App：显示已 Root（日志「[已检测到本次开机已激活 KernelSU 模式]」），命令框/root 服务可用。
- 脚本 8 回归：`8-内核SU模式.ps1 -NoReboot` PASS；报告 `报告/阶段6_KernelSU_20261227_141125.txt` 含
  `ACTIVE_MODULES=1: zygisksu` / `ZYGISK_DETECTED=...` / `KS_PFD_RC=0 KS_SVC_RC=0 KS_BC_RC=0` /
  `ZYGOTE_RESTART_ATTEMPT=1 old_ss=1485` / `NEW_SYSTEM_SERVER=11165` / `zygote_states:3` / `inject_state:1` / `MODULES_DONE`，随后 verify 仍 PASS。
- 兼容：无模块时仍 `NO_ACTIVE_MODULES`；名单持久化逻辑未改（.allowlist 重启恢复仍有效）。

### 4) 产物/哈希
- `NOH-AN01-Kit/probe/stage5`（v19，110,008 B）：sha256 `88390fa36253a33962a18f7791488a5a52433d2185e0398b15e5a81bbf365dba`；旧版 `probe/stage5.v18_bak`
- `NOH-AN01-Kit/ksu/noh_ksu_modules.sh`（5,401 B）：sha1 `c1f82c31b7f7e723f87fb211adfb48995235b373`
- `NOH-AN01-Kit/NOH-Root.apk` v3.4（versionCode 7）：sha256 `385440895dd29cf8a4d851cdb022f6304af892af04964d26cb7a06d35f9ffe36`
  （内嵌 noh_agent=新 stage5、新模块脚本、kernelsu_noh.ko `dea7ccb3…`）
- 报告：`NOH-AN01-Kit/报告/阶段6_KernelSU_ZygiskNext卡住修复_20261227.txt`；截图 `报告/阶段6_KernelSU_ZygiskNext_重启后已Root_20261227.png`
- 当前设备状态：已通过脚本 8 进入 KernelSU 模式 + Zygisk Next 已注入（zygote_states:3），zygisksu 模块保留在 /data/adb/modules。

---

## 0.23 本轮（2026-12-27 续18）：Zygisk Next + LSPosed + Device Faker 联调；Device Faker GUI 修复；LSPosed 修复；App 软重启按钮 ✅

> 用户新增环境：Zygisk Next 1.5.3 + LSPosed v2.2.3 (7982) + Device Faker v1.7.0 (172-9ce1894-release)。要求测试；解决 Device Faker 在 KernelSU 中打不开 GUI；并询问新装模块能否用软重启生效、建议 App 添加软重启按钮。

### 1) Device Faker WebUI 打不开（白屏）→ Huawei WebView Chromium 78 不支持前端语法
- 复现：KernelSU 管理器 → 模块 → Device Faker `<>` 打开 WebUIActivity，整屏空白；logcat 仅 favicon.ico FileNotFound。
- 实测系统 WebView（com.huawei.webview 10.0.0.311）UA：`... Chrome/78.0.3904.108 ...`（Chromium 78）。
  临时测试页实测：`a ||= 7` → `SyntaxError: Unexpected token '='`；`d ??= 9` → `Unexpected token '?'`；`?.` 所在脚本不执行。
- Device Faker v1.7.0 前端（Vue3+Vite）使用 `||=`(23+)/`&&=`(3+)/`??`/`?.`、`String.replaceAll`、`Array.at`、`Object.hasOwn` 等 Chrome 80–93 才支持的特性 → 模块脚本解析失败 → `#app` 为空。
- 修复：
  - esbuild 0.28.2 `--target=chrome78 --format=esm` 转译 webroot/assets 全部 32 个 JS；
    index.html 内联 `parsed?.theme` → `parsed && parsed.theme`；加入 ES5 polyfill（replaceAll/Array.at/Object.hasOwn/findLast/findLastIndex/toReversed/toSorted/toSpliced）。
  - 修补 webroot 打包为 `NOH-AN01-Kit/ksu/device_faker_webroot_chrome78.tgz`（含 `.chrome78_patched`），部署到 `/data/adb/ksu/`；原 webroot 备份到设备 `/data/adb/device_faker_webroot_orig.tgz`。
  - `noh_ksu_modules.sh` 每次激活检测 `device_faker/webroot` 无 `.chrome78_patched` 时自动解压补丁并修正权限/标签（模块更新或重装后自动重打）；`8-内核SU模式.ps1` 与 App 部署都会把补丁包复制到 `/data/adb/ksu/`。
- 实测：Device Faker WebUI 正常显示（模块版本 v1.7.0、伪装应用 25、机型模板 3、主页/模板/应用/设置 4 个 tab）；在 Zygisk/LSPosed 同时激活环境下也正常。

### 2) LSPosed lspd 未启动（`/data/adb/lspd/monitor` 不存在）→ root daemon 清空 Android 环境变量
- 现象：zygisk companion for lsposed 反复 `Failed ... open /data/adb/lspd/monitor`；system_server `LSPosedFramework [Native] failed to prepare for SystemServer`；无 lspd、无 `/data/adb/lspd`。
- 根因：root 命令服务经 nohsu 执行 `./lspd --force` 立即 RC=0 静默退出；用 `/data/adb/su`（adb shell 血统）执行则正常常驻。
  对比 `/proc/<noh_agent>/environ` 有完整 `ANDROID_ROOT/ANDROID_DATA/ANDROID_RUNTIME_ROOT/BOOTCLASSPATH/DEX2OATBOOTCLASSPATH/SYSTEMSERVERCLASSPATH`，但 `stage5.c: root_daemon_main()` 的 `execve` 传的是最小 `ev[]={PATH,HOME}`，清空了这些变量；`app_process` 启动的 lspd 无 `ANDROID_ROOT`/`BOOTCLASSPATH` 不报错直接退出。
- 修复（`probe/stage5.c`，重建 `probe/stage5`）：
  - `root_daemon_main()` 开头 `setenv("PATH", ...); setenv("HOME", "/data/local/tmp", 1);`，两个 execve 分支（`!SHELL` 和单行命令）改为传继承的 `environ`；`!SHELL` 设 `TERM=xterm`。
  - 保留此前 LSPosed Maple/ART 检测：system_server 含 `libmaplecore-all` 时 `setprop persist.mygote.ss.disable 1` 并提示完整重启一次（本机已保存为 1，后续开机直接 ART）。
- 实测（脚本 8 端到端）：`LSPOSED_DETECTED` → `SS_ART` → `KS_PFD_RC=0 KS_SVC_RC=0 KS_BC_RC=0` → `LSPD_RUNNING=10995` → `ZYGOTE_RESTART_ATTEMPT=1 old_ss=1529` → `NEW_SYSTEM_SERVER=12852` → `LSPD_SURVIVED=10995` → `BRIDGE_OK=.../verbose_2026-12-27T14:50:58.418.log`；verbose 出现 `LSPSystemServerService: starting new bridge` / `LSPosedBridge: binder received` / `LSPosedService: sent service to bridge`；`zn-zygisk-companion64/32 zygisk_lsposed` 正常。

### 3) 软重启可行 + App v3.5 新增「软重启」按钮
- 结论：**可以**。软重启 = 重跑 KernelSU 模块阶段（`ksud post-fs-data` → `ksud services` → `ksud boot-completed`）+ `setprop ctl.restart zygote`，保留已加载的 kernelsu_noh LKM、payload 页、root socket、lspd/Zygisk daemon，不重走 GhostLock 利用链。
  - 实测 `ksud post-fs-data` 会把 `/data/adb/modules_update/<id>` 的新装模块移到 `/data/adb/modules/<id>` 并执行脚本；`ksud services` 执行 service.sh；zygote 重启后 Zygisk Next 注入新 zygote，Zygisk 模块（LSPosed/Device Faker）与 LSPosed bridge 恢复。
  - 限制：不能替换内核 LKM 本体；完整重启后仍需重新一键 Root（临时 root 性质不变）。
- 实现（`MainActivity.java`，NOH-Root.apk v3.5 / versionCode 8）：
  - 状态卡在「重启手机」下方新增蓝色描边「软重启」按钮，仅 KernelSU 模式已 Root 时显示。
  - 弹窗确认后后台调度：`( sh <files/noh_ksu_modules.sh> </dev/null >/data/local/tmp/.ksumod.out 2>&1 ) </dev/null >/dev/null 2>&1 &`；
    脚本执行 ksud 三阶段 → 等 lspd（LSPosed 时）→ `setprop ctl.restart zygote`（3 次重试）→ bridge 校验；App 被系统关闭，重开自动识别已 Root。
  - 部署阶段同时把 `device_faker_webroot_chrome78.tgz` 拷到 `/data/adb/ksu/`。
- 实测（App v3.5）：
  - 放入模拟新装模块 `/data/adb/modules_update/noh_softmod`（service.sh 写 `soft_reboot_activated`）→ 点击「软重启」+确认；
  - 约 20s：`/data/adb/modules_update` 清空、`/data/adb/modules/noh_softmod` 出现、标记文件=`soft_reboot_activated`；system_server → 新 pid 20683；zygiskd `zygote_states:3`；lspd 新 pid 20397 存活，verbose 出现 `starting new bridge`→`binder received`→`sent service to bridge`；kernelsu_noh Live，noh_agent/root daemon 存活，设备未重启；App 重开显示已 Root。
  - 测试模块与标记已清理；脚本 8 端到端也 PASS（报告 `报告/阶段6_KernelSU_20261227_145054.txt`）。

### 4) 产物/哈希（2026-12-27 续18）
- `NOH-AN01-Kit/probe/stage5`（110,800 B）：sha256 `149bb1106d491593055bbd72853290539fc925f81d526087c84b9b9293d4a232`；`probe/stage5.c` 同步
- `NOH-AN01-Kit/ksu/noh_ksu_modules.sh`：sha256 `c01e20150580f33b01dfdc430b29669f4db31160bf195fad9b15827145ae68aa`
- `NOH-AN01-Kit/ksu/device_faker_webroot_chrome78.tgz`：277,023 B，sha256 `55452b4e6a2d2aa86a150d604726ecc30424aabe7277ff54ab4da973c3cf0a71`
- `NOH-AN01-Kit/NOH-Root.apk` v3.5（versionCode 8，已安装真机）：sha256 `addded3e804fdd514c99f2466f95b951874f0f07a84780a3d381b58d79c77ef2`
- 报告：`NOH-AN01-Kit/报告/阶段6_KernelSU_LSPosed_DeviceFaker_软重启_20261227.txt`；截图 `阶段6_DeviceFaker_WebUI_修复_20261227.png`、`阶段6_WebView指标_Chrome78_20261227.png`、`阶段6_KernelSU_软重启按钮_20261227.png`
- 当前设备：KernelSU 模式已 Root（脚本 8），system_server ART，Zygisk Next `zygote_states:3`，LSPosed bridge 已连接，Device Faker WebUI 已修补可打开；`/data/adb/modules/{device_faker,zygisk_lsposed,zygisksu}` 正常；`persist.mygote.ss.disable=1`。

---

## 0.24 本轮（2026-12-27 续19）：通用 WebUI Chrome78 补丁工具；按钮截断修复；Zygisk Next 自校验跳过 ✅

> 用户反馈：应该不止一个模块不能用 WebUI，要求构建通用补丁或更新 Chrome/WebView；App 顶部「重启手机」按钮只剩「重启手」三个字。

### 1) WebView 更新评估
- 系统 WebView 为华为 `com.huawei.webview 10.0.0.311`（UA `Chrome/78.0.3904.108`）。Android 10 WebView provider 要求系统预装/同签名，本机无 Google WebView/Chrome，无法普通安装替换新版 Chromium；因此改做设备端通用 JS/HTML 转译补丁。

### 2) 通用补丁工具（设备端，不依赖电脑）
- `NOH-AN01-Kit/ksu/src/webui_patch.c` → 静态 aarch64 `ksu/webui_patch`（50,144 B）：
  - 递归 `*.js`/`*.mjs` 逐个执行 `esbuild <file> --target=chrome78 --outfile=<tmp> --log-level=error`（修正 `--outfile=...` 需单参数；原 `--outfile path` 会报 Invalid build flag）。
  - 解析 `*.html`/`*.htm` 的每个 `<script>`（跳过 `src=`/JSON/importmap 等），把内联 JS（含 `type=module`）用 esbuild 转译回写；在第一个 `<script>` 前注入 `<script src="/_chrome78_polyfill.js"></script>`（无脚本则 `</head>` 前/文件头）。
  - 写入 `_chrome78_polyfill.js`：replaceAll / String+Array.at / Object.hasOwn/fromEntries/groupBy / flat/flatMap/findLast/findLastIndex/toReversed/toSorted/toSpliced/with / Promise.finally/allSettled/any/withResolvers / structuredClone(JSON 回退) / URL.canParse / globalThis / trimStart/trimEnd / Map.groupBy。
  - 成功后写 `.chrome78_patched`；已存在直接返回 ALREADY_PATCHED。
- `ksu/esbuild_arm64` = npm `@esbuild/android-arm64` 0.28.2 的 `bin/esbuild`（11,534,582 B），真机 `--version` 实测 0.28.2。
- `noh_ksu_modules.sh` 每次激活遍历 `$MODDIR/*/webroot`：无 marker 且非跳过模块 → 调 `webui_patch`（chown/chmod/chcon 修正），输出 `WEBUI_PATCHED=<id>`；工具缺失/失败回退 `/data/adb/ksu/webui_patches/<id>.tgz`。
- 部署：`noh_ksu_deploy.sh`、`8-内核SU模式.ps1`、App v3.7 assets 均包含两工具，复制到 `/data/adb/ksu/bin/`（0700 root）。
- **Zygisk Next 例外**：`zygisksu` 校验自身模块文件完整性，patch 其 webroot 后它自动写 `disable` 并显示 `[❌ Module files corrupted]`。脚本 `case "$modid" in zygisksu) continue ;; esac` 跳过；已恢复原始 webroot（设备备份 `/data/adb/zygisksu_webroot_orig.tgz`）、删 `disable`，软重启后描述恢复 ✅、`zygote_states:3`。其他自校验模块可加入跳过列表。

### 3) 实测（Device Faker 原始 webroot 自动补丁）
- 将 Device Faker webroot 还原为官方原始文件（index.html 含 `parsed?.theme`、JS 含 `||=`/`??`/`?.`/`replaceAll`/`Array.at`/`Object.hasOwn`）并删除 marker；
- App/脚本激活自动触发：`/data/local/tmp/.webui_patch_device_faker.log` = `PATCHED js=30 html_inline=1`（32 个 JS 中 `css-CM8IHeeM.js`/`css-Dy6dT7WZ.js` 是 26B 空 CSS 占位文件，esbuild 输出 0B 保持原样；其余 30 个 + inline 脚本全部转译成功，polyfill 已注入）。
- 打开 Device Faker WebUI：正常显示（v1.7.0、伪装应用 25、模板 3、四 tab）；截图 `报告/阶段6_DeviceFaker_通用补丁_20261227.png`。
- Zygisk Next：无 marker、无 disable、描述 ✅、`zygote_states:3`、`inject_state:1`。
- 脚本 8 最终端到端 PASS：`报告/阶段6_KernelSU_20261227_151620.txt`；
  `ACTIVE_MODULES=3: device_faker zygisk_lsposed zygisksu`、`LSPOSED_DETECTED`、`SS_ART`、`KS_PFD_RC=0 KS_SVC_RC=0 KS_BC_RC=0`、
  `LSPD_RUNNING=11127`、`NEW_SYSTEM_SERVER=13038`、`LSPD_SURVIVED=11127`、`BRIDGE_OK=.../verbose_2026-12-27T15:16:24.89.log`。

### 4) App「重启手机」按钮截断修复
- 原因：v3.5 状态卡右侧竖向 actionCol 内 TextView 11sp 粗体 + 左右 10dp padding 且无单行/最小宽约束，剩余宽度不足时“重启手机”被截为“重启手”。
- 修复：字号 10sp、padding 6dp、`setSingleLine(true)`、`setMinWidth(dp(58))`，actionCol 与按钮显式 WRAP_CONTENT（leftMargin 4dp）。
- 实测 v3.7：状态卡完整显示「重启手机」「软重启」（截图 `报告/阶段6_KernelSU_按钮修复_20261227.png`）。

### 5) 产物/哈希（续19）
- `NOH-AN01-Kit/ksu/src/webui_patch.c`；`ksu/webui_patch` 50,144B sha256 `734eb6f91e44fa784cf0aa959432423ec3a4bae69e9c4dace85d45e597b0479b`
- `NOH-AN01-Kit/ksu/esbuild_arm64` 11,534,582B sha256 `84efbbd2cbf21bbfec2aaf304bee79cb2a4a05fe2ea7b861a87f7b8f213ac27d`
- `NOH-AN01-Kit/ksu/noh_ksu_modules.sh` sha256 `46023af431a7fceeacf0ae28903a12f5fb6ff4e222f560919d72842b61ccf0b4`
- `NOH-AN01-Kit/NOH-Root.apk` v3.7（versionCode 10，已安装真机）sha256 `de85152f25a732c4414eea01fedc7d6087a72d1fe63ef62a9207463ab8a256cc`
- `NOH-AN01-Kit/ksu/device_faker_webroot_chrome78.tgz` 保留作旧版回退 sha256 `55452b4e…`
- 报告：`报告/阶段6_通用WebUI补丁_按钮修复_20261227.txt`；截图 `阶段6_DeviceFaker_通用补丁_20261227.png`、`阶段6_KernelSU_按钮修复_20261227.png`
- 当前设备：脚本 8 已 Root；system_server ART，LSPosed bridge OK，Zygisk Next ✅（zygote_states:3），Device Faker 由通用补丁修复并可打开 GUI；App v3.7 按钮正常。

---

## 0.25 本轮（2026-12-27 续20）：WebView 升级后删除 WebUI 补丁 ✅

- 用户更新系统 WebView 至 `com.huawei.webview 12.1.2.326`（原为 10.0.0.311/Chromium 78）；Device Faker 官方原版 webroot（未转译）在新 WebView 下 GUI 正常显示（截图 `报告/阶段6_DeviceFaker_WebUI_新版WebView_20261227.png`）。
- 按用户要求删除补丁：
  - 设备：从 `/data/adb/device_faker_webroot_orig.tgz` 还原 `/data/adb/modules/device_faker/webroot`（官方原版、含 `parsed?.theme`），删除 `.chrome78_patched`、`_chrome78_polyfill.js`、`/data/adb/ksu/bin/webui_patch`、`/data/adb/ksu/bin/esbuild`、`/data/adb/ksu/device_faker_webroot_chrome78.tgz`、备份 tar 及 /data/local/tmp 残留。
  - 脚本：`ksu/noh_ksu_modules.sh` 移除通用 WebUI 补丁循环与 Device Faker 专用补丁块（仅保留 ksud post-fs-data/services/boot-completed、LSPosed/Zygisk 激活与 zygote 重启）。
  - 部署：`ksu/noh_ksu_deploy.sh`、`8-内核SU模式.ps1`、`app/build.sh`、`app/src/com/noh/root/MainActivity.java` 移除 webui_patch/esbuild/device_faker tar 的复制与推送。
  - 工具包：删除 `ksu/webui_patch`、`ksu/esbuild_arm64`、`ksu/device_faker_webroot_chrome78.tgz`、`ksu/src/webui_patch.c`。
- 重新构建并安装 `NOH-Root.apk v3.8`（versionCode 11）：sha256 `45d88a502b9f907522a6bf1fbf85ef6e3cafe0b724fb0bbf3ec60177beafa6d2`；APK assets 不再包含 webui_patch/esbuild/device_faker 补丁。
- 验证：设备上补丁文件均不存在；Device Faker webroot 为原版；WebView 12.1.2.326 下打开 Device Faker GUI 正常；kernelsu_noh Live、root 命令服务在线、LSPosed lspd 运行、Zygisk Next `zygote_states:3` / `inject_state:1`。


---

## 0.26 本轮（2026-12-27 续21）：用户反馈「软重启有概率失效」→ 一键日志采集工具 ✅

- 新增 `NOH-AN01-Kit/ksu/noh_softreboot_log.sh`（设备端只读采集器，root 运行；打包到 `/data/local/tmp/noh_log_<ts>.tgz` 并复制到 `/sdcard/Download/`），
  新增 `NOH-AN01-Kit/9-收集日志.ps1`（PC 一键：内嵌采集脚本，只需 adb；依次尝试 `/data/adb/su -c` → `nohsu` root socket → `/system/bin/su -c`，
  pull 到 `报告/`，root 全失效时自动降级采集 uid=2000 可见的 `.ksumod.out`/logcat/ps 并 zip）。
- 采集内容：`00_meta`（boot_id/uptime/boot_epoch/SELinux/kernelsu_noh/root socket/`.ksumod.out` mtime 是否本次开机/App v 版本）、`01_props`、`02_ps`、
  `03_ksumod.out`（最关键）、`04_app`（`noh_agent.log` + App files 副本）、`05_lsposed`、`06_modules`（markers/module.prop）、`07_zygisk`（status + maps）、
  `08_dmesg`、`09_logcat`（all/crash/key）、`10_pstore`、`11_root_service`、`12_hashes`。
- 用户侧只需：失效后**别重启、别重跑脚本 8** → 双击 `9-收集日志.ps1` → 发回 `报告/noh_log_*.tgz` 1 个文件；无电脑可用 root 终端直接跑
  `/data/adb/su -c 'sh /data/local/tmp/noh_softreboot_log.sh'` 后从 `/sdcard/Download/` 分享。
- 定位表见 `NOH-AN01-Kit/说明.md` 末节：`.ksumod.out` 不存在 / `MAPLE_SS` / `ZYGOTE_RESTART_FAILED`（每轮 15s，慢机可能误报）/ `LSPD_*` / `BRIDGE_WAIT`（10s，可能误报）/ zygote maps 无 libzygisk / 已硬重启（`boot_compare=different_boot…`）。
- 待改（未动 App v3.8）：App UI 日志写盘 + 「导出日志」按钮；软重启命令保留 `.ksumod.last.out`；模块脚本 echo 加时间戳、保留 ksud 阶段输出；放长 15s/10s 等待。
- 未真机验证（当前无设备连接）：两份脚本已通过 `sh -n` 与 PowerShell 语法解析；下次设备连上先跑一次 `9-收集日志.ps1` 验证产物。


---

## 0.27 本轮（2026-12-27 续22）：NOH-Root App v3.9 —— 导出日志 + Material 风格 + 底部导航（主页 / 运行日志）✅

- 改动（`NOH-AN01-Kit/app/src/com/noh/root/MainActivity.java`，versionCode 12 / versionName 3.9，已安装真机 2FD0221427000230）：
  1. **导出日志**：运行日志页新增「导出日志」按钮（清空旁）。有 root 时把 `ksu/noh_softreboot_log.sh`（已加入 assets）拷到 files 目录 → root 命令服务执行 → 解析 `LOG_TMP=` → `cp` 到 App files 目录 → 调 `ACTION_CREATE_DOCUMENT` 让用户用系统文件管理器选保存位置并写入；无 root / 服务不在时自动降级生成 `noh_log_<ts>.txt`（App 信息 + 运行日志 + `noh_agent.log`）再走同一保存流程（实测未 root 状态导出成功，5664B 文本）。
  2. App 运行日志持久化到 `files/noh_ui.log`（setLog 覆盖 / appendLog 追加，>400KB 自动截尾），被软重启杀掉重开后可恢复显示，也会被设备端采集器纳入 `04_app/noh_ui.log.txt`（`ksu/noh_softreboot_log.sh` 与 `9-收集日志.ps1` 内嵌副本已同步更新）。
  3. **去 M/K 字母**：模式卡片不再有 M/K 圆形徽章，改为标题行 + 标签（不完善/推荐）+ 描述 + ● 已选择。
  4. **底部导航栏**（Material）：两个导航项「主页」（`res/drawable/ic_home.xml`）与「运行日志」（`res/drawable/ic_log.xml`），选中项有 indicator 药丸 + 图标/文字变色；原界面的运行日志卡整体移到「运行日志」页。
  5. **上下滑动**：主页内容包在 ScrollView；运行日志页日志区独立 ScrollView 占满剩余高度。
  6. **Material Design**：新增 `res/values/styles.xml` AppTheme（`Theme.Material.NoActionBar` + 深色配色/主色 `#6E9FFF`），卡片 20dp 圆角 + 1dp 描边 + elevation，药丸主按钮/次级按钮/标签 chip、底部栏带分隔线与投影、top app bar 标题 + 可展开设备信息。
- 产物：`NOH-AN01-Kit/app/NOH-Root.apk` v3.9（11,507,069 B，sha256 `2abc7c28e3172b49b3f29dbdd55fd41295a9c8b4f258af40d564b7e8e4a16475`）；截图 `报告/阶段6_App_v3.9_{主页,运行日志,导出选择位置,导出成功}.png`。
- 实测：真机安装启动无崩溃；主页/运行日志切换、材料风格布局正常；未 Root 状态下点导出 → 系统文件选择器（下载内容）→ 保存 → `日志已导出：noh_log_*.txt` toast，文件内容正确。**root 状态的 tgz 导出路径未在本轮真机复测（当前设备未 Root、root 服务不在），等设备 root 后点一次导出确认。**

- **续22b（用户要求）**：配色改为安卓默认浅色（`Theme.Material.Light.NoActionBar`，背景 `#F5F5F5`、卡片白、主色 `#2F6BFF`、浅色状态栏/导航栏深色图标）；App 版本升为 **v3.9.1**（versionCode 13，sha256 见 `NOH-AN01-Kit/NOH-Root.apk`），已安装真机；截图 `报告/阶段6_App_v3.9.1_{主页,运行日志}.png`。

- **续22c（App v3.9.3，versionCode 15）**：
  1) 用户要求：root 命令输入栏从主页移到「运行日志」页底部（日志卡 weight=1，底部 input+执行；主页不再有命令栏）。截图 `报告/阶段6_App_v3.9.3_*.png`。
  2) 真机 Root 导出验证通过：日志页「导出日志」→ 约 35s 采集 → SAF 文件选择器 → 保存 `noh_log_20261227_222245.tgz`（169,252 B，tar 28 条目，含 00_meta~12_hashes、pstore、noh_ui.log）→ toast + 日志追加 `[导出]` 行。
  3) 修复：`ksu/noh_softreboot_log.sh` 曾因 Windows 写入成 CRLF，设备 mksh 第16/17行报错导致 `LOG_TMP` 缺失→App 回退 txt；已转 LF 并重新嵌入 `9-收集日志.ps1`（以后改该脚本务必 `newline="
"`）。
  4) 采集脚本对 logcat（10s/6s）和 dumpsys（8s）加 `timeout`：本机 logd 偶发 logcat -d 阻塞，之前会卡死导出；加保护后 09_logcat_*.txt 为空但导出正常完成。
  5) 产物：`NOH-AN01-Kit/NOH-Root.apk` v3.9.3 sha256 `dfc776a511511f89676161f51ca2890bdbc1851a5d60dcaf05dc331c6af269e5`；报告 `报告/阶段6_App_v3.9.3_root导出日志测试_20261227.txt`。

---

## 0.28 本轮（2026-12-27 续23）：KernelSU 管理器 v3.3.2（32767）Android 10 / LKM 适配补丁 ✅

- 用户新增 `KernelSU_v3.3.2_32767-release.apk` 与 `KernelSU-main/` 源码（源码 manager `androidMinSdkVersion=31`、`KERNEL_SU_UAPI_VERSION=7`；新管理器 Compose UI 只在 API 31+ 构建；`libksud.so` 二进制 Note 为 r29 但 `minSdk=31`）。
- 目标：把新版管理器改到 NOH（Android 10 / API 29 / kernelsu_noh uapi 6）可安装、可启动、libksud 不走被 app seccomp 禁掉的 reboot syscall。
### 1) APK 补丁（arm64-v8a / classes.dex / AndroidManifest.xml）
- `AndroidManifest.xml` 二进制 AXML：`minSdkVersion 31 → 29`（文件偏移 `0x17d8`，data `0x1f→0x1d`）。
- `lib/arm64-v8a/libksud.so`：新版有两处 `reboot(142, 0xdeadbeef, 0xcafebabe, 0, &fd)` 获取 `[ksu_driver]`：
  - vaddr `0x3a0940..0x3a0964`（内联 `svc #0`）：重写 10 条指令为 `prctl(0xdeadbeef,100,&fd,0,0)`（`mov w8,#0xa7; svc #0`）。
  - vaddr `0x3b9284..0x3b92a8`（`bl syscall@plt`）：重写为 `prctl@plt`（`0x512710`）。
  - 两处均保留 fd 初值 `-1` 与后续 `ldr w0,[sp,#0xb90/x29,#0x1c]`；其余 `libksud --version`/`debug info` 在真机正常。
- `classes.dex` 的 Android 10/API29 降级补丁（源码级原因来自 minSdk31 时 R8 折叠掉了 API 版本分支）：
  - `oa1.a(Context)I`：`Configuration.fontWeightAdjustment`(API31) → 返回 0。
  - `eh5.c(View,sl5)`：去掉 `WindowInsetsAnimation$Callback`/`tl5` 引用 → 直接 return。
  - `yl3.B(Display,I)`：`Display.getRoundedCorner` → 返回 null；`hg5`/`kn4` 两处 `WindowInsets.getRoundedCorner` 调用 → null。
  - `lm5.a(I)I`、`mm5.a(I)I`：`WindowInsets$Type` 位映射改为返回原掩码（`v4`/`v5`）；`sw4.a()` 返回 512（systemOverlays）；`nm5` 构造器强制实例化 `fm5`（Impl29，而非 hm5/Impl30），`cm5.I` visible insets 异常 → 返回 null。
  - `vh4.onChildViewAdded`：`android.window.SplashScreenView`(API31) → no-op。
  - `t14.y`：跳过第二次 `Window.setDecorFitsSystemWindows`(API30)；`dx0.a` 尾部 `WindowInsetsController` 外观设置跳过；`be3(Window,qj2)` 不再调 `Window.getInsetsController`（置 null，走旧 Window systemUiVisibility 路径）；`pi2.u` 直接返回 Unit。
  - `bh0.a` 直接返回原 WindowInsets；`bh0.b` no-op；`bh0` 构造跳过 `zg0`（WindowInsetsAnimation$Callback 子类），`bh0.g` 字段类型改为 Object；`jr2.h` 跳过 `setWindowInsetsAnimationCallback`。
  - `lf.a/lf.c`：`ViewTranslationCallback` 清理/设置跳过并 return；`10f554` 去掉 `View.setImportantForContentCapture`(API30)；`pm5.b` 的 `DisplayCutout.getCutoutPath`(API31) → null。
  - `yz4.e`：改委托 `bn5.f` 单例；`bn5.e` 重写为 `Context.getResources().getConfiguration().screenWidthDp/screenHeightDp * DisplayMetrics.density` + `Rect + wm5`（code_item registers_size 3→5，45/50 units），替代 `WindowManager.getCurrentWindowMetrics`(API30)。
  - `ea0.c` 返回 null；`kk1.l` 跳过 `RenderNode.setRenderEffect`(API31)；`jf.a`（`View.isShowingLayoutBounds` API30）→ false。
  - 全部 40 处 `java.util.Objects.checkIndex(II)I`（API30、返回值均未使用）invoke 置 nop。
  - 重新计算 classes.dex SHA-1 signature 与 Adler32 checksum。
- 重签：zipalign -p 4 + apksigner v1/v2/v3，复用 CDY 测试 key（`CN=KernelSU CDY`，与旧管理器相同签名，`adb install -r` 直接覆盖成功）。
### 2) 真机结果（NOH-AN01，Android 10）
- 安装：`Success`；启动无崩溃；未 Root 时首页正常显示 管理器版本 v3.3.2 (32767-7)/内核版本 4.14.116（“不支持 KernelSU…只支持 GKI 内核”=无驱动状态）。
- 脚本 8 (`8-内核SU模式.ps1 -NoReboot`) 取得 KernelSU root PASS（kernelsu_noh Live ver=32302、sucompat uid=0、LSPosed/Zygisk 激活）。
- Root 后打开新版管理器：正常显示「工作中 [越狱模式] 版本：32302-0」、管理器版本 v3.3.2 (32767-7)、内核版本 4.14.116；无崩溃/SIGSYS。
  - 顶部红条「需要更新内核」：新版管理器 `KERNEL_SU_UAPI_VERSION=7`，本模块 uapi=6（且模块 GET_INFO_LEGACY 仅 `copy_to_user(...,12)` 致 uapi_version 读出 0）→ `Natives.isFullFeatured()` false，进入限制模式（仅主页，无底部导航/超级用户/模块页）；root 本身不受影响。
- 已打补丁 `libksud.so` 真机执行：`ksud 3.3.2 (uapi: 7)`；`debug info` → version 32302, flags 0x7, uapi_version 0, lkm true, late_load true；RC=0，无 seccomp SIGSYS。
- 限制：若要让新版管理器解锁完整功能，需要把 `kernelsu_noh.ko` 从 uapi6 升到 uapi7（新增 `NEW_GET_ALLOW_LIST`、`GET_UID_POLICY_SNAPSHOT/EVENT_FD` 等 ioctl 与 UID policy 模型），不在本轮“改安装包”范围内；旧管理器 v3.1.0 备份在 `_work/ksu_new/KernelSU_manager_v3.1.0_32302_cdy.apk`。
### 3) 产物/哈希
- `NOH-AN01-Kit/ksu/KernelSU_manager.apk` = `NOH-AN01-Kit/app/assets/KernelSU_manager.apk` = `_work/ksu_new/KernelSU_v3.3.2_32767_noh.apk`：
  `KernelSU v3.3.2`（versionCode 32767，minSdk 29，CDY debug key），14,890,088 B，sha256 `4eed4da4756ca79ceee94797e7fd438c56256aa7cdf080fc8d0a9139c76ff7c1`。
- 原始未改包：`KernelSU_v3.3.2_32767-release.apk`（sha256 `6ec8cf9b…`，minSdk 31 / 官方签名）。
- 补丁脚本：`NOH-AN01-Kit/ksu/src/patch_kernelsu_manager.py`（同步至仓库 `kit/ksu/src/patch_kernelsu_manager.py`，可复现 APK 内 manifest/libksud/dex 修改）。
- 已同步 GitHub（`NOH-AN01-TempRoot`）：`kit/ksu/KernelSU_manager.apk`、`docs/HANDOFF.md`、`kit/说明.md`、`kit/ksu/src/patch_kernelsu_manager.py`、README/CREDITS/CHANGELOG；按用户要求删除 README 截图段（远端已删）并删除 `docs/images/*.png` 截图源文件（保留 `logo.svg`）。
- 当前设备：脚本 8 KernelSU 模式已 Root（kernelsu_noh Live，lspd/zygote 激活）；勿 force-stop stage5/App。

---

## 0.29 本轮（2026-12-27 续24）：需要超级用户/模块页 → 回退 KernelSU 管理器 v3.1.0（32302）✅

- 用户要求：「需要超级用户/模块页。评估回退3.1版本还是继续修改的工程量，选择其一完成目的。」
### 1) 方案评估
- 继续改 v3.3.2 管理器：新版 `Natives.isFullFeatured()` 要求 `kernelUAPIVersion == managerUAPIVersion`（管理器常量 7），且 JNI `getSuperuserCount/getAllowList` 使用 `KSU_IOCTL_NEW_GET_ALLOW_LIST`（IOWR 新布局）、超管/设置使用新 `app_profile` 结构与 `KSU_IOCTL_GET_UID_POLICY_SNAPSHOT/EVENT_FD` 等 UAPI 7 命令；当前 `kernelsu_noh.ko` 为 uapi6，仅有 legacy 6/7/11/12 等 ioctl。要解锁完整页需同时改 `libkernelsu.so` JNI + 内核模块协议（重新编译/签名/加载 LKM），属内核通信层改造，工作量和真机风险都大。
- 回退 v3.1.0：CDY 的 `KernelSU_v3.1.0_32302_cdy.apk` 使用 legacy uapi6 ioctl，之前已真机验证超级用户/模块页/授权开关正常；与现有 `kernelsu_noh.ko` 完全匹配。工程量最小、可立即恢复目的。
- 决定：回退 v3.1.0（保留 v3.3.2 补丁 APK 与 `patch_kernelsu_manager.py` 作为以后升级 LKM uapi7 的参考，不放入 kit）。
### 2) 实施
- `NOH-AN01-Kit/ksu/KernelSU_manager.apk`、`NOH-AN01-Kit/app/assets/KernelSU_manager.apk` 恢复为 v3.1.0（32302 补丁版）：7,911,818 B，sha256 `d17e753d06a0f2db4b6950c50ffa5f59c125ab2e57cf1feb9febb6fe861dc828`。
- `8-内核SU模式.ps1` 安装失败回退正则增加 `INSTALL_FAILED_VERSION_DOWNGRADE|INSTALL_FAILED_PERMISSION_MODEL_DOWNGRADE`（若设备上装过 v3.3.2，会先 uninstall 再装 v3.1.0），保持 UTF-8 BOM+CRLF。
- 真机降级安装：`adb install -r -d NOH-AN01-Kit/ksu/KernelSU_manager.apk` → Success（versionCode 32302 / v3.1.0）。
### 3) 真机验证（Android 10，脚本 8 KernelSU root）
- 首页：正常工作中 版本 32302，超级用户 2，模块 3，管理器版本 v3.1.0 (32302)。
- 超级用户页：正常列出 MT管理器/SHELL/58同城/Edge/Link Now/NOH Root/QQ浏览器，ROOT 标签正常。
- 模块页：正常列出 Device Faker v1.7.0、LSPosed v2.2.3 (7982)、Zygisk Next 1.5.3（Root: ✅KernelSU 32302）并可开关/卸载。
- 截图：`_work/ksu_new/screen_old_manager_home.png`、`screen_old_superuser.png`、`screen_old_modules.png`。
### 4) 产物/同步
- kit/仓库 `kit/ksu/KernelSU_manager.apk` = v3.1.0 sha256 `d17e753d…`；v3.3.2 补丁包保留 `_work/ksu_new/KernelSU_v3.3.2_32767_noh.apk`（sha256 `4eed4da4…`），`kit/ksu/src/patch_kernelsu_manager.py` 保留作参考。
- 仓库 README/CREDITS/CHANGELOG/说明 同步改为当前使用 v3.1.0 管理器，并记录 v3.3.2 仅适用于 uapi7 内核的限制；`kit/8-内核SU模式.ps1` 同步降级安装兜底。
- 当前设备：v3.1.0 管理器已安装并前台，KernelSU uapi6 root 正常（kernelsu_noh Live），LSPosed/Zygisk 模块正常。
