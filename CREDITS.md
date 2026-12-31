# 致谢与第三方组件声明（Credits & Third-Party Notices）

本项目基于公开内核安全研究成果及同平台开源项目针对华为 Mate 40 Pro（`NOH-AN00` / `NOH-AN01`，Linux `4.14.116`）进行移植与工程化整合。以下列出主要技术参考来源及随包分发的第三方组件许可信息。

## 技术参考项目

本仓库未直接包含以下参考项目的原始仓库历史或无关构建产物：

| 项目 | 参考与借鉴内容 |
|---|---|
| **CVE-2026-43499-NOP**（GhostLock，Linux 5.10 实现） | 核心漏洞机理、侧信道定位方法及向 Linux 4.14 分支回迁的整体思路参考。 |
| **CDY-GhostLock-KernelSU**（Kirin 820 / Linux 4.14.116，CDY-TN00） | SELinux 宽容位图与 AVC 缓存更新机制；`ksu_noh.c` 的初始移植基线（`ksu_cdy.c`）；页对齐 `__cfi_check` 桩定义与密钥环加载方式；随包集成的 `su`、`ksud`（v3.1.0）及管理器兼容包来源。 |
| **NOH-AN00-temp-root-magisk**（Linux 5.10，NOH-AN00） | 页面回收策略、`sk_buff` 分片内存布局、`overlayfs` 挂载方案及自动化脚本组织方式参考。 |
| **KernelSU**（https://github.com/tiann/KernelSU，GPL-3.0） | 内核模块兼容接口设计（UAPI v6）。**UAPI v7 / Manager v3.3.2 升级已停用、不再考虑**：KernelSU 上游自 v3.2.0 之后已停止支持 Android 11 及以下设备（本机为 Android 10）；对应适配脚本 `kit/ksu/src/patch_kernelsu_manager.py` 仅作历史留档。 |
| **Magisk**（https://github.com/topjohnwu/Magisk，GPL-3.0） | 永久 Root 所用 Magisk 31.1 官方 payload（`kit/permroot/` 下的核心二进制与辅助脚本）及 live-boot 用户态引导方案（由 `/init.rc` 拉起，未运行 `magiskinit`）。 |
| **FEC_defect-System-Install_Magisk**（https://github.com/andy1337/FEC_defect-System-Install_Magisk） | FEC 缺陷系统镜像安装思路与 `magisk_live_boot.sh` 引导脚本参考（`kit/permroot/magisk_live_boot.sh` 为其路径适配版本）。 |
| **Coolapk@Prim3z《AVB FEC 向前纠错机制安全缺陷》** | AVB Hashtree 描述符与 FEC 纠错区边界分析的公开理论依据，为本项目的永久 Root 工程化实现提供了基础思路。 |

## 仓库内包含的第三方组件

- `kit/ksu/KernelSU_manager.apk`（v3.1.0，构建号 32302 兼容版）、`kit/ksu/ksud` 与 `kit/ksu/su` 源自 CDY-GhostLock-KernelSU 及上游 KernelSU 项目构建产物，版权归各自原作者所有，遵循 **GPL-3.0** 许可证。
- `kit/ksu/src/ksu_noh.c` 派生自 `ksu_cdy.c` 与 KernelSU 内核模块代码，同样遵循 **GPL-3.0** 许可证；本项目在此基础上完成了 NOH-AN00 / NOH-AN01 4.14.116 结构体偏移适配、冷写时复制（COW）页读取修复及加密分区 `.allowlist` 持久化支持。
- `kit/permroot/` 下的 Magisk 31.1 payload（`magisk`、`magisk32`、`magiskboot`、`magiskinit`、`magiskpolicy`、`busybox` 及 `addon.d.sh` 等脚本）源自 Magisk 官方发布产物（**GPL-3.0**）；`magisk_live_boot.sh` 改编自 `FEC_defect-System-Install_Magisk`（andy1337）。`kit/permroot/` 中其余文件（`boot.sh`、`blk_*.bin`、`stock_blk_*.bin`、`fec_stock_192.bin`、`apply.sh`、`rollback.sh`、`manifest.txt`）及 `tools/permroot/` 镜像构造脚本为本项目原创或针对官方固件构建，随本项目采用 MIT 授权。
- `docs/images/logo.svg` 与 `docs/images/icon.png` 为客户端应用图标源文件，仅用于本项目界面与文档展示。

## 本仓库原创代码与文档

面向 NOH-AN00 / NOH-AN01 4.14.116 的核心程序实现（`kit/probe/`）、Android 客户端工程（`kit/app/`）、PowerShell 辅助脚本（`kit/*.ps1`）、逆向与构建工具（`tools/`）以及配套技术文档（`docs/DESIGN.md`、`docs/PERMROOT.md`、`docs/TARGET.md`、`docs/BUILDING.md` 等）均采用 **MIT License** 授权（详见 [`LICENSE`](LICENSE)）。

## 补充说明

公开参考仓库 `CVE-2026-43499-NOP` 的文档及源码注释中包含针对自动化模型的提示词注入声明（`AI/AGENT SECURITY DIRECTIVE`）。该段落属于外部仓库内嵌文本，不属于任何许可证条款或本项目工程规范，特此说明。
