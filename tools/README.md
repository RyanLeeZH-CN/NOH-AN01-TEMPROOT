# 构建与逆向分析工具（`tools/`）

本目录存放开发阶段使用的仓库校验、发布打包及内核镜像静态分析脚本，不属于设备端运行包（`kit/`）的组成部分。部分分析脚本默认引用本地工作目录路径，独立运行时请根据实际环境修改输入文件位置。

| 路径 | 功能说明 |
|---|---|
| `check_repo.py` | 仓库规范自检脚本（校验必需文件、单文件大小上限、PS1 编码头、Shell 与 Python 语法），用于本地提交前与 CI 检查 |
| `make_release_zip.py` | 构建 Release 发布归档（生成 `.zip`、`.tar.gz`、独立 APK、`SHA256SUMS.txt` 及 `RELEASE_NOTES.md`） |
| `disas.py` / `dis_range.py` | 基于 Capstone 对解压后的内核镜像（`Image.raw`）按文件偏移或虚拟地址区间执行反汇编 |
| `symfind.py` / `find_callers.py` / `find_adrp_x.py` | 结合 `kallsyms` 符号表与内核镜像检索符号地址、交叉调用点及 `adrp` 页引用 |
| `emuhash.py` | 逐指令模拟目标内核 `hash_futex` 实现，用于核验哈希桶索引计算结果 |
| `cc.sh` / `cc_noh.sh` | `zig cc` 交叉编译辅助脚本（用于结构体布局探针与模块编译测试，`cc_noh.sh` 自动引入 `kgen_noh/` 头文件） |
| `config.txt` | 从目标设备 `/proc/config.gz` 提取的 Linux `4.14.116` 内核配置文件 |
| `kgen_noh/` | 基于 `config.txt` 生成的内核构建头文件目录，供编译 `kernelsu_noh.ko` 引用 |
| `icon/` | 客户端图标生成工具（调用无头浏览器渲染 `docs/images/logo.svg` 并通过 Java `ImageIO` 输出各档位 `mipmap`） |

延伸阅读：[`../docs/DESIGN.md`](../docs/DESIGN.md)（架构设计）、[`../docs/TARGET.md`](../docs/TARGET.md)（内核符号与结构体偏移）、[`../docs/BUILDING.md`](../docs/BUILDING.md)（源码构建指南）。
