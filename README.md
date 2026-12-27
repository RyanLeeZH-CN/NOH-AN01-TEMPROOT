# NOH-AN01-TempRoot

**华为 NOH-AN01（Mate 40 Pro / Kirin 9000 / EMUI 11 / Android 10 / Linux 4.14.116）临时 root 工具包**

> 基于 CVE-2026-43499（GhostLock）的内核提权移植 + 临时 root 安卓 App + KernelSU LKM + 一键 PowerShell 脚本。
> **重启失效、不刷机、不改 verified boot**；仅在测试设备上验证通过。

![Platform](https://img.shields.io/badge/platform-Android%2010%20(EMUI%2011)-blue)
![Device](https://img.shields.io/badge/device-HUAWEI%20NOH--AN01-cf0a2c)
![Kernel](https://img.shields.io/badge/kernel-4.14.116-orange)
![App](https://img.shields.io/badge/app-v3.9.3-success)
![License](https://img.shields.io/badge/license-MIT-lightgrey)

> [!WARNING]
> **仅用于安全研究 / 自有授权设备。** 本工具利用内核漏洞，触发阶段存在竞态，**可能导致内核崩溃、设备自动重启或数据丢失**。请先阅读 [`DISCLAIMER.md`](DISCLAIMER.md)。仅在华为 NOH-AN01（EMUI 11.0.0.192 / Android 10 / 内核 4.14.116 `#1 SMP PREEMPT Mon Nov 8 21:19:59 CST 2021`）上测试通过；其他机型/版本请勿直接使用。

---

## ✨ 功能特性

| 功能 | 说明 |
|---|---|
| **App 一键 Root（推荐）** | `NOH-Root.apk` v3.9.3（Android 10，无需电脑）：Material 浅色 UI、底部导航（主页/运行日志）、双模式卡片、设备详情、命令框、重启/软重启按钮、一键导出诊断日志 |
| **KernelSU 模式** | 利用链 → 加载 `kernelsu_noh.ko`（真源码编译，处理 CFI / MODVERSIONS / MODULE_SIG_FORCE）→ sucompat + KernelSU 管理器 v3.1.0 → 名单持久化 `.allowlist`（跨重启保留）→ 模块自动激活（ksud 三阶段 / LSPosed / Zygisk Next）→ **软重启**（保留 LKM/payload，新模块立刻生效） |
| **Magisk 模式** | root daemon（Unix socket）+ overlayfs 全局 `/system/bin/su`（Magisk 式）+ `/data/adb/magisk|modules` 布局；App 选此模式会弹缺陷警告 |
| **PC 一键脚本** | `kit/1-体检.ps1` … `kit/9-收集日志.ps1`：只读体检、KASLR 泄漏、`stage5` 利用链、KernelSU 模式、root 命令、日志采集（只需 adb） |
| **诊断 / 日志** | App「导出日志」+ `9-收集日志.ps1`：采集 boot_id / props / ps / `.ksumod.out` / lspd / zygisk / dmesg / logcat / pstore / hashes 等打包为 `noh_log_*.tgz` |
| **完整源码与构建记录** | `kit/probe/*.c`（提取链）、`kit/ksu/src/*`（KernelSU LKM）、`kit/app/`（App）、`tools/`（逆向脚本）、[`docs/HANDOFF.md`](docs/HANDOFF.md)（§0.1–§0.27 全量开发日志/偏移/证据） |

---

## 📸 截图

<details>
<summary>点击展开查看全部截图</summary>

| 主页（v3.9.3） | 运行日志 / 命令栏（v3.9.3） |
|---|---|
| ![主页](docs/images/app-home.png) | ![运行日志](docs/images/app-log.png) |

| Magisk 模式警告弹窗 | KernelSU 管理器 | Device Faker WebUI |
|---|---|---|
| ![Magisk 警告](docs/images/app-magisk-warning.png) | ![KernelSU 管理器](docs/images/ksu-manager.png) | ![Device Faker](docs/images/devicefaker-webui.png) |

| 导出日志（v3.9.3） | 软重启按钮 |
|---|---|
| ![导出日志](docs/images/app-export.png) | ![软重启](docs/images/soft-reboot.png) |

</details>

---

## 🚀 快速开始

### 方式 A：安卓 App（推荐，无需电脑）

1. 从 [Releases](../../releases) 下载 `NOH-Root.apk`（或使用仓库内 [`kit/NOH-Root.apk`](kit/NOH-Root.apk)），用 `adb install -r NOH-Root.apk` 或手机直接安装（允许未知来源）。
2. 打开 App，保持**亮屏/前台**；顶部「详情」可展开设备信息（机型/系统/版本/内核）。
3. 选择模式（默认推荐 **KernelSU 模式**）→ 点 **「一键启动 KernelSU 模式」** → 等待约 15–45 秒。
   - 利用链触发阶段有概率竞态失败并自动重启（内核 panic，约 40–60 秒自动恢复）；重启后重新打开 App 再点启动即可（会记住所选模式）。
   - 同一开机只需成功一次；同一 boot 连续 2–3 次干净未命中建议直接重启再试。
4. 成功后显示「已 Root · KernelSU 模式 ✓」，可在「运行日志」页底部命令框执行 root 命令（如 `id`），或点「打开 KernelSU 管理器」。
5. **不要强杀 / force-stop App 或 `stage5` 进程**：它们持有 payload 页与 SELinux `permissive_map` 指针，被杀可能导致内核崩溃重启。
6. 已 Root 后新装 KernelSU 模块（如 Zygisk Next / LSPosed / Device Faker）：点「软重启」让模块生效（不丢 root）；切换模式或彻底恢复请点「重启手机」或手动重启。

### 方式 B：电脑 + PowerShell 一键脚本

脚本位于 [`kit/`](kit/)，UTF-8 BOM，适用于 Windows PowerShell 5.1 + adb。

| 脚本 | 用途 |
|---|---|
| `1-体检.ps1` | 设备/内核/配置只读体检 |
| `2-扫描内核地址.ps1` / `3-阶段2-泄漏内核地址.ps1` | 内核地址扫描 / KernelSnitch 只读泄漏 |
| `4-阶段3-4-任意写验证.ps1` | 阶段 3/4 任意写验证 |
| `5-阶段1-定位内核基址.ps1` | tracefs 泄漏 KASLR slide（主机版） |
| `6-阶段6-临时root.ps1` + `7-运行root命令.ps1` | **Magisk 模式**一键 root + root 命令服务 |
| `8-内核SU模式.ps1` | **KernelSU 模式**一键 root（利用链 → 加载模块 → 部署 `/data/adb` → 安装管理器 → 模块激活/zygote 重启 → 自检） |
| `9-收集日志.ps1` | 一键日志采集：自动尝试 `/data/adb/su -c` → `nohsu` → `/system/bin/su -c`，打包 `报告/noh_log_<时间>.tgz` 并 pull 到本机；root 全失效时降级采集可读信息 |

> 脚本运行前确保已连接 adb（`adb devices` 可见设备），设备已开机完成（`sys.boot_completed=1`，建议开机 ≥60 秒后运行）。

### 方式 C：只采集日志排障

- 手机端（已 root）：运行 `/data/adb/su -c 'sh /data/local/tmp/noh_softreboot_log.sh'`，从 `/sdcard/Download/` 取 `noh_log_*.tgz`。
- App 内：「运行日志」→「导出日志」→ 选择保存位置（root 时为完整 tgz，无 root 时自动降级 txt）。
- 电脑端：双击 `kit/9-收集日志.ps1`，把生成的 `报告/noh_log_*.tgz` 附到 Issue。

---

## 📁 仓库结构

```text
NOH-AN01-TempRoot/
├─ README.md / CHANGELOG.md / DISCLAIMER.md / CREDITS.md / LICENSE
├─ kit/                          # 可直接使用的工具包（Release 打包来源）
│  ├─ 1-体检.ps1 … 9-收集日志.ps1
│  ├─ 说明.md                    # 中文详细使用说明（含 §0.21–§0.27 排障/日志定位表）
│  ├─ NOH-Root.apk               # v3.9.3（versionCode 15）
│  ├─ app/                       # App 源码（MainActivity.java / Manifest / build.sh / res 图标与主题 / keystore）
│  ├─ ksu/                       # KernelSU 资产与脚本 + src/（ksu_noh.c / extra.inc / build_ksu.sh）
│  ├─ probe/                     # 利用链与阶段工具 C 源码 + 可执行文件（stage5 等 + ks/ 头文件）
│  ├─ dev/                       # target_pack.h / target.conf / kallsyms 符号表
│  └─ 报告/                      # 真机验证文本报告（截图与大 dump 不随仓库分发）
├─ docs/
│  ├─ HANDOFF.md                 # 完整开发日志 §0.1–§0.27（根因/偏移/真机验证/产物哈希）
│  ├─ NOH-AN01-4.14.116-port-plan.md
│  ├─ noh_an01_4.14.116_target.conf
│  ├─ BUILDING.md                # 从源码构建 App / 模块 / 利用链
│  └─ images/                    # README 截图与 logo
├─ tools/                        # 逆向/分析辅助脚本（disas.py / emuhash.py / 滑窗检测 / patch_* 等）+ kgen_noh 头文件
└─ .github/                      # Release 工作流（tag v* 自动打包）与 Issue/PR 模板
```

---

## 🔧 原理简介

```text
CVE-2026-43499 (GhostLock) 4.14.116 移植
  KASLR slide 泄漏 (tracefs / PRFM 侧信道)
  → KernelSnitch mm_struct 泄漏
  → order-3 slab 页回收 / SKB 伪造
  → futex-PI remove_waiter UAF (悬空 waiter)
  → pselect6 栈位图伪造 waiter->lock/prio
  → sched_setattr 触发 rb_erase 任意写
  → 劫持 ashmem_misc.fops → configfs kRead/kWrite 内核任意读写
  → pid=0 技巧 + cred uid/gid=0/caps 满 + securebits 清零
  → SELinux: policydb.permissive_map 热换 fake ebitmap + 缓存 AVC patch
  → uid=0 root 命令服务（Unix socket）
  → KernelSU 模式: keyring 热换 builtin_trusted_keys + init_module(kernelsu_noh.ko)
                  + sucompat + .allowlist 持久化 + ksud 模块激活 + 软重启
```

精确符号偏移、结构体布局、每轮踩坑与真机证据见 [`docs/HANDOFF.md`](docs/HANDOFF.md) 与 `kit/dev/target_pack.h`、`docs/noh_an01_4.14.116_target.conf`。

---

## 🛠 从源码构建

见 [`docs/BUILDING.md`](docs/BUILDING.md)，简要：

- **App**：`cd kit/app && bash build.sh`（JDK + Android build-tools + `android.jar`；自动打包 `../probe/stage5`、`../ksu/*` 资产并签名，测试 keystore 口令 `android`）。
- **利用链**：`zig cc -target aarch64-linux-musl -static -Os -pthread -o stage5 stage5.c`（`kit/probe/`）。
- **KernelSU LKM**：`kit/ksu/src/build_ksu.sh`（需要 4.14.116 源码树 + `tools/kgen_noh` 配置头 + zig + openssl，详见脚本注释与 `kit/ksu/src/README.md`）。

---

## ⚠️ 已知限制 / FAQ

- **临时 root**：重启即失效；同一开机只能跑一条利用链。KernelSU LKM 每次开机都需重新加载（与参考机型 CDY 相同限制）。
- **触发竞态**：§0.19 优化后最终版实测 5/5 PASS，但仍可能偶发失败/自动重启；等待 40–60 秒自动恢复后重试即可。干净未命中（`MISMATCH`/`stage5 FAIL`）不会 panic。
- **不能杀持有者**：成功后不要 `kill` stage5 / root daemon、不要 force-stop App，否则会内核崩溃重启；切换模式用「重启手机」。
- **KernelSU 模块**：LSPosed/Maple 场景可能需要完整重启一次（`persist.mygote.ss.disable=1`）；软重启会结束并重开 App（root 仍保留，重开会自动识别已 Root）。
- **Device Faker WebUI**：系统 WebView 为 Chromium 78（10.0.0.311）时需 Chrome78 补丁；本版本假定 WebView 已升级（如 12.1.2.326），不再内置补丁（旧补丁流程见 HANDOFF §0.23–§0.25）。
- **设备状态**：`/data/adb` 权限会被 KernelSU 方案改为 `0711`、`/data/adb/ksu` `0700`、`/data/adb/su` `0755`（持久化在 /data，对 Magisk 方案无影响）。
- 更多排障见 `kit/说明.md` 末节日志定位表。

---

## 📦 发布与校验

- GitHub Releases 提供：`NOH-AN01-Kit-<tag>.zip`（可直接使用的工具包）、`NOH-AN01-Kit-<tag>.tar.gz`、`NOH-Root-<tag>.apk`、`SHA256SUMS.txt`。
- 本地校验：`sha256sum -c SHA256SUMS.txt`。
- 推送 tag 后由 [`.github/workflows/release.yml`](.github/workflows/release.yml) 自动打包并创建 Release；本地可用 `python3 tools/make_release_zip.py --tag v3.9.3 --out dist` 复现。

当前版本 `v3.9.3` 核心产物哈希：

```text
NOH-Root.apk           dfc776a511511f89676161f51ca2890bdbc1851a5d60dcaf05dc331c6af269e5  (11,507,069 B)
probe/stage5           149bb1106d491593055bbd72853290539fc925f81d526087c84b9b9293d4a232
ksu/kernelsu_noh.ko    dea7ccb36696cf3e7e42def830779b196d550ca755e77c12d9e7ac4c1e1edff6
ksu/noh_ksu_modules.sh 587f2bed35485fdb4fa3401d1738a8fdeac9cad6d3c331b02ede68de976261b2
ksu/noh_softreboot_log.sh 3717a75f0cce5cd3188ddc7fd3074f7129bbd79dcb31f3a3872093a9ca33b958
```

---

## 🙏 参考与致谢

- **CVE-2026-43499 / GhostLock** 公开研究（NOP 5.10 三代实现）
- **CDY-GhostLock-KernelSU**（同 4.14.116 麒麟机型 CDY-TN00）
- **NOH-AN00-temp-root-magisk**（5.10 NOH 完整落地记录）
- **KernelSU**（GPL-3.0）

详见 [`CREDITS.md`](CREDITS.md)。本仓库不包含第三方参考项目的源码/二进制，仅保留本项目代码与可再分发资产。

## 📄 License

本项目原创代码与文档采用 **MIT License**（见 [`LICENSE`](LICENSE)）；工具包内第三方组件遵循各自许可证（见 [`CREDITS.md`](CREDITS.md)）。
使用前请阅读 [`DISCLAIMER.md`](DISCLAIMER.md)。

---

<details>
<summary><b>English summary</b></summary>

**NOH-AN01-TempRoot** is a temporary (reboot-losing) root toolkit for the Huawei NOH-AN01 (Mate 40 Pro, Kirin 9000, Android 10, Linux 4.14.116, EMUI 11.0.0.192), based on a port of CVE-2026-43499 (GhostLock) plus a KernelSU-compatible LKM and an Android app.

- **NOH-Root.apk v3.9.3**: one-tap root (KernelSU mode recommended / Magisk-overlayfs mode), device details, command box, soft reboot, log export, Material UI with bottom navigation.
- **KernelSU LKM**: allowlist persistence across reboots (`.allowlist`), automatic module activation (ksud post-fs-data/services, LSPosed, Zygisk Next), soft reboot without losing root.
- **PC scripts** (`kit/*.ps1`): staging/leak/exploit/KernelSU one-click flows and a one-click log collector (`9-收集日志.ps1`).
- Temporary root only — reboot restores the device; no flashing; tested on a single owned test device only. Use at your own risk; see [`DISCLAIMER.md`](DISCLAIMER.md).

</details>
