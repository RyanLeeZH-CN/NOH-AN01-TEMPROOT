# 设备端核心与分阶段程序（`kit/probe/`）

本目录包含运行于设备端的 `aarch64` 静态链接可执行文件及其 C 语言源码（基于 `zig cc -target aarch64-linux-musl -static` 构建）。目标内核的符号偏移与结构体参数统一引用 `../dev/target_pack.h` 及 `../dev/noh_an01_4.14.116_target.conf`。

| 可执行文件 | 源文件 | 功能说明 | 上层调用入口 |
|---|---|---|---|
| `probe` | `probe.c` | 只读环境检查：核对内核构建版本、配置特征、`ashmem` 与 `futex` 接口可用性及进程权限 | `1-体检.ps1` |
| `stage1_scan3` | `stage1_scan3.c` | 基于 `PRFM` 指令延迟测量的内核虚拟地址空间映射扫描工具 | `2-扫描内核地址.ps1` |
| `stage1_slide` | `stage1_slide.c` | 读取 `tracefs` 的 `sched_blocked_reason` 原始事件记录以计算 KASLR 偏移（只读） | `5-阶段1-定位内核基址.ps1` |
| `stage2_ks` | `stage2_ks.c` | 基于 `futex` 哈希桶竞争计时的 `mm_struct` 地址定位验证工具（只读） | `3-阶段2-泄漏内核地址.ps1` |
| `stage34` | `stage34.c` | 阶段 3/4 页面回收与内核写入原语独立验证程序 | `4-阶段3-4-任意写验证.ps1` |
| `stage5` | `stage5.c` | 主控程序（同时作为客户端内嵌的 `noh_agent`）：串联完整提权流程、启动后台命令守护服务，并按需加载 KernelSU 内核模块 | `6-阶段6-临时root.ps1`、`8-内核SU模式.ps1`、客户端 |
| `nohsu` | `nohsu.c` | 兼容标准 `su` 参数规范的命令行客户端（支持 `-c`、位置参数、标准输入脚本及 `!SHELL` 交互会话，透传退出状态码） | `6/7/8` 号脚本、客户端 |
| `magisk_mount` | `magisk_mount.c` | Magisk 兼容模式挂载工具：切换至 `init` 挂载命名空间并通过 `overlayfs` 将 `su` 暴露至 `/system/bin` | 客户端、`stage5` |

子目录 `ks/` 存放侧信道定位所需的头文件（`kernelsnitch.h`、`futex_hash.h`、`utils.h`、`timeutils.h`），已针对目标设备调整为 2048 哈希桶规模与对应的线性映射扫描区间。

### `stage5` 运行期环境变量

- `NOH_APP=1`：客户端调用模式，直接使用 `PRFM` 路径测定 KASLR 偏移并精简控制台调试输出。
- `NOH_KSU=1`（配合 `NOH_KSU_KO` 与 `NOH_KSU_CERT`）：在守护服务就绪后自动加载指定路径的 KernelSU 模块。
- `STAGE34_NO_TRIGGER=1`：仅执行前置内存准备而不触发最终写入动作，用于安全性自检。
- `STAGE34_ABSORB_PAGES` / `STAGE34_RECLAIM_WANT`：覆盖默认的页面吸收与回收数量参数。

### 编译示例

在 `kit/probe/` 目录下执行：

```bash
zig cc -target aarch64-linux-musl -static -Os -pthread -o stage5 stage5.c
zig cc -target aarch64-linux-musl -static -Os -pthread -o stage34 stage34.c
zig cc -target aarch64-linux-musl -static -Os -pthread -o nohsu nohsu.c
zig cc -target aarch64-linux-musl -static -Os -o magisk_mount magisk_mount.c
```
