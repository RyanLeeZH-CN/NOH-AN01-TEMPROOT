# Mate 40 Pro Root (KirinSU)

**English** | [简体中文](README_CN.md)

One-tap root app for Huawei Mate 40 Pro (`NOH-AN00` / `NOH-AN01`, `EMUI 11.0.0.192`) without unlocking the bootloader:

- **Temporary Root** (KernelSU): no system changes; resets on reboot.
- **Permanent Root** (Magisk 31.1): active on boot; can **"Restore Stock System"** in-app.

![Platform](https://img.shields.io/badge/platform-Android%2010%20(EMUI%2011)-blue)
![Device](https://img.shields.io/badge/device-HUAWEI%20NOH--AN00%20%2F%20NOH--AN01-cf0a2c)
![Kernel](https://img.shields.io/badge/kernel-4.14.116-orange)
![App](https://img.shields.io/badge/app-v5.0.0-success)
![Author](https://img.shields.io/badge/author-CoolApk%40HuyaObserver-395ba9)
![License](https://img.shields.io/badge/license-MIT-lightgrey)

> [!WARNING]
> Only for **Huawei Mate 40 Pro (`NOH-AN00` / `NOH-AN01`, `EMUI 11.0.0.192`)**. Do not run on other models or builds. Read [`DISCLAIMER.md`](DISCLAIMER.md) and back up your data first.

## How to Use

1. Download and install **`KirinSU-v5.0.0.apk`** from [Releases](../../releases).
2. Open **KirinSU** (keep screen on in foreground), tap **"Temporary Root"**, and wait about 60–90 seconds.
   - An automatic reboot mid-way is normal — reopen the app after boot and tap again.
3. **Temporary Root**: done; open KernelSU Manager to install modules.
4. **Permanent Root**: once temporary root is active, tap **"Convert to Permanent Root"** and reboot when prompted (manage grants and modules in **Magisk Manager**; tap **"Restore Stock System"** and reboot to return to stock).

## Notes

- **Temporary Root**: do not force-stop KirinSU; reboot before updating the app.
- **Permanent Root install / restore**: keep sufficient battery and do not power off mid-way.
- **LSPosed / module WebUI**: first-time LSPosed setup requires one full reboot; update Huawei WebView (12.x+) if module WebUI is blank.

## Docs & License

- PC scripts & troubleshooting: [`kit/说明.md`](kit/说明.md)
- Internals & building: [`docs/DESIGN.md`](docs/DESIGN.md) · [`docs/PERMROOT.md`](docs/PERMROOT.md) · [`docs/TARGET.md`](docs/TARGET.md) · [`docs/BUILDING.md`](docs/BUILDING.md)
- Author: `CoolApk@HuyaObserver` ([`CREDITS.md`](CREDITS.md)) · License: [MIT](LICENSE) / GPL-3.0 · [`DISCLAIMER.md`](DISCLAIMER.md)
