# NOH-AN01-TempRoot

**English** | [简体中文](README_CN.md)

A non-persistent root research toolkit targeting the Huawei Mate 40 Pro (`NOH-AN00` / `NOH-AN01`, Kirin 9000 / EMUI `11.0.0.192` / Android 10 / Linux `4.14.116`). It integrates a standalone Material Design 3 Android management client, a KernelSU-compatible loadable kernel module (LKM) built against the target kernel configuration, and Windows PowerShell host scripts over ADB. All runtime modifications reside strictly in volatile memory for a single boot cycle—rebooting restores the stock system state without unlocking the bootloader, flashing partitions, or altering Verified Boot status.

![Platform](https://img.shields.io/badge/platform-Android%2010%20(EMUI%2011)-blue)
![Device](https://img.shields.io/badge/device-HUAWEI%20NOH--AN00%20%2F%20NOH--AN01-cf0a2c)
![Kernel](https://img.shields.io/badge/kernel-4.14.116-orange)
![App](https://img.shields.io/badge/app-v4.3.0-success)
![Author](https://img.shields.io/badge/author-CoolApk%40HuyaObserver-395ba9)
![License](https://img.shields.io/badge/license-MIT-lightgrey)

> [!WARNING]
> **For security research and authorized test hardware only.** Runtime execution is sensitive to kernel concurrency timing and may trigger kernel panics, automatic reboots, or loss of unsaved data. Read [`DISCLAIMER.md`](DISCLAIMER.md) carefully before use. Verified exclusively on Huawei Mate 40 Pro (`NOH-AN00` / `NOH-AN01`, `EMUI 11.0.0.192`, kernel `4.14.116 #1 SMP PREEMPT Mon Nov 8 21:19:59 CST 2021`). Do not run on other device models or firmware builds.

---

## Key Components

| Component | Description |
|---|---|
| **Android Client (Recommended)** | `KirinSU.apk` (**KirinSU** `v4.3.0`, Material Design 3), standalone on-device deployment without a PC. Features bilingual English/Chinese UI switching, swipeable 4-tab navigation (Home / Modules / Terminal / Device) with M3 motion & loading animations, Light/Dark & 4 Material You color palettes, automatic target model (`NOH-AN00` / `NOH-AN01`) / system / kernel compatibility check with mismatch warnings, live 5-step exploit progress tracking, automatic clean-miss retry (up to 3 attempts) with same-boot poison guard (`POISON_SAME_BOOT`), KernelSU module toggles, Root Toolbox, quick command chips, diagnostic archive export, and top-bar About (with GitHub Release update checker) / Language / Power controls. |
| **KernelSU Mode** | Loads `kernelsu_noh.ko` compiled against the target `4.14.116` configuration (compatible with Clang CFI, `MODVERSIONS`, and `MODULE_SIG_FORCE`), paired with KernelSU Manager `v3.1.0` (build `32302`, UAPI v6) for full superuser and module management. Supports persistent allowlists across reboots (`.allowlist`), automated module activation (`ksud`, LSPosed, Zygisk Next), and soft reboots that preserve kernel state. |
| **Magisk-Compatible Mode** | Exposes a global `/system/bin/su` binary and `/data/adb` layout via a background Unix domain socket daemon and `overlayfs`. Provided as a userspace fallback without kernel-level module hooks. |
| **Host PowerShell Scripts** | `kit/1-体检.ps1` through `kit/9-收集日志.ps1`, automating read-only environment checks, stage-by-stage verification, mode deployment, remote command execution, and log collection over `adb`. |
| **Diagnostics & Logging** | Both the client's **Export** action and `9-收集日志.ps1` collect system properties, process states, module activation logs, `dmesg`, `logcat`, `pstore`, and artifact checksums into a single `noh_log_*.tgz` bundle. |
| **Source Code & Documentation** | Includes C sources (`kit/probe/`), LKM sources (`kit/ksu/src/`), Android client project (`kit/app/`), binary analysis scripts (`tools/`), architectural documentation [`docs/DESIGN.md`](docs/DESIGN.md), and target kernel parameters [`docs/TARGET.md`](docs/TARGET.md). |

---

## Getting Started

### Option 1: Android Client (Recommended)

1. Download `KirinSU.apk` from [Releases](../../releases) (or use [`kit/KirinSU.apk`](kit/KirinSU.apk) in the repository) and install it locally or via `adb install -r KirinSU.apk`.
2. Launch the app and keep the screen awake in the foreground (the client automatically follows your device language and can be switched between English and Simplified Chinese anytime via the top-bar globe icon). The Home dashboard automatically verifies target model (`NOH-AN00` / `NOH-AN01`), kernel (`Linux 4.14.116`), and firmware (`EMUI 11.0.0.192`) compatibility and displays a warning dialog if a mismatch is detected.
3. Keep the default **KernelSU Mode** selected and tap **Activate KernelSU Mode**, then wait approximately 15–45 seconds while tracking live 5-step progress.
   - Waiting at least 60 seconds after cold boot improves timing stability.
   - If a timing miss causes a kernel panic, the device will automatically reboot within 40–60 seconds; reopen the app after boot and run again.
   - Only one successful run is required per boot cycle. On a clean miss (`MISMATCH` / `stage5 FAIL`), the client automatically retries up to 3 attempts; if `POISON_SAME_BOOT` is reported, reboot the device manually before retrying.
4. Once activated, use the **Modules** tab to toggle `/data/adb/modules` entries or access the Root Toolbox, use the **Terminal** tab for quick diagnostic commands and log export, or open KernelSU Manager directly.
5. **Keep Resident Processes Alive**: Do not force-stop the client or kill the resident `stage5` process while active; releasing held kernel references will immediately trigger a reboot.
6. **Module Activation & Mode Switching**: After installing, updating, or toggling KernelSU modules (e.g., Zygisk Next, LSPosed, Device Faker), tap **Soft Reboot** in the client (or open the top-bar Power menu) to reload userspace and activate modules without losing kernel state. Perform a full reboot to switch modes or restore stock state.
7. **Client Upgrades**: Always reboot into an unactivated state before updating `KirinSU.apk`; installing over an active session terminates the app process and triggers a system reboot.

### Option 2: Windows PowerShell Scripts

Scripts are located under [`kit/`](kit/) (encoded in UTF-8 with BOM) and require Windows PowerShell 5.1 with `adb` in `PATH`. Before running, confirm the device appears in `adb devices` and has finished booting (`sys.boot_completed=1`; waiting at least 60 seconds after boot is recommended). Output reports are written to `kit/报告/`.

| Script | Purpose |
|---|---|
| `1-体检.ps1` | Read-only verification of device model, kernel fingerprint, and runtime environment |
| `2-扫描内核地址.ps1` / `3-阶段2-泄漏内核地址.ps1` | Read-only kernel virtual address scan and `mm_struct` side-channel verification |
| `4-阶段3-4-任意写验证.ps1` | Standalone verification script for Stage 3/4 primitives |
| `5-阶段1-定位内核基址.ps1` | Read-only KASLR slide calculation via `tracefs` events |
| `6-阶段6-临时root.ps1` + `7-运行root命令.ps1` | Deploy Magisk-compatible mode and execute commands via the background daemon |
| `8-内核SU模式.ps1` | End-to-end KernelSU mode deployment (LKM load, `/data/adb` setup, manager installation, module activation, and self-check) |
| `9-收集日志.ps1` | Automated diagnostic bundle collector (`报告/noh_log_<timestamp>.tgz`); falls back to unprivileged collection if root channels are unavailable |

### Option 3: Diagnostic Log Collection

- **Android Client**: Open the **Terminal** tab, tap **Export**, and select a save location (exports a full `.tgz` archive when active, or plain-text UI logs when inactive).
- **On-Device Shell** (when active): Run `/data/adb/su -c 'sh /data/local/tmp/noh_softreboot_log.sh'` and retrieve `/sdcard/Download/noh_log_*.tgz`.
- **PC Host**: Run `kit/9-收集日志.ps1` to pull `kit/报告/noh_log_*.tgz` for troubleshooting.

---

## Repository Layout

```text
NOH-AN01-TempRoot/
├─ README.md / README_CN.md / CHANGELOG.md / DISCLAIMER.md / CREDITS.md / LICENSE
├─ kit/                          # Distributable release toolkit
│  ├─ 1-体检.ps1 … 9-收集日志.ps1
│  ├─ 说明.md                    # Detailed Chinese manual and troubleshooting matrix
│  ├─ KirinSU.apk                # Prebuilt KirinSU Android client (v4.3.0, versionCode 19)
│  ├─ app/                       # Android client source code, manifest, resources, and build script
│  ├─ ksu/                       # KernelSU runtime assets, activation scripts, and LKM sources (src/)
│  ├─ probe/                     # Native C sources and static binaries for on-device execution
│  └─ dev/                       # Target kernel offset headers, configuration files, and kallsyms table
├─ docs/
│  ├─ DESIGN.md                  # System architecture and implementation details
│  ├─ TARGET.md                  # Verified NOH-AN00 / NOH-AN01 4.14.116 symbol offsets, struct layouts, and memory map
│  ├─ BUILDING.md                # Instructions for building the client, LKM, native binaries, and release archives
│  ├─ 5.10-方案对比评估.md       # Technical comparison & trade-off evaluation against Linux 5.10 approaches
│  ├─ noh_an01_4.14.116_target.conf
│  └─ images/icon.png            # KirinSU app icon reference (legacy logo.svg kept alongside)
├─ tools/                        # Repository validation, release packaging, and binary analysis scripts
│  ├─ config.txt / kgen_noh/     # Extracted target kernel config and generated headers for building kernelsu_noh.ko
│  └─ icon/                      # Mipmap icon generation utilities
└─ .github/                      # CI/Release workflows and Issue/PR templates
```

---

## Architecture Overview

The runtime stack consists of four layers:

1. **Strict Firmware Gatekeeper**: Validates model (`NOH-AN00` / `NOH-AN01`), firmware (`EMUI 11.0.0.192`), `uname -r` (`4.14.116`), build timestamp (`Mon Nov 8 21:19:59 CST 2021`), and kernel configuration invariants on startup, warning in the UI and aborting cleanly in native code on any mismatch (`CONFIG_PANIC_ON_OOPS=y`).
2. **Core Agent & Resident Daemon (`stage5`)**: Establishes a privileged runtime context and spawns a detached Unix domain socket command service (`/data/local/tmp/noh_root.sock`) while holding critical kernel-referenced pages in memory for the remainder of the boot session.
3. **Userspace Exposure (`nohsu` / `magisk_mount`)**: Provides a standard `su`-compatible CLI client and optional `overlayfs` mounting over `/system/bin` inside the `init` mount namespace.
4. **KernelSU LKM & Module Lifecycle (`kernelsu_noh.ko` / `noh_ksu_modules.sh`)**: Implements UAPI v6 management interfaces, lockless page-table walks for `sucompat` on cold COW pages, FBE-compatible `.allowlist` persistence using `init`'s session keyring, and multi-stage `ksud` / LSPosed / Zygisk Next activation with userspace soft-reboot support.

For complete stage-by-stage design notes, data structures, and concurrency tuning, see [`docs/DESIGN.md`](docs/DESIGN.md). For verified symbol addresses, Clang CFI thunk ranges, and struct member offsets, see [`docs/TARGET.md`](docs/TARGET.md), `kit/dev/target_pack.h`, and `docs/noh_an01_4.14.116_target.conf`.

---

## Building from Source

Full toolchain requirements and instructions are documented in [`docs/BUILDING.md`](docs/BUILDING.md):

- **Android Client**: Run `cd kit/app && bash build.sh` (requires JDK, Android SDK Build-Tools, and platform `android.jar`; automatically bundles assets from `../probe/` and `../ksu/` and signs with the test keystore, password `android`).
- **Native Binary (`stage5`)**: Run `zig cc -target aarch64-linux-musl -static -Os -pthread -o stage5 stage5.c` inside `kit/probe/`.
- **KernelSU LKM**: Run `kit/ksu/src/build_ksu.sh` (requires the Huawei `4.14.116` kernel source tree, generated headers in `tools/kgen_noh/`, `zig`, and `openssl`; see [`kit/ksu/src/README.md`](kit/ksu/src/README.md)).

---

## Notes & Known Limitations

- **Single-Boot Volatility**: All changes reset upon reboot, and `kernelsu_noh.ko` must be reloaded after every cold boot. Only one activation run is permitted per boot cycle.
- **Timing Sensitivity**: Heavy background load can still cause occasional race misses in the trigger stage, resulting in an automatic reboot (recovering in 40–60 seconds). Pre-trigger mismatches (`MISMATCH` / `stage5 FAIL`) exit cleanly without panicking the kernel; the client automatically retries up to 3 attempts per activation.
- **Same-Boot Retry Guard**: If a previous attempt left `ashmem_misc.fops` in an uncertain state (`POISON_SAME_BOOT` / `hijack state unconfirmed`), `stage5` records the current `boot_id` and refuses to run again in the same boot (exit code 12); the client prompts for a reboot, after which the marker is ignored automatically.
- **Resident Process Requirement**: Once activated, `stage5` and the background daemon must remain running. Do not `kill` these processes or force-stop the Android client; perform a full device reboot when switching modes.
- **Module Runtime Compatibility**: Enabling LSPosed for the first time under Huawei Maple `system_server` sets `persist.mygote.ss.disable=1` and requires one full reboot to switch to ART. Performing a **Soft Reboot** restarts userspace and closes the app UI while preserving kernel state; reopen the client afterward to resume management.
- **KernelSU Manager Version**: The bundled manager is `v3.1.0` (build `32302`), matching the module's UAPI v6 interface with working Superuser and Module tabs. Newer releases require UAPI v7, but **upstream KernelSU dropped support for Android 11 and below after v3.2.0**; this device runs Android 10, so the UAPI v7 upgrade / newer-manager adaptation is **deprecated and will not be pursued** (`kit/ksu/src/patch_kernelsu_manager.py` is kept for historical reference only).
- **Module WebUI Requirements**: WebUI screens in modules such as Device Faker require an updated system WebView (e.g., `com.huawei.webview 12.1.2.326`); the factory Chromium 78 build (`10.0.0.311`) renders a blank page.
- **Persistent `/data/adb` Permissions**: KernelSU mode sets `/data/adb` to `0711`, `/data/adb/ksu` to `0700`, and `/data/adb/su` to `0755` on `/data`, which does not interfere with Magisk-compatible mode.
- **SELinux Mode Switching**: Because the stock kernel disables `CONFIG_SECURITY_SELINUX_DEVELOP`, `setenforce` returns `EINVAL` and `getenforce` is hardcoded to `Enforcing`. KirinSU switches the effective mode via `policydb.permissive_map` and AVC cache flags in the background daemon (preserving client/shell control domains under `Enforcing`); refer to the client UI or `/data/local/tmp/.noh_selinux_state` for the active state.

See [`kit/说明.md`](kit/说明.md) for detailed status-code diagnostics.

---

## Releases & Checksums

GitHub Releases provide prepackaged archives (`NOH-AN01-Kit-<tag>.zip` and `.tar.gz`), the standalone client (`KirinSU-<tag>.apk`), and `SHA256SUMS.txt` (verify locally with `sha256sum -c SHA256SUMS.txt`).

Pushing a version tag triggers [`.github/workflows/release.yml`](.github/workflows/release.yml) to build and publish release artifacts automatically. To reproduce the release bundle locally:

```bash
python3 tools/make_release_zip.py --tag v4.3.0 --out dist
```

SHA-256 checksums for core `v4.3.0` artifacts:

```text
KirinSU.apk               bdb8e10bf088d4fd8aa58030d5da44c807295589d95197e4b12fec6f8d5bb2d6  (11,886,704 B)
probe/stage5              9f88e2c211258a29096a95ff45d780ae850f4d06676fe5cb89723723b17b8dab
ksu/kernelsu_noh.ko       dea7ccb36696cf3e7e42def830779b196d550ca755e77c12d9e7ac4c1e1edff6
ksu/noh_ksu_modules.sh    587f2bed35485fdb4fa3401d1738a8fdeac9cad6d3c331b02ede68de976261b2
ksu/noh_softreboot_log.sh 3717a75f0cce5cd3188ddc7fd3074f7129bbd79dcb31f3a3872093a9ca33b958
ksu/KernelSU_manager.apk  d17e753d06a0f2db4b6950c50ffa5f59c125ab2e57cf1feb9febb6fe861dc828  (7,911,818 B, v3.1.0 32302)
```

---

## Author & Credits

- **Author**: `CoolApk@HuyaObserver` ([GitHub Repository](https://github.com/RyanLeeZH-CN/NOH-AN01-TEMPROOT))
- **CVE-2026-43499 / GhostLock** public vulnerability research (Linux 5.10 reference implementation)
- **CDY-GhostLock-KernelSU** (Kirin Linux `4.14.116` port for `CDY-TN00`)
- **NOH-AN00-temp-root-magisk** (engineering and mount workflow reference for NOH series devices)
- **KernelSU** (GPL-3.0)

See [`CREDITS.md`](CREDITS.md) for detailed attribution and third-party notices. This repository contains only project-specific code and redistributable build artifacts, excluding upstream reference repositories.

## License

Original source code and documentation in this repository are licensed under the **MIT License** (see [`LICENSE`](LICENSE)). Bundled third-party components remain under their respective open-source licenses (see [`CREDITS.md`](CREDITS.md)). Please review [`DISCLAIMER.md`](DISCLAIMER.md) prior to use.
