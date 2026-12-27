# tools/ — 研究与构建辅助脚本

本目录是从开发工作区整理出的辅助工具（非运行必需）。主要文件：

| 文件 | 用途 |
|---|---|
| `disas.py` / `dis_range.py` | 用 capstone 按符号偏移反汇编 `Image.raw` / 地址范围 |
| `symfind.py` / `find_callers.py` / `find_adrp_x.py` / `map_callers.py` | 符号定位、调用者/adrp 引用查找 |
| `emuhash.py` | 逐指令模拟 `hash_futex` 计算 futex 桶 |
| `detect_slide.py` / `detect_slide2.py` | 滑窗/侧信道检测 KASLR slide |
| `an_dump.py` / `an_raw.py` / `parse_raw.py` | 原始内存/镜像解析 |
| `patch_payload.py` / `patch_stage5*.py` / `patch_daemon*.py` / `patch_sidmap*.py` | 历史 `stage5` 版本补丁（记录调试过程） |
| `bench_ps.c` | pselect 扫描耗时基准（§0.19 epoll fd 优化依据） |
| `cc.sh` / `cc_noh.sh` | 交叉编译封装（zig cc） |
| `config.txt` | 真机 `/proc/config.gz` 解压配置 |
| `kgen_noh/` | 由真机 config 生成的内核配置头（重建 `kernelsu_noh.ko` 用） |
| `icon/` | App 图标生成脚本（Chrome headless 渲染 `huawei.svg` → ImageIO 缩放） |
| `ksu_apk/` | §0.21–§0.25 的辅助脚本与上游 `allowlist` 参考源码 |

> 这些脚本里的路径多为开发机路径（`D:/AI Project/...`），使用前请按实际路径调整。
