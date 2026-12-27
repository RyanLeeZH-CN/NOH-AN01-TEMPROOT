# KernelSU LKM 说明（NOH-AN01 / 4.14.116）

本目录是 NOH-AN01 专用 KernelSU 兼容内核模块的源码与构建记录：

| 文件 | 说明 |
|---|---|
| `ksu_noh.c` | 模块主体（基于 CDY-TN00 的 `ksu_cdy.c` uapi6 移植，针对 NOH 内核配置重新编译） |
| `extra.inc` | `.modinfo` / `__this_module` / `__versions` 占位 + `.plt`/`.init.plt` 空段 + 页对齐 `__cfi_check` 桩（编译时与 `ksu_noh.c` 拼成单翻译单元） |
| `cfi_stub.S` | 最初的独立 CFI 桩（保留参考；实际用 `extra.inc` 内联汇编版本） |
| `ksu_test.c` | 设备侧验证工具（prctl 0xdeadbeef GET_VERSION/GET_FD + legacy ioctl） |
| `build_ksu.sh` | 本机实际构建命令（zig cc + openssl cms 签名 + 追加 module_signature） |

## 与 CDY 版的差异 / 修复

1. **针对 NOH 真机配置重新编译**：用 `Code_Opensource/kernel`（4.14.116 baltimore 源码）+ 真机 `/proc/config.gz`
   生成头文件（`_work/kgen_noh`），`task_struct=4224`、`cred.security=0x78`、`file.private_data=0x118`、
   `task.seccomp=0xa28/0xa30` 等偏移与真机逐项吻合（见本轮 static_assert 核对）。
2. **CFI**：模块必须导出页对齐的 `__cfi_check`（`extra.inc` 中 `.text.cfi` 段 align=4096 + `ret` 桩）。
3. **MODVERSIONS**：`__versions` 只放一条占位 `{0,"noh_ksu_dummy"}`，内核 `check_version()` 对未列出的符号
   仅打印一次警告并放行（实测 dmesg：`no symbol version for module_layout` 后正常加载）。
4. **SID 回退**：NOH 策略里 `u:r:su:s0` 存在（本 boot 1593）则用，否则回退 `u:r:shell:s0`（本 boot 1580）。
5. **sucompat 冷 COW 页修复**：4.14 arm64 的 fork 会清子页 PTE 的 AF 位，`sys_enter` tracepoint 里
   `__copy_from_user_inatomic()` 读 mksh 子进程堆上的路径会失败 → 之前 `su` 被 Magisk 客户端截走。
   新增 `ksu_user_page_kaddr()` 无锁页表遍历 + 线性映射回退（读：允许只读 COW 页；写：仅私有可写页），
   实测脚本/交互/第三方程序执行 `/system/bin/su` 均被正确重定向到 `/data/adb/su`（`su -v` → `3.1.0:KernelSU`）。
6. **加载方式（stage5 v18）**：`NOH_KSU=1` 时在 permissive 生效、seccomp 已清除后：
   `keyctl(JOIN_SESSION_KEYRING,"noh_ksu_ring")` → `add_key("asymmetric", cert_der)` →
   kread cred+0x58 拿会话密钥环 → kread 原 `builtin_trusted_keys`（`g_text+0x030e4880`）→ kwrite 替换 →
   `init_module()` 加载已签名模块 → 立即 kwrite 还原原指针。

## 签名密钥/证书

- `../ksu_noh_key.pem` / `../ksu_noh_cert.pem` / `../ksu_noh_cert.der`：本轮生成的自签 RSA-2048 证书（SHA256，10 年有效）。
- 模块签名：`openssl cms -sign -binary -noattr -nosmimecap -nocerts -md sha512 -signer cert -inkey key -in ko -out sig.der -outform DER`
  （结构与内核 `scripts/sign-file` 默认输出一致：SignedData v1 / sha512 / detached / 无证书 / 无 signedAttrs / issuerAndSerialNumber）。
