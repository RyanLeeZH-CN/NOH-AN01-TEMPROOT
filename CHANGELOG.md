# 版本变更记录（Changelog）

本文档记录对外发布版本的主要变更，版本号与 `NOH-Root.apk` 的 `versionName` 及 Git 标签保持一致。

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
