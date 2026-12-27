---
name: Bug report / 问题反馈
about: 报告 App / 利用链 / KernelSU 模式 / 脚本问题
title: "[Bug] "
labels: bug
assignees: ""
---

## 环境

- 机型 / 序列号（可脱敏）：NOH-AN01 / ...
- 系统版本（EMUI / Android / 内核 `uname -a`）：
- App 版本（设置或日志中的 v3.x.x）：
- 模式：KernelSU / Magisk / PC 脚本 8
- 已安装模块（KernelSU / LSPosed / Zygisk Next 等）：
- 系统 WebView 版本：

## 现象

- 复现步骤：
- 期望结果：
- 实际结果（是否自动重启？是否干净未命中 `MISMATCH`/`stage5 FAIL`？）：
- 出现频率：__/__ 次

## 日志（强烈建议）

请先按下面任一方式采集诊断日志并附上 **`noh_log_*.tgz`**（不要只贴截图）：

1. 电脑：运行 `kit/9-收集日志.ps1`，产物在 `kit/报告/noh_log_*.tgz`。
2. App：运行日志页 →「导出日志」→ 保存。
3. 手机 root 终端：`/data/adb/su -c 'sh /data/local/tmp/noh_softreboot_log.sh'` → `/sdcard/Download/noh_log_*.tgz`。

> ⚠️ 出现故障后**先别重启、别重跑利用链**，先采集日志。

## 截图 / 其他

（可拖拽截图到这里）
