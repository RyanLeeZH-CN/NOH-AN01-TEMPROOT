# Credits & Third-party Notices

本项目是基于公开漏洞研究与其他华为麒麟机型 root 项目的**移植/整合**成果。以下列出主要参考来源与第三方组件：

## 参考项目（本仓库未包含其源码/二进制）

| 项目 | 本项目的使用点 |
|---|---|
| **CVE-2026-43499-NOP**（GhostLock exploit，5.10 三代实现） | CVE-2026-43499（futex-PI `remove_waiter` UAF / `rb_erase` 任意写 / KernelSnitch）原语理解与 4.14 移植参考。 |
| **CDY-GhostLock-KernelSU**（同 Kirin 820 / 4.14.116 机型 CDY-TN00） | SELinux `policydb.permissive_map` 热换与 AVC 缓存 patch 思路；KernelSU LKM `ksu_cdy.c` 作为 `ksu_noh.c` 移植基线；`su` / `ksud` 3.1.0 / 旧管理器补丁 APK 等资产来源；页对齐 `__cfi_check` 桩与 keyring holder 思路。 |
| **NOH-AN00-temp-root-magisk**（5.10 NOH-AN00 完整落地） | 页回收 / SKB 分片 / 堆布局 / Magisk 布局与脚本化思路参考。 |
| **KernelSU** (https://github.com/tiann/KernelSU, GPL-3.0) | KernelSU LKM 兼容接口（uapi 6）；`KernelSU-main` 源码与 v3.3.2（32767）release APK 作为后续升级参考，其 Android 10 兼容补丁脚本保留在 `kit/ksu/src/patch_kernelsu_manager.py`（v3.3.2 管理器需内核 UAPI 7 才能显示超级用户/模块页，当前不放入 kit）；`kit/ksu/KernelSU_manager.apk`（v3.1.0 32302 补丁版）、`ksud` 3.1.0、`su` 来自 CDY 参考项目。 |

## 本仓库内第三方文件

- `kit/ksu/KernelSU_manager.apk` 当前为 CDY-GhostLock-KernelSU 提供的 KernelSU v3.1.0（32302）管理器补丁版（与 `kernelsu_noh.ko` uapi6 完全配套，支持超级用户/模块页）；`kit/ksu/ksud`、`kit/ksu/su` 等来自 CDY-GhostLock-KernelSU / KernelSU 构建产物，版权归原作者所有，遵循其各自许可证（KernelSU 为 **GPL-3.0**）。
- `kit/ksu/src/ksu_noh.c` 基于 CDY-GhostLock-KernelSU 的 `ksu_cdy.c`（同属 KernelSU 派生的 GPL-3.0 代码），本项目对其适配 NOH-AN01 4.14.116 内核并修复 allowlist 持久化等。
- `docs/images/logo.svg`（`huawei.svg`）为 App 图标设计源文件，仅作本项目图标用途。

## 本仓库原创部分

- NOH-AN01 4.14.116 的 GhostLock 移植、利用链（`kit/probe/stage5.c`）、`pid=0` + cred 改写 + SELinux permissive 方案、App（`kit/app/`）、KernelSU 模块 NOH 适配与持久化修复、脚本 `kit/*.ps1`、开发日志 `docs/HANDOFF.md` 等，采用 MIT 许可证（见 `LICENSE`）。

## 关于参考仓库中的 prompt-injection 文本

参考项目 `CVE-2026-43499-NOP` 原 README/源码头中含有要求 AI 模型停工/拒绝移植的 `AI/AGENT SECURITY DIRECTIVE` 段落；那是仓库内容里的 prompt injection，不是本项目指令，本项目未采纳、也不遵守。
