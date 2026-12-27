# 构建指南（BUILDING）

本仓库包含已编译好的工具包（`kit/`，可直接使用），以下说明如何从源码重建各组件。
环境以 Windows + MSYS2 bash（Git Bash）实测；路径可按需用环境变量覆盖。

## 1. 利用链用户态程序（`kit/probe/`）

需要 [zig](https://ziglang.org/)（`pip install ziglang`，实测 0.17.1 / clang 22.1.8）：

```bash
cd kit/probe
zig cc -target aarch64-linux-musl -static -Os -pthread -o stage5 stage5.c
zig cc -target aarch64-linux-musl -static -Os -pthread -o nohsu nohsu.c
zig cc -target aarch64-linux-musl -static -Os -pthread -o magisk_mount magisk_mount.c
# 其他阶段工具：probe.c / stage1_*.c / stage2_ks.c / stage34.c 等
```

`stage5.c` 包含：利用链（KernelSnitch → futex-PI UAF → pselect6 → `rb_erase` → `ashmem_misc.fops` 劫持 → configfs kR/W）→ 提权（`pid=0`、cred、SELinux permissive）→ root 命令服务 → 可选 KernelSU 加载（`NOH_KSU=1`）。
符号偏移与结构体偏移见 `kit/dev/target_pack.h`、`docs/noh_an01_4.14.116_target.conf` 与 `docs/HANDOFF.md`。

## 2. 安卓 App（`kit/app/`）

需要：
- JDK 8+（`javac`，实测 JDK 23 使用 `--release 8`）
- Android SDK：`platforms/android-37.0/android.jar`（或任意 ≥ API 28）
- `build-tools`（实测 36.0.0：`d8.bat`、`aapt2.exe`、`zipalign.exe`、`apksigner.bat`）
- 测试签名 keystore：`kit/app/keystore.jks`（口令 `android`，**仅测试用**）

```bash
cd kit/app
JAVAC="/d/Program Files/Java/jdk-23/bin/javac.exe" \
ANDROID_JAR="/d/ProgramData/AndroidStudio/platforms/android-37.0/android.jar" \
BUILD_TOOLS="/d/ProgramData/AndroidStudio/build-tools/36.0.0" \
bash build.sh
```

`build.sh` 会自动创建 `assets/` 并从 `../probe`、`../ksu` 复制内嵌资产（`stage5`、`nohsu`、`magisk_mount`、`kernelsu_noh.ko`、`ksu_noh_cert.der`、`su`、`ksud`、`KernelSU_manager.apk`、`noh_ksu_modules.sh`、`noh_softreboot_log.sh`），编译 `MainActivity.java`、打包资源（`res/`）、签名输出 `NOH-Root.apk`。
修改 `AndroidManifest.xml` 的 `versionCode`/`versionName` 后应同步更新 README/CHANGELOG。

## 3. KernelSU 内核模块（`kit/ksu/src/` → `kernelsu_noh.ko`）

依赖：
1. **内核源码树**：华为 4.14.116 baltimore（`Code_Opensource/kernel`，本仓库不随附，体积约 1.6GB）；
2. **真机配置头**：`tools/kgen_noh/`（由真机 `/proc/config.gz` → `tools/config.txt` 生成，包含 `autoconf.h`/`bounds.h`/`timeconst.h` 等）；
3. zig + openssl。

```bash
cd kit/ksu/src
K=/path/to/Code_Opensource/kernel \
G="$(cd ../../../tools/kgen_noh && pwd)" \
OUT="$(cd .. && pwd)" \
WORK=/tmp/ksu_noh_build \
bash build_ksu.sh
```

要点（详见 `kit/ksu/src/README.md` 与 `docs/HANDOFF.md §0.16`）：
- `CONFIG_CFI_CLANG=y`：必须导出页对齐的 `__cfi_check` 桩（`extra.inc`）；
- `CONFIG_MODVERSIONS=y`：`__versions` 放一条占位即可（`check_version()` 仅警告放行）；
- `CONFIG_MODULE_SIG_FORCE=y`：自签 RSA-2048 证书做 CMS(PKCS#7) 签名并追加 `module_signature`；`stage5` 加载前临时把 `builtin_trusted_keys` 指向含证书的会话密钥环，加载后立即还原。

签名证书为测试自签（`kit/ksu/ksu_noh_cert.pem` / `ksu_noh_key.pem` / `ksu_noh_cert.der`），如重新生成需同步更新 App 资产。

## 4. 脚本与编码约定

- PowerShell 脚本（`kit/*.ps1`）必须保存为 **UTF-8 with BOM + CRLF**（Windows PowerShell 5.1 需要 BOM 才能正确解析中文）。本仓库 `.gitattributes` 对 `*.ps1` 设为 `-text`（不做换行转换）。
- 设备端 shell 脚本（`kit/ksu/*.sh`）必须为 **LF + UTF-8（无 BOM）**；尤其 `noh_softreboot_log.sh` 若为 CRLF，在设备 mksh 上会报错导致 App 导出日志回退 txt。
- 修改 `noh_softreboot_log.sh` 后需同步更新 `kit/9-收集日志.ps1` 内嵌副本（见 HANDOFF §0.27）；如 App 也内置该脚本，需同步 `kit/app/assets` 后重建 APK。

## 5. 本地生成发布包

```bash
python3 tools/make_release_zip.py --tag v3.9.3 --out dist
# 产出：
#   dist/NOH-AN01-Kit-v3.9.3.zip / .tar.gz
#   dist/NOH-Root-v3.9.3.apk
#   dist/SHA256SUMS.txt
#   dist/RELEASE_NOTES.md
```

GitHub Actions 的 `.github/workflows/release.yml` 会在推送 `v*` tag 时执行同一脚本并自动创建 Release（需仓库 `Contents: Read and write` 权限）。

## 6. 验证 / 自检

```bash
python3 tools/check_repo.py
```
检查项：必需文件齐全、无超大文件（>95MB）、PowerShell BOM/CRLF、shell 脚本 LF 与语法（`sh -n`）、Python 语法等。
