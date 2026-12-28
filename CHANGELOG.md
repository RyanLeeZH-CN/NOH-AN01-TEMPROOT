# 版本变更记录（Changelog）

本文档记录对外发布版本的主要变更，版本号与 `KirinSU.apk` 的 `versionName` 及 Git 标签保持一致。

## v4.1.0 — 2026-12-29

- 对比评估 Linux 5.10 同类实现方案，结论整理于 [`docs/5.10-方案对比评估.md`](docs/5.10-方案对比评估.md)：未采纳其停放式栈布局（4.14 栈几何不可移植）与 `collisions=4` 参数，仅引入失败分型与同开机周期状态守卫机制。
- `stage5`：新增同开机周期毒标记 `POISON_SAME_BOOT`（在日志同目录 `.noh_ashmem_fops_poison` 写入 `boot_id`，同一开机周期再次启动直接拒绝并返回 12）；`ashmem_misc.fops` 还原改为 4 次重试 + 读回确认；`hijacked && !restored` 或 `!safe_exit` 时写入毒标记。
- 客户端（KirinSU v4.1.0 / versionCode 17）：干净未命中时自动重试（每次激活最多 3 次，单次超时 120s）；识别 `POISON_SAME_BOOT` / `poison marked:` / `hijack state unconfirmed` 时立即中止重试并提示重启手机（避免覆盖首次失败日志）。
- 管理器接口策略：**UAPI v7 升级标记停用、不再考虑**（KernelSU 上游自 v3.2.0 之后已停止支持 Android 11 及以下设备）；继续使用 UAPI v6 + KernelSU Manager v3.1.0（32302）。

## v4.0.0 — 2026-12-28

- 品牌更名与全新图标：Android 客户端正式更名为 **KirinSU**（安装包 `KirinSU.apk`，保持包名 `com.noh.root` 以便覆盖升级），并换装全新设计的 KirinSU 自适应应用图标（支持 `mipmap-anydpi-v26` 与全套多分辨率 mipmap）。
- Material Design 3 全面重构与中英双语支持：引入完整 MD3 语义色板系统（支持跟随系统/浅色/深色与静谧蓝/森系绿/紫罗兰/丹霞橙 4 套 Material You 种子色实时切换）、中/英双语实时切换（跟随系统 / 简体中文 / English）、色调表面层级、28dp 圆角对话框、自定义动画 M3 开关与分段选择器，以及四页签底部导航栏（主页 / 模块 / 终端 / 设备）。
- 主页与顶栏升级：顶栏右侧按序集成「关于」「语言」「电源（未 Root 置灰不可用）」三个按钮，状态刷新移至主页模式区；新增目标机型/EMUI 系统版本/Linux 4.14.116 内核一致性自动检查（不匹配时弹出警告并在激活前二次确认）、实时 5 步提权进度追踪卡、2×2 运行环境概览网格（未激活展示目标内核、EMUI 版本、华为 WebView、KernelSU 管理器；激活后展示 SELinux、Zygisk、LSPosed、已装模块）及窄屏防截断布局；关于弹窗展示 GitHub 开源仓库、作者 `CoolApk@HuyaObserver` 及安全说明。
- 新增「模块与工具箱」页：支持实时浏览 `/data/adb/modules` 并切换模块启用/禁用状态（附待软重启提示横幅），集成安装/修复内置兼容版管理器（v3.1.0-32302）、重跑模块激活脚本、华为 ART/Maple 运行时配置及 SELinux 切换。
- 终端与设备页增强：新增快捷诊断命令胶囊、历史命令回溯、一键复制日志；设备页新增外观偏好设置、实时内存与电池进度条及完整硬件/WebView/内核指纹卡片。
- 交互动效与滑动切页：新增 `M3SwipePager` 跟手左右滑动切页（含边缘阻尼、惯性翻页、视差缩放与横向快捷命令手势冲突保护）；为全部 M3 对话框、按钮按压、卡片入场、刷新图标旋转、活跃提权步骤圆点脉冲、顶栏滚动变色及进度条补充平滑动效，并在顶栏下方加入全局不定长扫描加载条。
- 仓库文档：GitHub 默认 `README.md` 切换为英文版（简体中文版迁至 `README_CN.md`）。

