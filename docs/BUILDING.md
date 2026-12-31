# 源码构建指南（Building from Source）

仓库 [`kit/`](../kit/) 目录已包含可直接部署的预编译产物，本文档说明如何从源码重新构建各组件。以下命令已在 Windows + Git Bash（MSYS2）及 Linux / WSL 环境下验证，相关工具链路径均可通过环境变量覆盖。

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

其中 `stage5.c` 为主控程序，集成环境校验、各阶段执行逻辑、后台命令守护服务及可选的 KernelSU 模块加载流程（通过 `NOH_KSU=1` 启用）。各独立工具的职责说明见 [`kit/probe/README.md`](../kit/probe/README.md)；目标固件的符号偏移与结构体参数定义于 `kit/dev/target_pack.h`、`kit/dev/noh_an01_4.14.116_target.conf` 及 [`TARGET.md`](TARGET.md)。

## 2. Android 客户端（`kit/app/`）

构建前置依赖：
- JDK 8 及以上版本（实测使用 JDK 23 配合 `--release 8` 编译选项）
- Android SDK 平台库（API Level ≥ 28，实测使用 `platforms/android-37.0/android.jar`）
- Android SDK Build-Tools（实测版本 `36.0.0`，需包含 `d8`、`aapt2`、`zipalign` 与 `apksigner`）
- 测试签名密钥库：`kit/app/keystore.jks`（口令为 `android`，仅用于本地构建测试）

```bash
cd kit/app
JAVAC="/path/to/javac" \
ANDROID_JAR="/path/to/android.jar" \
BUILD_TOOLS="/path/to/build-tools/36.0.0" \
bash build.sh
```

执行 `build.sh` 时会自动从 `../probe` 与 `../ksu` 归集临时 Root 资产，并自 `../permroot` 归集永久 Root 资产到临时目录 `assets/fec/`（包含 `boot.sh`、`magisk_live_boot.sh`、Magisk 31.1 payload、定制与原厂 89 块数据及 28 MB 原厂 FEC 数据 `fec_stock.bin`），随后编译 `src/com/noh/root/*.java`、打包 `res/` 资源并签名生成 `KirinSU.apk`（约 42.6 MB）。若更新了 `AndroidManifest.xml` 中的 `versionCode` 或 `versionName`，请同步修订根目录 `README.md`、`README_CN.md` 与 `CHANGELOG.md`。

## 3. KernelSU 内核模块（`kit/ksu/src/`）

构建 `kernelsu_noh.ko` 依赖以下组件：
1. **目标内核源码树**：华为开源 Linux `4.14.116`（baltimore 分支内核源码，需自行准备）。
2. **设备内核配置头文件**：`tools/kgen_noh/`（基于真机 `/proc/config.gz` 导出的 `tools/config.txt` 生成，包含 `autoconf.h`、`bounds.h`、`timeconst.h` 等）。
3. **编译与签名工具**：`zig` 与 `openssl`。

```bash
cd kit/ksu/src
K=/path/to/linux-4.14.116-kernel \
bash build_ksu.sh
```

`build_ksu.sh` 默认自动定位仓库内的 `tools/kgen_noh` 与输出目录 `kit/ksu`，亦可通过 `G`、`OUT`、`WORK`、`ZIG` 环境变量覆盖。内核配置适配要点（`CONFIG_CFI_CLANG=y`、`CONFIG_MODVERSIONS=y`、`CONFIG_MODULE_SIG_FORCE=y`）详见 [`kit/ksu/src/README.md`](../kit/ksu/src/README.md) 与 [`DESIGN.md`](DESIGN.md) §2.11。测试证书与私钥位于 `kit/ksu/ksu_noh_cert.pem`、`ksu_noh_key.pem` 及 `ksu_noh_cert.der`；若重新生成密钥对，须同步替换客户端资产中的 `.der` 文件。

## 4. 永久 Root 系统镜像与块资产（`tools/permroot/` & `kit/permroot/`）

`kit/permroot/` 已内置针对 `NOH-AN00` / `NOH-AN01` `EMUI 11.0.0.192` 的全部就绪块资产与校验值（详见 [`kit/permroot/README.md`](../kit/permroot/README.md)），常规构建客户端无需重新生成。如需从官方 `11.0.0.192` 原厂 `system` 镜像（`system_192_stock.img`，SHA-256 `08efd109…3bb0`）离线复现，可在配备 `liblz4.so.1` 的 Linux / WSL 环境下执行仓库内置脚本：

```bash
# 1) 基于原厂 plat_sepolicy.cil 生成增补后的策略文本（输出 SHA-256: 1674f162…0fbe）
python3 tools/permroot/build_cil.py \
  --stock-cil /path/to/extracted/system/etc/selinux/plat_sepolicy.cil \
  --out /tmp/plat_sepolicy_v2.cil

# 2) 原地生成 v3 修改镜像（输出 SHA-256: d6436b70…21b5）并导出块资产
python3 tools/permroot/build_system_img.py \
  --stock-img /path/to/system_192_stock.img \
  --init-rc /path/to/extracted/init.rc \
  --cil /tmp/plat_sepolicy_v2.cil \
  --out-img /tmp/Mate40Pro-FEC-defect-11.0.0.192.img \
  --export-blocks-dir /tmp/permroot_blocks
```

详细块映射、EROFS 压缩索引编码与 `secilc` 离线验证流程见 [`PERMROOT.md`](PERMROOT.md) §3 与 §8。

## 5. 文件编码与换行符规范

- **PowerShell 脚本（`kit/*.ps1`）**：必须保存为 **UTF-8 with BOM + CRLF**，以确保 Windows PowerShell 5.1 正确解析中文字符（`.gitattributes` 已将 `*.ps1` 标记为 `-text`）。
- **Shell 脚本、源码与文档（`*.sh`、`*.py`、`*.md`、`*.cil`、`*.yml`）**：必须保存为 **UTF-8（无 BOM）+ LF**。若设备端 Shell 脚本混入 CRLF，在 `mksh` 中执行将报错。
- **日志采集脚本同步**：修改 `kit/ksu/noh_softreboot_log.sh` 后，须同步更新 `kit/9-收集日志.ps1` 中的内嵌副本，并重新执行 `kit/app/build.sh` 更新客户端安装包。

## 6. 生成发布归档包

在仓库根目录执行以下命令可在 `dist/` 下构建完整的 Release 资产：

```bash
python3 tools/make_release_zip.py --tag v5.0.0 --out dist
```

输出文件包括 `NOH-AN01-Kit-v5.0.0.zip`、`NOH-AN01-Kit-v5.0.0.tar.gz`、`KirinSU-v5.0.0.apk`、`SHA256SUMS.txt` 与 `RELEASE_NOTES.md`。推送 `v*` 标签时，GitHub Actions 工作流 [`.github/workflows/release.yml`](../.github/workflows/release.yml) 将调用同一脚本自动创建版本发布（需开启仓库工作流的 `Contents: Read and write` 权限）。

## 7. 仓库完整性校验

提交变更或打包发布前，请运行自检脚本：

```bash
python3 tools/check_repo.py
```

该脚本自动核验必需文件清单、单文件体积上限（95 MB）、PowerShell 脚本 BOM 与 CRLF 规范、Shell 脚本 LF 与 `sh -n` 语法、文本文件 LF 规范及 Python 编译语法（不污染本地 `__pycache__`）。
