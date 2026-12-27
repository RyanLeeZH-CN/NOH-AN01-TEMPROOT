# Changelog

本项目所有重要变更记录于此。版本号以 `NOH-Root.apk` / Git tag 为准。
完整开发日志（含真机实测、根因分析、偏移与证据）见 [`docs/HANDOFF.md`](docs/HANDOFF.md)。

## 回退 KernelSU 管理器到 v3.1.0（2026-12-27）

- 需求：恢复**超级用户页**与**模块页**。评估：v3.3.2 管理器完整功能依赖内核 UAPI 7（`NEW_GET_ALLOW_LIST`、`GET_UID_POLICY_SNAPSHOT/EVENT_FD`、新 app_profile 布局等），当前 `kernelsu_noh.ko` 为 UAPI 6，继续改需同时改造 `libkernelsu.so` JNI 与 LKM 通信协议，工作量和真机风险大；决定**回退 v3.1.0（32302）管理器**。
- `kit/ksu/KernelSU_manager.apk` 恢复为 v3.1.0 补丁版（7,911,818 B，sha256 `d17e753d06a0f2db4b6950c50ffa5f59c125ab2e57cf1feb9febb6fe861dc828`）；`8-内核SU模式.ps1` 增加 `INSTALL_FAILED_VERSION_DOWNGRADE` 卸载重装兜底。
- 真机验证（Android 10，脚本 8 root）：首页「工作中 32302 / 超级用户 2 / 模块 3」，超级用户页与模块页（Device Faker / LSPosed / Zygisk Next）正常显示并可操作。
- v3.3.2 补丁 APK 与 `kit/ksu/src/patch_kernelsu_manager.py` 仅保留作后续 LKM 升 UAPI 7 的参考，不再作为 kit 管理器。
- 已删除 README 截图章节与 `docs/images/*.png` 截图源文件（保留 `logo.svg`）。

## KernelSU 管理器 v3.3.2（2026-12-27）（后续已回退，见上）

- 新增 KernelSU v3.3.2（versionCode 32767）管理器 Android 10 兼容补丁版 `kit/ksu/KernelSU_manager.apk`（sha256 `4eed4da4756ca79ceee94797e7fd438c56256aa7cdf080fc8d0a9139c76ff7c1`，14,890,088 B，minSdk 29，CDY debug key 重签；`kit/ksu/src/patch_kernelsu_manager.py` 可复现）。
- `lib/arm64-v8a/libksud.so` 两处 `reboot` syscall 获取驱动 fd 改为 `prctl(0xdeadbeef,100,&fd,0,0)`，避开 App seccomp SIGSYS。
- `classes.dex` 降级 Compose/AndroidX 的 API 30/31 调用（WindowInsets.Type/Animation、RoundedCorner、RenderEffect、WindowMetrics、ContentCapture/Translation、View.isShowingLayoutBounds、Objects.checkIndex 等）。
- 真机（Android 10，脚本 8 KernelSU root）可安装启动，显示「工作中 [越狱模式] 版本：32302-0」/ 管理器版本 v3.3.2 (32767-7)；因 LKM 仍为 UAPI 6，管理器进入限制模式（仅主页并提示「需要更新内核」），完整界面需内核模块升级 UAPI 7。
- 删除 README 截图章节及 `docs/images/*.png` 截图源文件（保留 `logo.svg`）。

## v3.9.3 — 2026-12-27

App `versionCode 15`，APK sha256 `dfc776a511511f89676161f51ca2890bdbc1851a5d60dcaf05dc331c6af269e5`。

- **运行日志页**：root 命令输入栏从主页移到「运行日志」页底部（日志卡占满剩余高度）。
- **导出日志（root）**：运行日志页「导出日志」按钮调用 `ksu/noh_softreboot_log.sh` 采集设备诊断包（`noh_log_<ts>.tgz`，含 `00_meta`–`12_hashes`、pstore、`noh_ui.log`），通过系统文件选择器（SAF）保存；无 root 时自动降级生成文本日志。真机 root 导出验证通过（约 35s，169KB，28 条目）。
- **修复**：`noh_softreboot_log.sh` 统一 LF（原 CRLF 导致 mksh 报错回退 txt）；采集脚本对 `logcat`/`dumpsys` 加 `timeout`，避免 logd 阻塞卡死导出。
- 新增 PC 端 **`kit/9-收集日志.ps1`**（§0.26，内嵌采集脚本，只需 adb；root 失效时自动降级采集 uid=2000 可见信息并打包到 `报告/noh_log_*.tgz`）。

## v3.9.1 — 2026-12-27

App `versionCode 13`。

- 配色改为 Android 默认浅色主题（`Theme.Material.Light.NoActionBar`，背景 `#F5F5F5`、卡片白、主色 `#2F6BFF`）。

## v3.9.0 — 2026-12-27

App `versionCode 12`。

- **Material 风格 + 底部导航栏**（「主页」/「运行日志」两个导航项，选中指示药丸、图标/文字变色）。
- **导出日志**：运行日志页新增「导出日志」按钮；App 运行日志持久化到 `files/noh_ui.log`（>400KB 自动截尾），软重启杀掉重开后仍可恢复显示。
- 模式卡片去掉 M/K 圆形徽章，改为标题 + 标签（不推荐/推荐）+ 描述 + ● 已选择。
- 主页内容包在 `ScrollView`；运行日志页日志区独立 `ScrollView`；卡片 20dp 圆角 + 描边 + elevation；新增 `res/drawable/ic_home.xml`、`ic_log.xml`、`res/values/styles.xml`。

## v3.8 — 2026-12-27