- 追加格式：`[模块字节][sig][struct module_signature 12B：algo=0,hash=0,id_type=2,pad=0,sig_len=be32][~Module signature appended~\n]`。


## 7. 2026-12-27 修复：超级用户名单跨重启持久化

- **根因**：模块此前只把 allowlist/profiles 放在静态内存（默认 `{2000}`），重启后 LKM 重新加载即重置；
  官方 KernelSU 使用 `/data/adb/ksu/.allowlist` 文件持久化（u32 magic `0x7f4b5355` + u32 version `3` + 连续 `struct app_profile`）。
- **f2fs/fscrypt 坑**：本机 `/data` 为加密 f2fs，kworker 无 session keyring，直接 `filp_open` 得到 `-ENOKEY(-126)`；
  且 stage5 加载模块前 `keyctl(JOIN_SESSION_KEYRING,"noh_ksu_ring")`，所以 `module_init` 里 `current_cred()` 的 session keyring 也不是带 fscrypt key 的那个。
- **修复**：
  1. `ksu_noh_init()` 用 `find_get_pid(1)` + `pid_task()` 取 PID 1 的 `cred->session_keyring`（实测描述 `_ses`，含本 boot fscrypt key），`key_get()` 保存；退出时 `key_put`。
  2. `ksu_enter_fs_root()/ksu_leave_fs_root()`：读写名单文件前 `prepare_creds()` 临时切 uid/gid/fsuid=0 + 满能力，
     并把 `session_keyring` 换成捕获的 `_ses`，`override_creds()` 后操作，最后 `revert_creds()`。
  3. `ksu_persist_work_fn()`：SET_APP_PROFILE 成功后用 workqueue 同步写 `.allowlist`（magic/version + 全部 profile 记录）；
     `ksu_load_allow_list()`：模块初始化时读回 profile 并重建 allowlist/uid 快表（`fs` 日志可见 `allowlist loaded: N profiles ...`）。
  4. 取消授权（allow_su=0）且 uid 不在列表时视为成功，保证 profile 修改也能落盘。
- **验证**：授权 MT管理器（10185）/ Edge（10186）→ 文件 1560 字节；管理器首页「超级用户 3」；重启 + 脚本 8 后
  dmesg：`fs keyring from pid1: ... desc=_ses`、`allowlist loaded: 2 profiles (0 skipped), 3 uids`，
  名单恢复 `{2000,10185,10186}`；管理器超级用户页 MT/Edge/Shell 均带 ROOT 标。
- 详细报告：`../../报告/阶段6_KernelSU_名单持久化修复_20261227.txt`。

## 8. 2026-12-27 补齐：每次开机重新激活 KernelSU 模块（参考 CDY）

- 参考 `CDY-GhostLock-KernelSU`：LKM 本身仍无法跨重启常驻（每 boot 必须重新跑利用链），
  但 `/data/adb/modules` 里的 KernelSU 模块文件跨重启保留；每次 root 后运行 `ksud post-fs-data` / `ksud services` 即可恢复生效。
- 新增 `../noh_ksu_modules.sh`：无活动模块输出 `NO_ACTIVE_MODULES`；普通模块运行 ksud 三阶段；
  检测到 LSPosed 时按 CDY 流程（ART/Maple 检查、`persist.mygote.ss.disable=1`、post-fs-data→services→等 lspd→重启 zygote 最多 3 次→bridge 校验）。
  环境变量 `NOH_NO_ZYGOTE=1` 供 App 模式跳过 zygote 重启。
- 已接入 `8-内核SU模式.ps1` 与 `NOH-Root.apk v3.2`；用测试模块 `noh_testmod`（post-fs-data.sh/service.sh 写标记）真机验证：
  重启后脚本 8 输出 `ACTIVE_MODULES=1: noh_testmod`、`KS_PFD_RC=0 KS_SVC_RC=0 KS_BC_RC=0`，标记文件重新生成。


