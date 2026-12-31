# 构建与逆向分析工具（`tools/`）

本目录存放仓库规范检查、发布归档打包、永久 Root 镜像构造及内核镜像静态分析脚本，不属于设备端运行包（`kit/`）的组成部分。所有静态分析脚本均已解除本机硬编码路径，运行时可通过环境变量指定输入文件。

| 路径 | 功能说明 |
|---|---|
| `check_repo.py` | 仓库完整性自检脚本（核验必需文件、体积上限、PowerShell 编码头与换行、Shell `sh -n` 语法、文本 LF 规范及 Python 编译语法），用于本地提交前与 CI 检查 |
| `make_release_zip.py` | 构建 Release 发布归档（生成 `.zip`、`.tar.gz`、独立 APK、`SHA256SUMS.txt` 及 `RELEASE_NOTES.md`） |
| `permroot/magisk_sepolicy_patch.cil` | `11.0.0.192` 永久 Root 所需的 5,888 B SELinux CIL 增补规则（含 Magisk 内置规则等价项及 Zygisk Next / LSPosed 规则） |
| `permroot/build_cil.py` | 基于官方原厂 `plat_sepolicy.cil` 生成增补版 `plat_sepolicy_v2.cil`（`--stock-cil` / `--out`） |
| `permroot/build_system_img.py` | 基于官方 `system_192_stock.img` 原地构造 v3 定制镜像，并支持一键导出 5 段块文件与 28 MB 原厂 FEC 数据（需 `liblz4.so.1`） |
| `disas.py` / `dis_range.py` | 基于 Capstone 对解压后的内核镜像执行反汇编（通过 `KERNEL_IMAGE` 环境变量指定 `Image.raw` 路径） |
| `symfind.py` / `find_callers.py` / `find_adrp_x.py` | 默认读取仓库内 `kit/dev/noh_an01_4.14.116_kallsyms.txt`（可通过 `KALLSYMS` / `KERNEL_IMAGE` 覆盖），检索符号地址、调用点与 `adrp` 页引用 |
| `emuhash.py` | 逐指令模拟目标内核 `hash_futex` 实现，用于核验哈希桶索引计算（通过 `KERNEL_IMAGE` 指定镜像） |
| `cc.sh` / `cc_noh.sh` | `zig cc` 交叉编译辅助脚本（`K` 指定内核源码路径，`cc_noh.sh` 自动引入同目录 `kgen_noh/` 头文件） |
| `config.txt` | 从目标设备 `/proc/config.gz` 提取的 Linux `4.14.116` 内核配置文件 |
| `kgen_noh/` | 基于 `config.txt` 生成的内核构建头文件目录，供编译 `kernelsu_noh.ko` 引用 |
| `icon/` | 客户端多分辨率图标生成工具（`icon.html` 引用 `../../docs/images/logo.svg`，`ScaleIcon.java` 输出各档位 `mipmap`） |

延伸阅读：[`../docs/DESIGN.md`](../docs/DESIGN.md)（总体架构）、[`../docs/PERMROOT.md`](../docs/PERMROOT.md)（永久 Root 规范）、[`../docs/TARGET.md`](../docs/TARGET.md)（目标内核参数）、[`../docs/BUILDING.md`](../docs/BUILDING.md)（源码构建指南）。
