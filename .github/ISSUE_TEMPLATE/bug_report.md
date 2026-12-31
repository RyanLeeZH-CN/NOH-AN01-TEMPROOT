---
name: 问题反馈（Bug Report）
about: 反馈客户端、核心程序、KernelSU 模块或脚本的运行异常
title: "[Bug] "
labels: bug
assignees: ""
---

## 运行环境

- 机型与固件代号（序列号请自行脱敏）：`NOH-AN00` / `NOH-AN01` /
- 系统与内核版本（EMUI 版本 / Android 版本 / `uname -a` 输出）：
- 客户端版本（如 `v5.0.0`）：
- 运行方式：永久 Root（Magisk live-boot） / 临时 Root（KernelSU 模式） / PC 端脚本（请注明脚本编号）
- 已启用的模块列表（LSPosed / Zygisk Next 等）：
- 系统 WebView 组件版本：

## 问题描述

- 复现步骤：
- 预期表现：
- 实际表现（例如：触发自动重启、返回 `MISMATCH` / `stage5 FAIL` 或模块未生效）：
- 复现概率：`__ / __` 次

## 诊断日志

故障发生后**请勿立即重启设备或重复运行程序**，优先通过以下任一方式导出并上传归档文件 **`noh_log_*.tgz`**（请勿仅提供界面截图）：

1. **PC 端采集**：运行 `kit/9-收集日志.ps1`，提取生成的 `kit/报告/noh_log_*.tgz`。
2. **客户端导出**：进入「终端」页点击「导出」并保存归档。
3. **设备终端采集**：在已获取高权限的终端内执行 `/data/adb/su -c 'sh /data/local/tmp/noh_softreboot_log.sh'`（永久 Root 下可使用 `su`），提取 `/sdcard/Download/noh_log_*.tgz`；若排查永久 Root 启动异常，请同时附上 `/data/adb/noh/boot.log`。

## 补充材料

（如有界面异常或崩溃现场截图，可在此处附上）