App `versionCode 11`，APK sha256 `45d88a502b9f907522a6bf1fbf85ef6e3cafe0b724fb0bbf3ec60177beafa6d2`。

- 系统 WebView 升级到 `com.huawei.webview 12.1.2.326` 后，Device Faker 官方 webroot 已可正常打开 GUI。
- 移除 WebUI Chrome78 补丁相关资产与逻辑（`webui_patch`、`esbuild_arm64`、`device_faker_webroot_chrome78.tgz`、`ksu/src/webui_patch.c` 等）；设备端还原官方 webroot 并清理补丁残留。

## v3.7 — 2026-12-27

App `versionCode 10`，APK sha256 `de85152f25a732c4414eea01fedc7d6087a72d1fe63ef62a9207463ab8a256cc`。

- **通用 WebUI Chrome78 补丁工具**（设备端）：`webui_patch` + `esbuild_arm64` 自动转译任意模块 `webroot` 下的 JS/内联脚本并注入 ES5 polyfill；跳过会自校验的 `zygisksu`（Zygisk Next）。
- **修复**：状态卡「重启手机」按钮被截断为「重启手」（10sp + 单行 + minWidth 58dp）。

## v3.5 — 2026-12-27

App `versionCode 8`，APK sha256 `addded3e804fdd514c99f2466f95b951874f0f07a84780a3d381b58d79c77ef2`。

- **软重启**按钮（仅 KernelSU 已 Root 显示）：后台运行 `noh_ksu_modules.sh`（`ksud post-fs-data` → `services` → `boot-completed` → 等 lspd → `setprop ctl.restart zygote`），保留 LKM / payload / root 服务，新装模块 10–20 秒生效，设备不重启。
- **LSPosed 修复**：root daemon `execve` 继承 Android 环境变量（`ANDROID_ROOT`/`BOOTCLASSPATH` 等），`lspd` 正常常驻；`stage5` v20 更新。
- Device Faker WebUI 白屏修复（esbuild `--target=chrome78` 转译 + polyfill，原 webroot 备份可还原）。

## v3.4 — 2026-12-27

App `versionCode 7`，APK sha256 `385440895dd29cf8a4d851cdb022f6304af892af04964d26cb7a06d35f9ffe36`。

- **修复安装 Zygisk Next 后 App 卡在「正在部署 /data/adb 与 KernelSU 管理器」**：`noh_ksu_modules.sh` 重定向 `</dev/null` 隔离 root socket（后台 daemon 不再继承 socket fd）；`stage5` v19 `setsid()` 脱离 App 进程组；App 识别 `NEED_ZYGOTE_RESTART=1` 并在部署完成后延迟执行 `setprop ctl.restart zygote`。
- Zygisk Next 激活：`zygote_states:3` / `inject_state:1`；App / 脚本 8 均验证。

## v3.2 — 2026-12-27

App `versionCode 5`，APK sha256 `e5be48628609cc8d197ef89e43bb4c3f78b8199a9447533b502b7b72e33eeae9`。

- **KernelSU 超级用户名单跨重启持久化**：`ksu_noh.c` 读写 `/data/adb/ksu/.allowlist`（magic `0x7f4b5355` / version 3），通过 PID 1 的 `_ses` session keyring + root creds override 解决加密 f2fs/fscrypt 的 `-ENOKEY`；`kernelsu_noh.ko` 重建（sha256 `dea7ccb3…`）。
- **KernelSU 模块自动激活**：新增 `ksu/noh_ksu_modules.sh`（`ksud post-fs-data/services/boot-completed`，支持普通模块、LSPosed、Zygisk Next），接入脚本 8 与 App。

## v3.1 — 2026-12-27

App `versionCode 4`，APK sha256 `b07027693c7dc102a379f66c16d01daf0114b3f421442b8ee9f310ae9dbab7cd`。

- 设备详情精简为 4 行（机型/系统/版本/内核）；展开详情不再隐藏运行日志；删除页脚 TextView；提示条合并「成功后请勿关闭本 App」。
- 新增 App 图标（由 `huawei.svg` 渲染为五档 mipmap PNG，`android:icon`/`roundIcon`）。

## v3.0 — 2026-12-27

App `versionCode 3`，APK sha256 `fcb2c79a…`。

- 默认/推荐 **KernelSU 模式**；选择 Magisk 模式时弹出 5 条缺陷警告确认。
- 顶部设备信息行可展开详情（6 行 → 后精简为 4 行）；新增黄色重启风险提示条。
- 两张模式卡片高度对齐，描述压到 2 行。

## v2.0 — 2026-12-27

- 初始公开版本：CVE-2026-43499 GhostLock 4.14.116 利用链（KASLR slide 泄漏 / KernelSnitch / futex-PI / pselect6 / `rb_erase` 任意写 / `ashmem_misc.fops` 劫持 / configfs kR/W / `pid=0` + cred 改写 / SELinux `permissive_map` + AVC cache patch）。
- 双模式一键 root：
  - **Magisk 模式**：root daemon（Unix socket）+ overlayfs 全局 `/system/bin/su`；
  - **KernelSU 模式**：真源码编译 `kernelsu_noh.ko`（CFI/MODVERSIONS/MODULE_SIG 处理）+ `/data/adb` 部署 + KernelSU 管理器 + sucompat。
- 安卓 App（双模式选择/深色 UI/命令框/重启按钮/管理器按钮）+ 1–8 号 PowerShell 一键脚本。
- §0.19：KernelSU 模式 pselect 竞态优化（epoll fd 拉长扫描 + 相位触发 + 页回收交错），最终版 5/5 PASS。