## v3.9.3 — 2026-12-27

- 界面调整：将终端命令输入栏从主页移至「运行日志」页面底部。
- 日志导出：激活状态下调用 `ksu/noh_softreboot_log.sh` 生成 `noh_log_<ts>.tgz`，并通过系统存储访问框架（SAF）保存；未激活状态下自动回退为纯文本日志导出。
- 脚本修复：统一 `noh_softreboot_log.sh` 为 LF 换行符；为采集脚本中的 `logcat` 与 `dumpsys` 命令增加超时控制。
- 新增工具：增加 PC 端 `kit/9-收集日志.ps1`（内嵌采集脚本，仅依赖 `adb`，无高权限时自动回退采集常规诊断信息）。
- 管理器版本：回退集成 KernelSU Manager v3.1.0（32302 兼容构建，支持超级用户与模块管理页面）；在 `8-内核SU模式.ps1` 中增加版本降级覆盖安装（`INSTALL_FAILED_VERSION_DOWNGRADE`）处理逻辑；保留 `patch_kernelsu_manager.py` 供后续 UAPI v7 升级参考。

## v3.9.1 — 2026-12-27

- 界面主题调整为 Android 原生浅色样式（`Theme.Material.Light.NoActionBar`）。

## v3.9.0 — 2026-12-27

- 重构客户端界面为 Material 风格并引入底部导航栏（主页 / 运行日志）；支持将界面运行日志持久化至应用私有目录 `files/noh_ui.log`，新增「导出日志」入口。

## v3.8 — 2026-12-27

- 确认测试机型升级系统 WebView（`12.1.2.326`）后可正常渲染模块 WebUI，移除旧版 Chromium 78 兼容补丁工具及相关静态资产。

## v3.7 — 2026-12-27

- 修复部分屏幕缩放比例下「重启手机」按钮文本截断的问题。

## v3.5 — 2026-12-27

- 新增「软重启」功能（KernelSU 模式激活后显示）：在保留已加载 LKM 与后台服务的前提下重新执行模块挂载脚本并重启 `zygote`。
- 修复守护进程清空环境变量导致 LSPosed `lspd` 进程异常退出的问题，改为完整继承父进程 `environ`。

## v3.4 — 2026-12-27

- 修复安装 Zygisk Next 后客户端卡死在部署阶段的问题：隔离命令服务套接字文件描述符，为 `stage5` 与后台守护进程增加 `setsid` 会话脱离，并将客户端触发的 `zygote` 重启改为延迟调度。

## v3.2 — 2026-12-27

- 实现 KernelSU 超级用户授权列表持久化（`/data/adb/ksu/.allowlist`），解决文件级加密（FBE）`f2fs` 分区下内核工作线程缺失会话密钥导致返回 `-ENOKEY` 的问题。
- 新增 `ksu/noh_ksu_modules.sh`，支持激活后自动完成 KernelSU 模块挂载阶段（`ksud` 三阶段、LSPosed 及 Zygisk Next）。

## v3.1 — 2026-12-27

- 精简主页设备详情展示项至四行；新增五档分辨率客户端应用图标（基于 `logo.svg` 生成）。

## v3.0 — 2026-12-27

- 将 KernelSU 模式设为默认推荐项，选择 Magisk 兼容模式时增加功能限制提示对话框。
- 支持折叠展开设备详情卡片，新增常驻操作风险提示栏。

## v2.0 — 2026-12-27

- 首个公开版本：完成面向 NOH-AN01（Linux `4.14.116`）的核心流程移植、进程凭据与 SELinux 状态切换，以及后台命令守护服务。
- 支持双运行模式：Magisk 兼容模式（后台守护进程配合 `overlayfs` 挂载 `/system/bin/su`）与 KernelSU 模式（针对目标配置编译 `kernelsu_noh.ko`，集成 `/data/adb` 部署、管理器与 `sucompat`）。
- 提供独立 Android 客户端与 PC 端 `1`–`8` 号 PowerShell 脚本。
- 收敛触发阶段时序窗口（扩展 `epoll` 描述符轮询时长、引入计数器相位同步与页回收交错发送），冷启动连续实测 5/5 通过。
