# 源码构建指南（Building from Source）

仓库 [`kit/`](../kit/) 目录已包含可直接部署的预编译产物，本文档说明如何从源码重新构建各组件。以下命令在 Windows + Git Bash（MSYS2）环境下验证通过，相关工具链路径可通过环境变量覆盖。

## 1. 设备端原生程序（`kit/probe/`）

编译依赖 [Zig](https://ziglang.org/) 工具链（可通过 `pip install ziglang` 安装，实测版本 `0.17.1` / Clang `22.1.8`）：

```bash
cd kit/probe
zig cc -target aarch64-linux-musl -static -Os -pthread -o stage5 stage5.c
zig cc -target aarch64-linux-musl -static -Os -pthread -o stage34 stage34.c
zig cc -target aarch64-linux-musl -static -Os -pthread -o nohsu nohsu.c
zig cc -target aarch64-linux-musl -static -Os -pthread -o magisk_mount magisk_mount.c
zig cc -target aarch64-linux-musl -static -Os -pthread -o stage2_ks stage2_ks.c
zig cc -target aarch64-linux-musl -static -Os -o stage1_slide stage1_slide.c
zig cc -target aarch64-linux-musl -static -Os -o stage1_scan3 stage1_scan3.c
zig cc -target aarch64-linux-musl -static -Os -o probe probe.c
```

其中 `stage5.c` 为主控程序，集成环境校验、各阶段执行逻辑、后台命令守护服务及可选的 KernelSU 模块加载流程（通过 `NOH_KSU=1` 启用）。各独立工具的职责说明见 [`kit/probe/README.md`](../kit/probe/README.md)；目标固件的符号偏移与结构体参数定义于 `kit/dev/target_pack.h`、`docs/noh_an01_4.14.116_target.conf` 及 [`TARGET.md`](TARGET.md)。

## 2. Android 客户端（`kit/app/`）

构建前置依赖：
- JDK 8 及以上版本（实测使用 JDK 23 配合 `--release 8` 编译选项）
- Android SDK 平台库（API Level ≥ 28，实测使用 `platforms/android-37.0/android.jar`）
- Android SDK Build-Tools（实测版本 `36.0.0`，需包含 `d8`、`aapt2`、`zipalign` 与 `apksigner`）
- 测试签名密钥库：`kit/app/keystore.jks`（口令为 `android`，仅用于本地构建测试）

```bash
cd kit/app
JAVAC="/d/Program Files/Java/jdk-23/bin/javac.exe" \
ANDROID_JAR="/d/ProgramData/AndroidStudio/platforms/android-37.0/android.jar" \
BUILD_TOOLS="/d/ProgramData/AndroidStudio/build-tools/36.0.0" \
bash build.sh
```

执行 `build.sh` 时会自动从 `../probe` 与 `../ksu` 收集运行期资产（包括 `stage5`、`nohsu`、`magisk_mount`、`kernelsu_noh.ko`、`ksu_noh_cert.der`、`su`、`ksud`、`KernelSU_manager.apk`、`noh_ksu_modules.sh` 及 `noh_softreboot_log.sh`）写入临时 `assets/` 目录，随后编译 `MainActivity.java`、打包 `res/` 资源并签名生成 `NOH-Root.apk`。若更新了 `AndroidManifest.xml` 中的 `versionCode` 或 `versionName`，请同步修订根目录 `README.md` 与 `CHANGELOG.md`。

## 3. KernelSU 内核模块（`kit/ksu/src/`）

构建 `kernelsu_noh.ko` 依赖以下组件：
1. **目标内核源码树**：华为开源 Linux `4.14.116`（baltimore 分支 `Code_Opensource/kernel`，体积约 1.6 GB，需自行准备）。
2. **设备内核配置头文件**：`tools/kgen_noh/`（基于真机 `/proc/config.gz` 导出的 `tools/config.txt` 生成，包含 `autoconf.h`、`bounds.h`、`timeconst.h` 等）。
3. **编译与签名工具**：`zig` 与 `openssl`。

```bash
cd kit/ksu/src
K=/path/to/Code_Opensource/kernel \
G="$(cd ../../../tools/kgen_noh && pwd)" \
OUT="$(cd .. && pwd)" \
WORK=/tmp/ksu_noh_build \
bash build_ksu.sh
```

内核配置适配要点（详见 [`kit/ksu/src/README.md`](../kit/ksu/src/README.md) 与 [`DESIGN.md`](DESIGN.md) §2.11）：
- **`CONFIG_CFI_CLANG=y`**：需通过 `extra.inc` 导出 4 KB 页对齐的 `__cfi_check` 函数桩。
- **`CONFIG_MODVERSIONS=y`**：在 `__versions` 段提供单条占位记录即可通过内核 `check_version()` 校验（仅产生非阻塞日志提示）。
- **`CONFIG_MODULE_SIG_FORCE=y`**：构建脚本使用 RSA-2048 自签证书生成 CMS（PKCS#7 / SHA-512）分离签名并追加 `module_signature` 结构。

测试证书与私钥存放于 `kit/ksu/ksu_noh_cert.pem`、`ksu_noh_key.pem` 及 `ksu_noh_cert.der`；若重新生成密钥对，须同步替换客户端打包资产中的 `.der` 证书文件。

## 4. 文件编码与换行符规范

- **PowerShell 脚本（`kit/*.ps1`）**：必须保存为 **UTF-8 with BOM + CRLF**，以确保 Windows PowerShell 5.1 正确解析中文字符（`.gitattributes` 已将 `*.ps1` 标记为 `-text` 以禁止自动换行转换）。
- **设备端 Shell 脚本（`kit/ksu/*.sh`）**：必须保存为 **UTF-8（无 BOM）+ LF**。若 `noh_softreboot_log.sh` 混入 CRLF，在设备端 `mksh` 中执行将报错，进而导致客户端导出日志时回退为纯文本模式。
- **脚本副本同步**：修改 `kit/ksu/noh_softreboot_log.sh` 后，须同步更新 `kit/9-收集日志.ps1` 中的内嵌脚本内容，并重新执行 `kit/app/build.sh` 更新客户端安装包。

## 5. 生成发布归档包

在仓库根目录执行以下命令可在 `dist/` 下构建完整的 Release 资产：

```bash
python3 tools/make_release_zip.py --tag v3.9.3 --out dist
```

输出文件包括 `NOH-AN01-Kit-v3.9.3.zip`、`NOH-AN01-Kit-v3.9.3.tar.gz`、`NOH-Root-v3.9.3.apk`、`SHA256SUMS.txt` 与 `RELEASE_NOTES.md`。推送 `v*` 标签时，GitHub Actions 工作流 `.github/workflows/release.yml` 将调用同一脚本自动创建版本发布（需开启仓库工作流的 `Contents: Read and write` 权限）。

## 6. 仓库完整性校验

提交代码或打包发布前，请运行自检脚本：

```bash
python3 tools/check_repo.py
```

该脚本负责核验必需文件清单、单文件体积上限（95 MB）、PowerShell 脚本 BOM 头、Shell 脚本 LF 换行与 `sh -n` 语法检查，以及 Python 脚本编译语法。
