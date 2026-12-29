# KernelSU 内核模块源码说明（`kit/ksu/src/`）

本目录包含面向华为 Mate 40 Pro（`NOH-AN00` / `NOH-AN01`，Linux `4.14.116`）定制的 KernelSU 兼容可加载内核模块（UAPI v6）源码、签名构建脚本及配套测试工具。

| 文件 | 说明 |
|---|---|
| `ksu_noh.c` | 模块核心实现，基于 CDY-TN00 同分支模块（`ksu_cdy.c`，UAPI v6）移植并适配 NOH-AN00 / NOH-AN01 内核配置 |
| `extra.inc` | 提供 `.modinfo`、`__this_module`、`__versions` 占位段、空的 `.plt`/`.init.plt` 段及 4 KB 页对齐的 `__cfi_check` 桩，编译时与 `ksu_noh.c` 合并为单一翻译单元 |
| `build_ksu.sh` | 自动化构建脚本，完成 `zig cc` 交叉编译、OpenSSL CMS 分离签名及 `module_signature` 尾部追加 |
| `ksu_test.c` | 设备端接口自检工具，通过 `prctl(0xdeadbeef, ...)` 验证 `GET_VERSION`、`GET_FD` 及旧版 `ioctl` 通路 |
| `patch_kernelsu_manager.py` | 面向 KernelSU Manager v3.3.2（32767）的 Android 10 API 降级与 `prctl` 适配脚本（**已停用**：KernelSU 上游 v3.2.0 后停止支持 Android 11 及以下，不再考虑，仅历史留档） |

编译完成的二进制及配套运行期资产存放于上级目录 `kit/ksu/`，包括 `kernelsu_noh.ko`、签名密钥与证书（`ksu_noh_cert.der` / `.pem` / `ksu_noh_key.pem`）、`su`、`ksud` 以及 `KernelSU_manager.apk`。

## 针对 NOH-AN00 / NOH-AN01 4.14.116 的关键适配

1. **内核结构体布局对齐**：结合华为开源 Linux `4.14.116`（baltimore）源码树与真机 `/proc/config.gz` 导出的头文件（`tools/kgen_noh/`）重新编译，确保 `task_struct`（4224 B）、`cred.security`（`0x78`）、`file.private_data`（`0x118`）及 `seccomp`（`0xa28` / `0xa30`）等关键成员偏移与运行内核严格一致。
2. **Clang CFI 兼容**：目标内核启用严格模式 `CONFIG_CFI_CLANG=y`，模块通过 `extra.inc` 在 `.text.cfi` 段（4096 字节对齐）导出 `__cfi_check` 空返回桩以满足跨模块控制流完整性检查。
3. **`MODVERSIONS` 校验处理**：在 `__versions` 段写入单条占位符号 `{0, "noh_ksu_dummy"}`；目标内核 `check_version()` 对缺失 CRC 的外部符号仅输出 `no symbol version for module_layout` 警告并允许继续加载。
4. **动态安全上下文解析**：由于 SELinux SID 在每次启动时由 `sidtab` 动态分配，模块改为调用 `security_context_to_sid("u:r:shell:s0")` 动态查询目标 SID，避免硬编码值失效。
5. **`sucompat` 冷写时复制（COW）页读取修复**：ARM64 Linux 4.14 在 `fork` 时会清除子进程页表项的访问标志位（AF），导致 `sys_enter` 跟踪点中调用 `__copy_from_user_inatomic()` 读取 `mksh` 子进程堆区命令路径时返回失败。模块新增 `ksu_user_page_kaddr()` 执行无锁页表遍历并通过线性映射读取物理页（读取路径允许只读 COW 页，写入路径仅限私有可写页），确保 `/system/bin/su` 调用稳定重定向至 `/data/adb/su`。
6. **加密分区授权列表持久化（`/data/adb/ksu/.allowlist`）**：
   - 文件采用二进制格式存储（魔数 `0x7f4b5355`、版本号 `3` 及连续 `struct app_profile` 记录）。
   - 目标设备 `/data` 分区启用文件级加密（FBE `f2fs`），内核工作队列线程（`kworker`）默认无会话密钥环，直接调用 `filp_open` 将返回 `-ENOKEY`（`-126`）。
   - 模块在 `module_init` 阶段通过 `find_get_pid(1)` 获取 `init` 进程凭据中的 `_ses` 会话密钥环并增加引用计数；执行文件读写前通过 `prepare_creds()` 构造具备 `uid/gid/fsuid=0`、完整能力集及该会话密钥环的临时凭据，调用 `override_creds()` 完成磁盘同步后恢复原凭据。

## 编译方法

需准备目标内核源码树、`tools/kgen_noh/` 配置头文件、`zig` 与 `openssl`（完整步骤见 [`docs/BUILDING.md`](../../../docs/BUILDING.md)）：

```bash
cd kit/ksu/src
K=/path/to/kernel-source \
G="$(cd ../../../tools/kgen_noh && pwd)" \
OUT="$(cd .. && pwd)" \
WORK=/tmp/ksu_noh_build \
bash build_ksu.sh
```

编译过程采用单翻译单元模式（`-O2 -mcmodel=large -fno-pic`）直接输出可重定位 ELF，其中 `.gnu.linkonce.this_module` 段大小固定为 832 字节以匹配目标内核 `struct module` 定义，`vermagic` 为 `4.14.116 SMP preempt mod_unload modversions aarch64`。随后通过 `openssl cms -sign -binary -noattr -nosmimecap -nocerts -md sha512` 生成分离签名，按内核规范追加 12 字节 `module_signature` 描述头与 `~Module signature appended~\n` 标识串。

## 模块加载流程

当环境变量包含 `NOH_KSU=1` 时，主程序在完成后台守护服务初始化后创建独立会话密钥环 `noh_ksu_ring` 并载入模块公钥证书（`ksu_noh_cert.der`），临时将内核受信任密钥环指针切换至该会话密钥环后调用 `init_module` 完成加载，并在系统调用返回后立即恢复原密钥环指针。

## 管理器版本兼容性

- **当前集成版本**：工具集默认随附 **KernelSU Manager v3.1.0（构建号 32302，UAPI v6）**，与 `kernelsu_noh.ko` 导出的接口完全匹配，超级用户列表与模块管理功能均可正常使用。
- **高版本兼容限制与停用决定**：上游 v3.3.2（32767）管理器依赖内核 UAPI v7 新增的 `NEW_GET_ALLOW_LIST`、`GET_UID_POLICY_SNAPSHOT` 等接口及新版 `app_profile` 结构，在 UAPI v6 模块上仅能显示基础状态页。**KernelSU 上游自 v3.2.0 之后已停止支持 Android 11 及以下设备**（本机为 Android 10），因此 UAPI v7 升级与新版管理器适配**已标记停用、不再考虑**；`patch_kernelsu_manager.py` 仅作历史留档。
