# NOH-AN01-TempRoot

面向华为 Mate 40 Pro（NOH-AN01，Kirin 9000 / EMUI 11.0.0.192 / Android 10 / Linux 4.14.116）的临时 Root 研究工具集。集成 Android 端管理应用、适配该内核配置的 KernelSU 可加载模块（LKM）以及 Windows PowerShell 辅助脚本。所有改动仅驻留于单次启动周期内，设备重启即完全恢复原状，无需解锁 Bootloader 或刷写系统分区，亦不改变 Verified Boot 状态。

![Platform](https://img.shields.io/badge/platform-Android%2010%20(EMUI%2011)-blue)
![Device](https://img.shields.io/badge/device-HUAWEI%20NOH--AN01-cf0a2c)
![Kernel](https://img.shields.io/badge/kernel-4.14.116-orange)
![App](https://img.shields.io/badge/app-v3.9.3-success)
![License](https://img.shields.io/badge/license-MIT-lightgrey)

> [!WARNING]
> **仅限安全研究与自有授权设备测试。** 运行过程受内核并发时序影响，可能引发内核异常、设备自动重启或未保存数据丢失。使用前请完整阅读 [`DISCLAIMER.md`](DISCLAIMER.md)。本项目仅在华为 NOH-AN01（固件 `EMUI 11.0.0.192`，内核 `4.14.116 #1 SMP PREEMPT Mon Nov 8 21:19:59 CST 2021`）实机验证，请勿直接用于其他机型或固件版本。

---

## 功能概览

| 模块 | 说明 |
|---|---|
| **Android 客户端（推荐）** | `NOH-Root.apk`（v3.9.3），支持脱离 PC 独立运行。内置模式切换、硬件与内核信息检视、终端命令执行、软重启及诊断日志导出功能。 |
| **KernelSU 模式** | 加载针对本机内核配置编译的 `kernelsu_noh.ko`（兼容 CFI、`MODVERSIONS` 与模块签名校验），配合 KernelSU Manager v3.1.0（32302 兼容构建）提供完整的超级用户授权与模块管理；支持 `.allowlist` 跨重启持久化、模块自动挂载激活（LSPosed / Zygisk Next）以及保留内核态状态的软重启。 |
| **Magisk 兼容模式** | 基于后台守护进程（Unix 域套接字）与 `overlayfs` 提供全局 `/system/bin/su` 及 `/data/adb` 目录结构。该模式不包含内核态模块机制，仅作为备选方案。 |
| **PC 端调试脚本** | `kit/1-体检.ps1` 至 `kit/9-收集日志.ps1`，基于 ADB 完成环境检查、分阶段验证、模式部署、远程命令执行与故障日志拉取。 |
| **日志与诊断归档** | 客户端「导出日志」与 `9-收集日志.ps1` 均可采集系统属性、进程状态、模块输出、`dmesg`、`logcat`、`pstore` 及关键文件校验值，统一归档为 `noh_log_*.tgz`。 |
| **源码与技术文档** | 包含各阶段 C 源码（`kit/probe/`）、LKM 源码（`kit/ksu/src/`）、客户端工程（`kit/app/`）、符号与逆向脚本（`tools/`），以及架构说明 [`docs/DESIGN.md`](docs/DESIGN.md) 和目标内核参数 [`docs/TARGET.md`](docs/TARGET.md)。 |

---

## 使用说明

### 一、Android 客户端（推荐）

1. 从 [Releases](../../releases) 或仓库 [`kit/NOH-Root.apk`](kit/NOH-Root.apk) 获取安装包，通过手机本地安装或执行 `adb install -r NOH-Root.apk` 部署。
2. 启动应用并保持屏幕常亮、应用处于前台；可通过顶部「详情」核对当前机型、系统版本与内核构建信息。
3. 保持默认的 **KernelSU 模式**，点击 **「一键启动 KernelSU 模式」**，等待约 15–45 秒完成初始化。
   - 若因时序未命中触发内核崩溃，设备将在约 40–60 秒内自动重启恢复；开机后重新打开应用再次执行即可。
   - 单次开机周期内仅需执行一次；若同一启动周期内连续 2–3 次返回未命中提示，建议手动重启设备后再试。
4. 状态栏显示「已 Root · KernelSU 模式 ✓」即表示部署完成。可在「运行日志」页面底部输入命令（如 `id`）验证权限，或直接拉起 KernelSU 管理器。
5. **运行期进程保持**：生效期间请勿强行停止（Force Stop）本应用或终止后台常驻进程（`stage5`），否则内核引用失效将直接触发系统重启。
6. **模块生效与模式切换**：安装或更新 KernelSU 模块（如 Zygisk Next、LSPosed、Device Faker）后，点击应用内「软重启」即可重新拉起用户态环境并加载模块，无需重跑提权流程；如需切换工作模式或还原系统状态，请执行完整重启。
7. **应用版本更新**：更新 `NOH-Root.apk` 前请先重启手机使其回到未激活状态；在已激活状态下覆盖安装会终止应用进程并导致系统重启。

### 二、PC 端 PowerShell 脚本

脚本位于 [`kit/`](kit/) 目录（UTF-8 BOM 编码），需在 Windows PowerShell 5.1 环境下配合 `adb` 使用。执行前请确认 `adb devices` 已识别设备，且系统已完成启动（`sys.boot_completed=1`，建议开机满 60 秒后操作）。运行产物默认输出至 `kit/报告/`。

| 脚本 | 说明 |
|---|---|
| `1-体检.ps1` | 设备信息、内核构建指纹与运行环境只读检查 |
| `2-扫描内核地址.ps1` / `3-阶段2-泄漏内核地址.ps1` | 内核地址空间扫描与 `mm_struct` 侧信道验证 |
| `4-阶段3-4-任意写验证.ps1` | 阶段 3/4 原语独立验证脚本 |
| `5-阶段1-定位内核基址.ps1` | 基于 `tracefs` 计算 KASLR 偏移量 |
| `6-阶段6-临时root.ps1` + `7-运行root命令.ps1` | 部署 Magisk 兼容模式并连接后台命令服务 |
| `8-内核SU模式.ps1` | 部署 KernelSU 模式（包含 LKM 加载、`/data/adb` 初始化、管理器安装、模块激活与自检） |
| `9-收集日志.ps1` | 自动按序尝试 `/data/adb/su`、`nohsu`、`/system/bin/su` 采集完整诊断包并拉取至本地；无高权限时自动回退采集常规日志 |

### 三、日志采集与故障定位

- **客户端导出**：进入「运行日志」页点击「导出日志」并选择存储路径。已激活状态下导出完整 `.tgz` 归档，未激活状态下导出纯文本界面日志。
- **终端手动采集**（已激活状态）：执行 `/data/adb/su -c 'sh /data/local/tmp/noh_softreboot_log.sh'`，归档文件生成于 `/sdcard/Download/noh_log_*.tgz`。
- **PC 端采集**：运行 `kit/9-收集日志.ps1`，归档文件将保存至 `kit/报告/noh_log_*.tgz`，可直接用于问题排查。

---

## 目录结构

```text
NOH-AN01-TempRoot/
├─ README.md / CHANGELOG.md / DISCLAIMER.md / CREDITS.md / LICENSE
├─ kit/                          # 发布包主体目录
│  ├─ 1-体检.ps1 … 9-收集日志.ps1
│  ├─ 说明.md                    # 详细使用手册与故障排查索引
│  ├─ NOH-Root.apk               # Android 客户端预编译包（v3.9.3, versionCode 15）
│  ├─ app/                       # 客户端源码、清单文件、资源及构建脚本
│  ├─ ksu/                       # KernelSU 运行期资产、激活脚本与 LKM 源码（src/）
│  ├─ probe/                     # 核心程序与分阶段验证工具源码及二进制文件
│  └─ dev/                       # 目标内核偏移头文件、配置参数与符号表
├─ docs/
│  ├─ DESIGN.md                  # 架构设计与实现细节
│  ├─ TARGET.md                  # NOH-AN01 4.14.116 符号偏移、结构体布局与内存映射
│  ├─ BUILDING.md                # 客户端、LKM、核心程序及发布包构建指南
│  ├─ noh_an01_4.14.116_target.conf
│  └─ images/logo.svg            # 客户端图标矢量源文件
├─ tools/                        # 仓库校验、打包及二进制分析辅助脚本
│  ├─ config.txt / kgen_noh/     # 目标设备内核配置与生成的构建头文件
│  └─ icon/                      # 客户端多分辨率图标生成脚本
└─ .github/                      # CI 发布工作流与仓库模板
```

---

## 实现概览

```text
CVE-2026-43499 (GhostLock) 4.14.116 移植
  KASLR slide 泄漏 (tracefs sched_blocked_reason / App 域 PRFM 侧信道)
  → KernelSnitch mm_struct 泄漏（futex 桶侧信道，2048 桶）
  → order-3 slab 页回收 / SKB payload spray（payload_base = page_base - 0xe80）
  → futex-PI remove_waiter UAF (悬空 waiter)
  → pselect6 栈位图伪造 waiter->tree/lock/prio（waiter = stack_fds + 0x40）
  → sched_setattr 触发 rb_erase 任意写（8 字节，写 fake_fops 到 ashmem_misc.fops）
  → 劫持 ashmem_misc.fops → configfs kRead/kWrite 内核任意读写（立即还原全局 fops）
  → pid=0 技巧 + cred uid/gid=0/caps 满 + securebits 清零
  → SELinux: policydb.permissive_map 热换 fake ebitmap + 已缓存 AVC 节点打 permissive 标记
  → fork/exec 得到 uid=0 满能力 root 子进程（自动登记 HKIP 位图）+ 常驻 root 命令服务
  → Magisk 模式: overlayfs 全局 /system/bin/su
  → KernelSU 模式: keyring 热换 builtin_trusted_keys + init_module(kernelsu_noh.ko)
                  + sucompat + .allowlist 持久化 + ksud 模块激活 + 软重启
```

各阶段具体设计、关键数据结构与竞态窗口收敛策略详见 [`docs/DESIGN.md`](docs/DESIGN.md)；目标固件的内核符号偏移、结构体定义与内存布局详见 [`docs/TARGET.md`](docs/TARGET.md)、`kit/dev/target_pack.h` 及 `docs/noh_an01_4.14.116_target.conf`。

---

## 源码构建

完整环境要求与编译流程见 [`docs/BUILDING.md`](docs/BUILDING.md)，核心组件构建命令如下：

- **Android 客户端**：在 `kit/app` 目录下执行 `bash build.sh`（依赖 JDK、Android Build-Tools 与对应平台 `android.jar`；脚本将自动内嵌 `../probe/stage5` 与 `../ksu/*` 资产并使用测试签名打包，默认口令 `android`）。
- **核心二进制（`stage5`）**：在 `kit/probe/` 目录下执行 `zig cc -target aarch64-linux-musl -static -Os -pthread -o stage5 stage5.c`。
- **KernelSU 内核模块**：执行 `kit/ksu/src/build_ksu.sh`（需准备 Linux 4.14.116 内核源码树、`tools/kgen_noh` 配置头文件、`zig` 与 `openssl`，详见 [`kit/ksu/src/README.md`](kit/ksu/src/README.md)）。

---

## 注意事项与已知限制

- **生命周期与单次执行约束**：所有修改随系统重启失效，`kernelsu_noh.ko` 需在每次冷启动后重新加载；同一启动周期内仅允许执行一次提权流程。
- **并发竞态稳定性**：当前版本在冷启动实测中通过率为 5/5，但受系统负载影响仍存在低概率竞态失手并触发自动重启的情况（约 40–60 秒恢复）；若在写入阶段前提前检出未命中（`MISMATCH` / `stage5 FAIL`），进程将安全退出而不会引发内核崩溃。
- **常驻进程依赖**：激活成功后，`stage5` 与后台守护进程需持续驻留内存以维持内核态引用，请勿手动 `kill` 相关进程或清理客户端后台；如需切换工作模式，请通过完整重启实现。
- **模块运行时兼容性**：在华为方舟（Maple）`system_server` 环境下首次启用 LSPosed 时，脚本会写入 `persist.mygote.ss.disable=1`，需执行一次完整重启后生效；执行「软重启」会重建用户态环境并关闭当前应用界面，但内核态权限保持有效，重新打开客户端即可自动识别状态。
- **KernelSU Manager 版本说明**：随包分发的管理器为 v3.1.0（32302 兼容构建），与当前模块的 UAPI v6 接口匹配，可正常使用超级用户与模块管理页面。更高版本（如 v3.3.2）依赖 UAPI v7 的 `NEW_GET_ALLOW_LIST` 及 UID 策略接口，在当前 LKM 下仅能显示主页，其适配脚本 `kit/ksu/src/patch_kernelsu_manager.py` 仅留作后续接口升级参考。
- **模块 WebUI 渲染要求**：Device Faker 等模块的 WebUI 依赖较新的系统 WebView 组件（如 `com.huawei.webview 12.1.2.326`）；若设备仍停留在出厂自带的 Chromium 78（`10.0.0.311`），页面将出现白屏。
- **持久化目录变更**：启用 KernelSU 模式会将 `/data/adb`、`/data/adb/ksu`、`/data/adb/su` 的权限分别设置为 `0711`、`0700`、`0755`。上述变更保留在 `/data` 分区，不影响 Magisk 兼容模式运行。

更多故障现象与日志检索方法请参阅 [`kit/说明.md`](kit/说明.md)。

---

## 构建产物与校验

GitHub Releases 提供预打包工具集 `NOH-AN01-Kit-<tag>.zip`、`NOH-AN01-Kit-<tag>.tar.gz`、独立安装包 `NOH-Root-<tag>.apk` 以及校验清单 `SHA256SUMS.txt`（可通过 `sha256sum -c SHA256SUMS.txt` 校验完整性）。

推送版本标签后由 [`.github/workflows/release.yml`](.github/workflows/release.yml) 自动完成构建发布；本地可通过以下命令生成一致的归档包：

```bash
python3 tools/make_release_zip.py --tag v3.9.3 --out dist
```

`v3.9.3` 核心构建产物 SHA-256 校验值：

```text
NOH-Root.apk           dfc776a511511f89676161f51ca2890bdbc1851a5d60dcaf05dc331c6af269e5  (11,507,069 B)
probe/stage5           149bb1106d491593055bbd72853290539fc925f81d526087c84b9b9293d4a232
ksu/kernelsu_noh.ko    dea7ccb36696cf3e7e42def830779b196d550ca755e77c12d9e7ac4c1e1edff6
ksu/noh_ksu_modules.sh 587f2bed35485fdb4fa3401d1738a8fdeac9cad6d3c331b02ede68de976261b2
ksu/noh_softreboot_log.sh 3717a75f0cce5cd3188ddc7fd3074f7129bbd79dcb31f3a3872093a9ca33b958
ksu/KernelSU_manager.apk d17e753d06a0f2db4b6950c50ffa5f59c125ab2e57cf1feb9febb6fe861dc828  (7,911,818 B, v3.1.0 32302)
```

---

## 参考与致谢

- **CVE-2026-43499 / GhostLock** 公开漏洞研究（Linux 5.10 参考实现）
- **CDY-GhostLock-KernelSU**（Kirin 平台 Linux 4.14.116 机型 CDY-TN00 移植方案）
- **NOH-AN00-temp-root-magisk**（NOH 系列机型工程化与挂载方案参考）
- **KernelSU**（GPL-3.0）

详细来源说明与第三方组件声明见 [`CREDITS.md`](CREDITS.md)。本仓库仅包含本项目实现代码与可再分发构建产物，未收录上述参考项目的原始仓库文件。

## 许可证

本项目原创代码与文档采用 **MIT License** 授权（详见 [`LICENSE`](LICENSE)）；随包分发的第三方组件遵循其各自开源许可证（详见 [`CREDITS.md`](CREDITS.md)）。使用前请务必阅读 [`DISCLAIMER.md`](DISCLAIMER.md)。

---

<details>
<summary><b>English Overview</b></summary>

**NOH-AN01-TempRoot** is a non-persistent root research toolkit targeting the Huawei Mate 40 Pro (`NOH-AN01`, Kirin 9000, EMUI 11.0.0.192 / Android 10, Linux `4.14.116`). It combines a backported kernel privilege escalation workflow with a custom-built KernelSU loadable kernel module (LKM) and a standalone Android client. All state is strictly volatile—rebooting restores the stock system without altering partitions or Verified Boot status.

- **Android Client (`NOH-Root.apk` v3.9.3)**: Standalone deployment supporting KernelSU LKM mode (default) and a fallback `overlayfs`-based Magisk-compatible mode, built-in root command execution, userspace soft reboot, and diagnostic log export.
- **KernelSU LKM & Ecosystem**: Ships with `kernelsu_noh.ko` compiled against the target 4.14.116 configuration (handling Clang CFI, `MODVERSIONS`, and module signature enforcement) paired with KernelSU Manager v3.1.0 (build 32302, UAPI v6). Supports persistent allowlists across reboots (`.allowlist`), automated `ksud` / LSPosed / Zygisk Next activation, and soft reboots that preserve the loaded LKM.
- **Host Tooling (`kit/*.ps1`)**: Windows PowerShell scripts over ADB for read-only environment checks, stage-by-stage verification, automated deployment, and diagnostic bundle collection (`9-收集日志.ps1`).
- **Documentation**: Architectural notes in [`docs/DESIGN.md`](docs/DESIGN.md), symbol/struct offsets in [`docs/TARGET.md`](docs/TARGET.md), and build instructions in [`docs/BUILDING.md`](docs/BUILDING.md).
- **Scope & Disclaimer**: Intended strictly for security research on authorized hardware. Tested solely on the exact firmware build noted above; race conditions may cause kernel panics and automatic reboots. See [`DISCLAIMER.md`](DISCLAIMER.md) before use.

</details>