## 9. 2026-12-27 续18：模块联调（Device Faker / LSPosed）与软重启

- **Device Faker WebUI 白屏**：华为 WebView 10.0.0.311 = Chromium 78，Device Faker Vite 前端用了 `||=`/`??`/`?.`/`replaceAll`/`Array.at`/`Object.hasOwn`，解析失败白屏。
  使用 esbuild `--target=chrome78` 转译全部 32 个 JS + index.html 内联语法修复与 ES5 polyfill，打包为 `../device_faker_webroot_chrome78.tgz`；
  `noh_ksu_modules.sh` 检测 `device_faker/webroot/.chrome78_patched` 缺失时自动解压应用（模块更新后自动重打），原文件备份在设备 `/data/adb/device_faker_webroot_orig.tgz`。
- **LSPosed lspd 静默退出**：`stage5.c: root_daemon_main()` 原先 execve 只传 `PATH/HOME` 清空了 `ANDROID_ROOT/ANDROID_DATA/BOOTCLASSPATH/DEX2OATBOOTCLASSPATH`，
  `lspd` 的 app_process 直接 RC=0 退出、不创建 `/data/adb/lspd`。修复为 `setenv PATH/HOME` 后传继承的 `environ`；重建 `probe/stage5`（v20，110800B，sha256 `149bb110…`）。
  实测 `LSPD_RUNNING`/`LSPD_SURVIVED`/`BRIDGE_OK`（`sent service to bridge`），system_server ART。
- **软重启**：`NOH-Root.apk v3.5` 新增「软重启」按钮：后台执行 `noh_ksu_modules.sh`（`ksud post-fs-data` 移动 modules_update→modules 并执行脚本 → `services` → 等 lspd → `setprop ctl.restart zygote`），
  kernelsu_noh LKM、payload 页、root daemon、lspd 均存活；新装模块在约 10–20 秒内生效。完整重启后仍需重新一键 Root（临时 root 限制）。


## 10. 2026-12-27 续19：通用 WebUI Chrome78 兼容补丁

- 背景：华为 WebView 10.0.0.311 = Chromium 78；多个 KernelSU 模块的 Vite/现代前端因 `||=`/`??`/`?.`/`replaceAll`/`Array.at`/`Object.hasOwn` 语法/API 白屏。Android 10 无法普通更新 WebView provider。
- `ksu/src/webui_patch.c` 编译为 `ksu/webui_patch`（静态 aarch64）：递归转译 webroot 下 JS（esbuild `--target=chrome78`）、转译 HTML 内联脚本、注入 `/_chrome78_polyfill.js`、写 `.chrome78_patched`。
- `ksu/esbuild_arm64` = `@esbuild/android-arm64` 0.28.2，部署到 `/data/adb/ksu/bin/esbuild`。
- `noh_ksu_modules.sh` 每次激活扫描 `$MODDIR/*/webroot` 自动调用（跳过 `zygisksu`：其自身校验模块文件，改 webroot 会触发 `[❌ Module files corrupted]` 并写 disable；恢复原始 webroot 并删 disable 后正常）。工具不可用时回退 `/data/adb/ksu/webui_patches/<id>.tgz`。
- 实测：Device Faker 原始 webroot 自动补丁 `PATCHED js=30 html_inline=1`（2 个 0B CSS 占位 JS 不变），GUI 正常；Zygisk Next 保持原始，描述 ✅、zygote_states:3。


## 11. 2026-12-27 续20：WebView 升级后移除脚本级补丁

- 用户将华为 WebView 升级到 12.1.2.326 后，Device Faker 原版 webroot 已正常显示。
- 已删除 `webui_patch.c`、设备端 `webui_patch`/`esbuild`、Device Faker 补丁 tar 以及 `noh_ksu_modules.sh` 中全部 WebUI 补丁段；`NOH-Root.apk v3.8` 不再内嵌/部署这些资产。
