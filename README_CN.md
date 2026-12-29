# NOH-AN01-TempRoot

[English](README.md) | **简体中文**

面向华为 Mate 40 Pro（`NOH-AN00` / `NOH-AN01`，Kirin 9000 / EMUI 11.0.0.192 / Android 10 / Linux 4.14.116）的临时 Root 研究工具集。集成 Material Design 3 Android 端管理应用、适配该内核配置的 KernelSU 可加载模块（LKM）以及 Windows PowerShell 辅助脚本。所有改动仅驻留于单次启动周期内，设备重启即完全恢复原状，无需解锁 Bootloader 或刷写系统分区，亦不改变 Verified Boot 状态。

![Platform](https://img.shields.io/badge/platform-Android%2010%20(EMUI%2011)-blue)
![Device](https://img.shields.io/badge/device-HUAWEI%20NOH--AN00%20%2F%20NOH--AN01-cf0a2c)
![Kernel](https://img.shields.io/badge/kernel-4.14.116-orange)
![App](https://img.shields.io/badge/app-v4.3.0-success)
![Author](https://img.shields.io/badge/author-CoolApk%40HuyaObserver-395ba9)
![License](https://img.shields.io/badge/license-MIT-lightgrey)

> [!WARNING]
> **仅限安全研究与自有授权设备测试。** 运行过程受内核并发时序影响，可能引发内核异常、设备自动重启或未保存数据丢失。使用前请完整阅读 [`DISCLAIMER.md`](DISCLAIMER.md)。本项目已在华为 Mate 40 Pro（`NOH-AN00` / `NOH-AN01`，固件 `EMUI 11.0.0.192`，内核 `4.14.116 #1 SMP PREEMPT Mon Nov 8 21:19:59 CST 2021`）实机验证，请勿直接用于其他机型或固件版本。

---

## 功能概览

| 模块 | 说明 |
|---|---|
| **Android 客户端（推荐）** | `KirinSU.apk`（**KirinSU** v4.3.0，Material Design 3），支持脱离 PC 独立运行。内置中英双语实时切换、可左右滑动切换的四页签界面（主页/模块/终端/设备）与 M3 滑动/弹出/加载动效、深浅色与 4 套 Material You 色板、目标机型（`NOH-AN00` / `NOH-AN01`）与系统/内核版本一致性检查告警、5 步提权进度追踪、干净未命中自动重试（最多 3 次）与同开机周期毒守卫（`POISON_SAME_BOOT`）、KernelSU 模块开关、实用工具箱、快捷命令终端、诊断日志导出与顶栏「关于（支持 GitHub Release 检查更新）/ 语言 / 电源」控制。 |
| **KernelSU 模式** | 加载针对本机内核配置编译的 `kernelsu_noh.ko`（兼容 CFI、`MODVERSIONS` 与模块签名校验），配合 KernelSU Manager v3.1.0（32302 兼容构建）提供完整的超级用户授权与模块管理；支持 `.allowlist` 跨重启持久化、模块自动挂载激活（LSPosed / Zygisk Next）以及保留内核态状态的软重启。 |
| **Magisk 兼容模式** | 基于后台守护进程（Unix 域套接字）与 `overlayfs` 提供全局 `/system/bin/su` 及 `/data/adb` 目录结构。该模式不包含内核态模块机制，仅作为备选方案。 |
| **PC 端调试脚本** | `kit/1-体检.ps1` 至 `kit/9-收集日志.ps1`，基于 ADB 完成环境检查、分阶段验证、模式部署、远程命令执行与故障日志拉取。 |
| **日志与诊断归档** | 客户端「导出」与 `9-收集日志.ps1` 均可采集系统属性、进程状态、模块输出、`dmesg`、`logcat`、`pstore` 及关键文件校验值，统一归档为 `noh_log_*.tgz`。 |
| **源码与技术文档** | 包含各阶段 C 源码（`kit/probe/`）、LKM 源码（`kit/ksu/src/`）、客户端工程（`kit/app/`）、符号与逆向脚本（`tools/`），以及架构说明 [`docs/DESIGN.md`](docs/DESIGN.md) 和目标内核参数 [`docs/TARGET.md`](docs/TARGET.md)。 |

---

## 使用说明

### 一、Android 客户端（推荐）

1. 从 [Releases](../../releases) 或仓库 [`kit/KirinSU.apk`](kit/KirinSU.apk) 获取安装包，通过手机本地安装或执行 `adb install -r KirinSU.apk` 部署。
2. 启动应用并保持屏幕常亮、应用处于前台。主页会自动校验当前机型、EMUI 系统版本与内核版本，如与目标基线不一致将弹出警告。
3. 保持默认的 **KernelSU 模式**，点击 **「一键激活 KernelSU 模式」**，等待约 15–45 秒完成初始化（主页实时展示 5 步提权进度）。
   - 开机满 60 秒后执行（主页顶部胶囊显示就绪）可进一步提升命中稳定性。
   - 若因时序未命中触发内核崩溃，设备将在约 40–60 秒内自动重启恢复；开机后重新打开应用再次执行即可。
   - 单次开机周期内仅需激活一次；若出现干净未命中（`MISMATCH` / `stage5 FAIL`），客户端会自动重试（最多 3 次）；若提示 `POISON_SAME_BOOT`，请手动重启设备后再试。
4. 激活完成后，可在 **「模块」** 页直接开关 `/data/adb/modules` 中的模块或使用 Root 工具箱，在 **「终端」** 页执行快捷诊断命令与导出日志，或直接打开 KernelSU 管理器。
5. **运行期进程保持**：生效期间请勿强行停止（Force Stop）本应用或终止后台常驻进程（`stage5`），否则内核引用失效将直接触发系统重启。
6. **模块生效与模式切换**：安装、更新或开关 KernelSU 模块（如 Zygisk Next、LSPosed、Device Faker）后，点击应用内 **「软重启」** 即可重新拉起用户态环境并加载模块，无需重跑提权流程；如需切换工作模式或还原系统状态，请执行完整重启。
7. **应用版本更新**：更新 `KirinSU.apk` 前请先重启手机使其回到未激活状态；在已激活状态下覆盖安装会终止应用进程并导致系统重启。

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

- **客户端导出**：进入「终端」页点击「导出」并选择存储路径。已激活状态下导出完整 `.tgz` 归档，未激活状态下导出纯文本界面日志。
- **终端手动采集**（已激活状态）：执行 `/data/adb/su -c 'sh /data/local/tmp/noh_softreboot_log.sh'`，归档文件生成于 `/sdcard/Download/noh_log_*.tgz`。
- **PC 端采集**：运行 `kit/9-收集日志.ps1`，归档文件将保存至 `kit/报告/noh_log_*.tgz`，可直接用于问题排查。

---

## 目录结构

```text
NOH-AN01-TempRoot/
├─ README.md / README_CN.md / CHANGELOG.md / DISCLAIMER.md / CREDITS.md / LICENSE
├─ kit/                          # 发布包主体目录
│  ├─ 1-体检.ps1 … 9-收集日志.ps1
│  ├─ 说明.md                    # 详细使用手册与故障排查索引
│  ├─ KirinSU.apk                # KirinSU Android 客户端预编译包（v4.3.0, versionCode 19）
│  ├─ app/                       # 客户端源码、清单文件、资源及构建脚本
│  ├─ ksu/                       # KernelSU 运行期资产、激活脚本与 LKM 源码（src/）
│  ├─ probe/                     # 核心程序与分阶段验证工具源码及二进制文件
│  └─ dev/                       # 目标内核偏移头文件、配置参数与符号表
├─ docs/
│  ├─ DESIGN.md                  # 架构设计与实现细节
│  ├─ TARGET.md                  # NOH-AN00 / NOH-AN01 4.14.116 符号偏移、结构体布局与内存映射
│  ├─ BUILDING.md                # 客户端、LKM、核心程序及发布包构建指南
│  ├─ 5.10-方案对比评估.md       # 与 Linux 5.10 同类方案的技术对比与取舍评估
│  ├─ noh_an01_4.14.116_target.conf
│  └─ images/icon.png            # KirinSU 客户端图标参考图（保留旧版 logo.svg）
├─ tools/                        # 仓库校验、打包及二进制分析辅助脚本
│  ├─ config.txt / kgen_noh/     # 目标设备内核配置与生成的构建头文件
│  └─ icon/                      # 客户端多分辨率图标生成脚本
└─ .github/                      # CI 发布工作流与仓库模板
```

---

## 源码构建

完整环境要求与编译流程见 [`docs/BUILDING.md`](docs/BUILDING.md)，核心组件构建命令如下：

- **Android 客户端**：在 `kit/app` 目录下执行 `bash build.sh`（依赖 JDK、Android Build-Tools 与对应平台 `android.jar`；脚本将自动内嵌 `../probe/stage5` 与 `../ksu/*` 资产并使用测试签名打包，默认口令 `android`）。
- **核心二进制（`stage5`）**：在 `kit/probe/` 目录下执行 `zig cc -target aarch64-linux-musl -static -Os -pthread -o stage5 stage5.c`。
- **KernelSU 内核模块**：执行 `kit/ksu/src/build_ksu.sh`（需准备 Linux 4.14.116 内核源码树、`tools/kgen_noh` 配置头文件、`zig` 与 `openssl`，详见 [`kit/ksu/src/README.md`](kit/ksu/src/README.md)）。

---

## 注意事项与已知限制

- **生命周期与单次执行约束**：所有修改随系统重启失效，`kernelsu_noh.ko` 需在每次冷启动后重新加载；同一启动周期内仅允许执行一次提权流程。
- **并发竞态稳定性**：受系统负载影响偶发触发阶段竞态失手并自动重启（约 40–60 秒恢复）；若在写入阶段前提前检出未命中（`MISMATCH` / `stage5 FAIL`），进程将安全退出而不会引发内核崩溃，客户端会自动重新尝试（每次激活最多 3 次）。
- **同一开机周期防重试保护**：若某次尝试后 `ashmem_misc.fops` 状态不确定（`POISON_SAME_BOOT` / `hijack state unconfirmed`），`stage5` 会记录当前 `boot_id` 并拒绝同一开机周期内再次运行（退出码 12），客户端会提示先重启手机，重启后标记自动失效。
- **常驻进程依赖**：激活成功后，`stage5` 与后台守护进程需持续驻留内存以维持内核态引用，请勿手动 `kill` 相关进程或清理客户端后台；如需切换工作模式，请通过完整重启实现。
- **模块运行时兼容性**：在华为方舟（Maple）`system_server` 环境下首次启用 LSPosed 时，脚本会写入 `persist.mygote.ss.disable=1`，需执行一次完整重启后生效；执行「软重启」会重建用户态环境并关闭当前应用界面，但内核态权限保持有效，重新打开客户端即可自动识别状态。
- **KernelSU Manager 版本说明**：随包分发的管理器为 v3.1.0（32302 兼容构建），与当前模块的 UAPI v6 接口匹配，可正常使用超级用户与模块管理页面。更高版本依赖 UAPI v7，但 **KernelSU 上游自 v3.2.0 之后已停止支持 Android 11 及以下设备**，本机为 Android 10，故 UAPI v7 升级与新版管理器适配**已标记停用、不再考虑**（`kit/ksu/src/patch_kernelsu_manager.py` 仅作历史留档）。
- **模块 WebUI 渲染要求**：Device Faker 等模块的 WebUI 依赖较新的系统 WebView 组件（如 `com.huawei.webview 12.1.2.326`）；若设备仍停留在出厂自带的 Chromium 78（`10.0.0.311`），页面将出现白屏。
- **持久化目录变更**：启用 KernelSU 模式会将 `/data/adb`、`/data/adb/ksu`、`/data/adb/su` 的权限分别设置为 `0711`、`0700`、`0755`。上述变更保留在 `/data` 分区，不影响 Magisk 兼容模式运行。
- **SELinux 状态显示说明**：目标内核未启用 `CONFIG_SECURITY_SELINUX_DEVELOP`（`setenforce` 不可用且 `getenforce` 恒返回编译期常量 `Enforcing`）；客户端通过后台守护进程直接切换内核策略表与 AVC 缓存状态（切换至 `Enforcing` 时保留客户端与 Shell 控制通道），实际生效模式以客户端显示或 `/data/local/tmp/.noh_selinux_state` 为准。

更多故障现象与日志检索方法请参阅 [`kit/说明.md`](kit/说明.md)。

---

## 构建产物与校验

GitHub Releases 提供预打包工具集 `NOH-AN01-Kit-<tag>.zip`、`NOH-AN01-Kit-<tag>.tar.gz`、独立安装包 `KirinSU-<tag>.apk` 以及校验清单 `SHA256SUMS.txt`（可通过 `sha256sum -c SHA256SUMS.txt` 校验完整性）。

推送版本标签后由 [`.github/workflows/release.yml`](.github/workflows/release.yml) 自动完成构建发布；本地可通过以下命令生成一致的归档包：

```bash
python3 tools/make_release_zip.py --tag v4.3.0 --out dist
```

`v4.3.0` 核心构建产物 SHA-256 校验值：

```text
KirinSU.apk               bdb8e10bf088d4fd8aa58030d5da44c807295589d95197e4b12fec6f8d5bb2d6  (11,886,704 B)
probe/stage5              9f88e2c211258a29096a95ff45d780ae850f4d06676fe5cb89723723b17b8dab
ksu/kernelsu_noh.ko       dea7ccb36696cf3e7e42def830779b196d550ca755e77c12d9e7ac4c1e1edff6
ksu/noh_ksu_modules.sh    587f2bed35485fdb4fa3401d1738a8fdeac9cad6d3c331b02ede68de976261b2
ksu/noh_softreboot_log.sh 3717a75f0cce5cd3188ddc7fd3074f7129bbd79dcb31f3a3872093a9ca33b958
ksu/KernelSU_manager.apk  d17e753d06a0f2db4b6950c50ffa5f59c125ab2e57cf1feb9febb6fe861dc828  (7,911,818 B, v3.1.0 32302)
```

---

## 作者与致谢

- **作者**：`CoolApk@HuyaObserver`（[GitHub 仓库](https://github.com/RyanLeeZH-CN/NOH-AN01-TEMPROOT)）
- **CVE-2026-43499 / GhostLock** 公开漏洞研究（Linux 5.10 参考实现）
- **CDY-GhostLock-KernelSU**（Kirin 平台 Linux 4.14.116 机型 CDY-TN00 移植方案）
- **NOH-AN00-temp-root-magisk**（NOH 系列机型工程化与挂载方案参考）
- **KernelSU**（GPL-3.0）

详细来源说明与第三方组件声明见 [`CREDITS.md`](CREDITS.md)。本仓库仅包含本项目实现代码与可再分发构建产物，未收录上述参考项目的原始仓库文件。

## 许可证

本项目原创代码与文档采用 **MIT License** 授权（详见 [`LICENSE`](LICENSE)）；随包分发的第三方组件遵循其各自开源许可证（详见 [`CREDITS.md`](CREDITS.md)）。使用前请务必阅读 [`DISCLAIMER.md`](DISCLAIMER.md)。
