# Mate 40 Pro Root（KirinSU）

[English](README.md) | **简体中文**

华为 Mate 40 Pro（`NOH-AN00` / `NOH-AN01`，系统 `EMUI 11.0.0.192`）免解锁一键 Root 应用：

- **临时 Root**（KernelSU）：不改动系统，重启手机后恢复。
- **永久 Root**（Magisk 31.1）：开机自动拥有 Root；可在应用内 **「恢复至原版系统」**。

![Platform](https://img.shields.io/badge/platform-Android%2010%20(EMUI%2011)-blue)
![Device](https://img.shields.io/badge/device-HUAWEI%20NOH--AN00%20%2F%20NOH--AN01-cf0a2c)
![Kernel](https://img.shields.io/badge/kernel-4.14.116-orange)
![App](https://img.shields.io/badge/app-v5.0.0-success)
![Author](https://img.shields.io/badge/author-CoolApk%40HuyaObserver-395ba9)
![License](https://img.shields.io/badge/license-MIT-lightgrey)

> [!WARNING]
> 仅支持 **华为 Mate 40 Pro（`NOH-AN00` / `NOH-AN01`，`EMUI 11.0.0.192`）**，请勿用于其他机型或版本。使用前请阅读 [`DISCLAIMER.md`](DISCLAIMER.md) 并备份数据。

## 使用方法

1. 在 [Releases](../../releases) 下载安装 **`KirinSU-v5.0.0.apk`**。
2. 打开 **KirinSU**（保持亮屏在前台），点击 **「临时 Root」**，等待约 60–90 秒。
   - 中途手机自动重启属正常现象，开机后重新打开应用再点一次。
3. **临时 Root**：到此已完成，可直接打开 KernelSU 管理器刷入模块。
4. **永久 Root**：在临时 Root 生效后点击主页 **「进行永久 Root」**，完成后按提示重启手机（后续在 **Magisk 管理器** 中管理授权与模块；还原官方系统时点击 **「恢复至原版系统」** 并重启）。

## 注意事项

- **临时 Root 期间**：请勿强行停止 KirinSU；更新应用前先重启手机。
- **永久 Root 写入 / 还原时**：保持电量充足，切勿断电或强制关机。
- **LSPosed / 模块网页**：首次启用 LSPosed 需完整重启一次；模块网页白屏请升级「华为 WebView」（12.x+）。

## 文档与协议

- 电脑脚本与问题排查：[`kit/说明.md`](kit/说明.md)
- 原理与编译：[`docs/DESIGN.md`](docs/DESIGN.md) · [`docs/PERMROOT.md`](docs/PERMROOT.md) · [`docs/TARGET.md`](docs/TARGET.md) · [`docs/BUILDING.md`](docs/BUILDING.md)
- 作者：`CoolApk@HuyaObserver`（[`CREDITS.md`](CREDITS.md)） · 协议：[MIT](LICENSE) / GPL-3.0 · [`DISCLAIMER.md`](DISCLAIMER.md)
