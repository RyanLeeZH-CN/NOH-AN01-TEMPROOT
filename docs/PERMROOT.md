# 永久 Root 技术规范（NOH-AN00 / NOH-AN01 · EMUI 11.0.0.192）

本文档整合了永久 Root（FEC 缺陷系统镜像 + Magisk 31.1 live-boot）的底层机制核验、89 块原地构造规范、启动引导链路、客户端交互流程、与临时 Root 的技术对比、风险边界及应急救援通道评估，作为本仓库内该路线的统一技术参考。

相关文档与资产：
- 总体架构与临时 Root 设计：[`DESIGN.md`](DESIGN.md)
- 目标内核偏移与结构体布局：[`TARGET.md`](TARGET.md)
- 源码与镜像构建指南：[`BUILDING.md`](BUILDING.md)
- 离线镜像构造脚本：[`../tools/permroot/`](../tools/permroot/)
- 设备端运行资产与校验值：[`../kit/permroot/README.md`](../kit/permroot/README.md)

---

## 1. 方案定位与适用基线

本方案面向华为 Mate 40 Pro（`NOH-AN00` / `NOH-AN01`，Kirin 9000 / Android 10 / Linux `4.14.116`），在 **Bootloader 锁定** 且 **`dm-verity` Enforcing** 状态下，通过最小化原地改写 `system` 分区 89 个 4K 数据块并清零 AVB FEC 纠错区，实现重启后由系统 `init` 自动引导 Magisk 31.1 live-boot 的持久化 Root 能力。

- **与临时 Root 的关系**：临时 Root（KernelSU 模式）驻留于单次开机内存，既可独立使用，也可作为首次写入永久 Root 的前置通道；永久 Root 生效后可随时通过客户端 **「恢复至原版系统」** 无损写回原厂 89 块与 28 MB 原厂 FEC 数据，形成「官方原版 ↔ 临时 Root ↔ 永久 Root」完整闭环。
- **固件适用基线**：仅适用于 `NOH-LGRP1-CHN 11.0.0.192`（内核 `4.14.116 #1 SMP PREEMPT Mon Nov 8 21:19:59 CST 2021`）。经对 2021-11-09 与 2022-05-18 两版官方 `11.0.0.192` 全量包的逐字节比对，其 `SUPER`（`system`）、`BOOT`、`VBMETA_SYSTEM` 与 `VBMETA` 载荷完全一致，因此本套块资产与哈希基线对 `NOH-AN00` 与 `NOH-AN01` 通用。
- **版本边界**：更早版本（如 `11.0.0.177`）的 EROFS 块布局与 `system` 哈希不同，不能直接使用本套 `11.0.0.192` 块文件；`11.0.0.177` 仅作为前期离线分析模板，其设计原理与 `11.0.0.192` 一致（且本方案未复刻 `177` 模板中破坏 `HwSystemManager.apk` 的 2 个无关块）。

---

## 2. 华为 `dm-verity` 与 AVB FEC 行为核验

### 2.1 分区与 device-mapper 拓扑

在 `11.0.0.192` 实机上，`system` 为动态分区 `super`（`/dev/block/sdd75`）内的第一个逻辑分区：

| 映射层 | 设备节点 | 几何参数 | 说明 |
|---|---|---|---|
| 物理 `super` LUN | `/dev/block/sdd75` | 逻辑扇区 512 B，总长 `0x1B4000000`（6,976 MiB） | `system` 起始于扇区 4096（2 MiB = `BASE=512` 个 4K 块），写入可绕过只读 `dm-0` |
| 线性映射 | `dm-0`（`system`） | 6,995,968 扇区 = **874,496** 个 4K 块（`0xD5800000`） | `[0, 860676)` 数据区；`[860676, 867455)` 哈希树（6,779 块）；`[867455, 874313)` FEC 奇偶区（6,858 块 = 28,090,368 B）；`@0xD5749000` AVB `vbmeta`；`@0xD57FFFC0` AVB footer |
| 校验映射 | `dm-5`（`system-verity`） | 6,885,408 扇区 = 860,676 个 4K 块 | SHA-1 哈希树，参数含 `restart_on_corruption`、`ignore_zero_blocks`、`fec_blocks 867455`、`fec_start 867455`、`fec_roots 2` |

EROFS 超级块参数：`magic = 0xE0F5E1E2`，`blkszbits = 12`（4096 B），`blocks = 589,212`，`root_nid = 46`，`feature_incompat = 0x1`（LZ4 0padding）。

### 2.2 内核源码与镜像反汇编结论

结合华为开源 4.14 内核 `drivers/md/{dm-verity-target.c,dm-verity-fec.c,dm-verity-avb.c,verity_handle_4.14.c}` 与实机内核反汇编（偏移均相对于 `_text = 0xffffff8008080000`）：

1. **`verity_handle_err`（`_text + 0xfb84c0`）**：
   - 当单次开机累计校验错误 `v->corrupted_errs >= 100`（`DM_VERITY_MAX_CORRUPTED_ERRS`）时直接返回 `1`（上层转换为 `-EIO` 导致读取失败）。
   - 在 100 次阈值以内，`DM_VERITY_MODE_RESTART` 分支依次调用 `oem_verity_handle_err()` 与 `dm_verity_avb_error_handler()`，原生的 `kernel_restart()` 已被注释移除，且末尾固定执行 `mov w0, wzr` 返回 `0`——内核记录错误日志与 `KOBJ_CHANGE` uevent 后，**继续放行并返回已读取的块数据**。
2. **`oem_verity_handle_err.cfi`（`_text + 0xfb8a88`）**：
   - 读写华为 NVE 持久化项 `VMODE`；当本设备首次出现 verity 错误且当前值为 `0` 时写入 `VMODE = 1`（每次开机每设备最多写一次），全部执行路径均固定返回 `0`。
3. **`dm_verity_avb_error_handler.cfi`（`_text + 0xfb5a64`）**：
   - 仅当 `androidboot.vbmeta.invalidate_on_error=yes` 且 `name_to_dev_t(androidboot.vbmeta.device)` 解析到有效设备节点时，才会把 `vbmeta` 头部改写为 `AVE0`。
   - 本机启动命令行中 `androidboot.vbmeta.device=PARTUUID=` 为空值，`name_to_dev_t` 恒返回 `0`，因此**不会破坏 `vbmeta` 分区**。
4. **必须清零 FEC 纠错区的原因**：
   - 本机 `RS(255, 253)`（`roots = 2`，`rounds = 3429`）FEC 奇偶区位于 `[867455, 874313)`，不在 SHA-1 哈希树覆盖范围内，清零 FEC 区本身不会增加 verity 报错次数。
   - 华为在 `dm-verity-fec.c` 中启用了纠错后哈希复验：若 FEC 区保留原厂数据，RS 解码会把修改后的块还原回原厂字节并通过复验，导致修改无法生效；将其全部清零后，解码固定返回 `-EILSEQ`，随后重读仍不匹配，方能进入 `verity_handle_err()` 的放行路径。

---

## 3. `system` 镜像 89 块原地改造规范（v3）

整体结构保持与原厂 `system_192_stock.img`（`0xD5800000` B，SHA-256 `08efd109…3bb0`）完全等长，**`vbmeta`（`@0xD5749000`，`root_hash = d5015b7769c7755c425fc14cdb26fe68ae596309`，`salt = 9f3a79b7f2bad5adb086bcb8cf37f991733f2696`）、SHA-1 哈希树与 AVB footer 均保持原厂未动**。数据区仅改写 5 段共 **89 个 4K 块**（在 100 次容错上限内保留 11 次余量）：

| 块区间（4K 块号） | 块数 | 目标对象 | 改动细节 |
|---|---:|---|---|
| `2` | 1 | `/init.rc` 元数据（NID 348，inode `@0x2b80`，索引 `@0x2bb8`） | 更新 `i_size`（37,774 → 37,856 B）、`compressed_blocks = 4` 与 40 B compacted 2B 压缩索引（`totalidx = 10`） |
| `4–7` | 4 | `/init.rc` 压缩数据（4 个 LZ4HC pcluster） | 在 `on post-fs-data` 的 `mkdir /data/per_boot 0700 system system` 后注入：`exec u:r:shell:s0 root shell -- /system/bin/sh -c "/data/adb/noh/boot.sh up"` |
| `221532` | 1 | `/system/etc/selinux` 内联目录项（偏移 `0xf19`） | 原地将 `plat_sepolicy_and_mapping.sha256` 末字节 `'6'` 改为 `'7'`（`sha257`），长度不变 |
| `223070` | 1 | `/system/etc/selinux/plat_sepolicy.cil` 元数据（NID 28553053，inode `@0x3675eba0`，索引 `@0x3675ec00`） | 更新 `i_size`（2,006,082 → 2,011,970 B）、`compressed_blocks = 82` 与 1,008 B compacted 索引（`totalidx = 492`） |
| `223489–223570` | 82 | `/system/etc/selinux/plat_sepolicy.cil` 压缩数据（82 个 LZ4HC pcluster） | 在 `(hwservice_manager (add)))\n;;* lme` 锚点后插入 5,888 B SELinux CIL 规则，经 LZ4HC level 12 重压缩仍严格落入原 82 块预算 |
| `867455–874312` | 6,858 | AVB FEC 纠错区（`0xD3C7F000`–`0xD5749000`） | 28,090,368 B 全部置零（不在哈希树覆盖范围内，不计入 89 块 verity 预算） |

### 3.1 触发开机编译定制 SELinux 策略的原理

`/system/bin/init` 在加载 SELinux 策略时会先尝试读取 `/system/etc/selinux/plat_sepolicy_and_mapping.sha256` 并与 `/vendor/etc/selinux/precompiled_sepolicy.plat_sepolicy_and_mapping.sha256` 比对。将目录项改为 `sha257` 后，读取失败使 `init` 放弃 `/vendor` 预编译策略，转而调用 `/system/bin/secilc -m -M true -G -N -c 30` 现场联合编译定制后的 `/system/etc/selinux/plat_sepolicy.cil`、`mapping/29.0.cil` 与 `/vendor/etc/selinux/{plat_pub_versioned,vendor_sepolicy}.cil`（无需修改 `vendor` 分区）。该编译命令已在 QEMU + 镜像原生 ARM64 `secilc` 环境下离线验证通过（退出码 `0`、无报错）。

### 3.2 内置 SELinux 策略增补（5,888 B）的必要性

live-boot 模式下 `magiskinit` 从不执行，常规由其注入的 `magisk_rules()` 规则默认缺失；若仅保留最小 27 行规则，Zygisk Next 注入 `init` 时经 `SCM_RIGHTS` 传递文件描述符会被 SELinux 拦截（缺少 `allow domain magisk (fd (use))`）并触发自禁用。同时，本机华为内核运行时执行 `magiskpolicy --live` 重载整份策略会在 `security_load_policy → policydb_destroy` 崩溃重启，因此全部规则均须在镜像构建期固化进 `plat_sepolicy.cil`（见 [`../tools/permroot/magisk_sepolicy_patch.cil`](../tools/permroot/magisk_sepolicy_patch.cil)）：

- 基础类型与域定义：`magisk`（`domain` / `appdomain` / `netdomain` / `mlstrustedsubject` / `typepermissive`）、`adbd` 与 `shell` 设为 `typepermissive`，定义 `magisk_file` 与 `magisk_log_file` 并授权应用域连接 `magisk` 套接字。
- `magisk_rules()` 等价项：`domain → magisk` 的 `fd use`、`sigchld`、`fifo_file`、`binder`；三大 `servicemanager` 访问 `magisk`；`domain → magisk_file / magisk_log_file` 全类文件权限；`{init, zygote, shell} → tmpfs file`；`init → magisk` 完整进程权限；`zygote` / `system_server` 的 `execmem` 与 `unmount`。
- 模块策略支持：Zygisk Next 所需 `zygote sys_chroot`、`unlabeled` 只读与 `unshare_lock_file`；LSPosed 所需 `lsposed_file` 及 `system_server → apk_data_file execute`（Android 10 策略中不存在的 `nsfs`、`memfd_file`、`process2` 类已剔除）。

### 3.3 EROFS v1 compacted 压缩索引编码要点

`/init.rc` 与 `plat_sepolicy.cil` 均采用 `advise = 1`（compacted 2B/4B 混合索引）与 LZ4 0padding 物理块（有效载荷靠块尾对齐、前导补零）。在构造索引时，每个 2B/4B pack 中非末位的 `NONHEAD` 项记录向后距离 `delta[0]`，而 **pack 末位的 `NONHEAD` 项必须记录向前距离 `delta[1]`（指向下一个 `HEAD` 或文件尾 `PLAIN` 锚点）**，否则 `fsck.erofs` 解压校验与内核 lookahead 会产生偏差。完整实现见 [`../tools/permroot/build_system_img.py`](../tools/permroot/build_system_img.py)。

---

## 4. 启动引导链路与设备端持久化布局

1. **持久化存储目录（`/data/adb/noh/`）**：为避免设备端清理 `/data/local/tmp` 导致启动钩子丢失，v3 方案将全部引导脚本、Magisk 31.1 payload 与启动日志部署于 `/data/adb/noh/`（属主 `0:0`，权限 `0755`，上下文 `u:object_r:adb_data_file:s0`）。
2. **`/data/adb/noh/boot.sh`**：
   - 记录启动入口上下文（实测 `uid=0`、`CapEff=0000007fffffffff`、`u:r:shell:s0`、`Seccomp=0`）至 `/data/adb/noh/boot.log`（权限 `0644`）。
   - 导出 `MAGISK_INIT_BOOT=1` 后，前台通过 `busybox timeout -k 5 180` 执行 `/data/adb/noh/magisk-adb/magisk_live_boot.sh up`（明确走 init 引导分支，在 `zygote` 启动前完成 `--daemon`、`--post-fs-data` 与 `--service`；若缺少该环境变量，上游脚本将走手动重启 `zygote` 的兼容分支）。
   - 同时以 `setsid` 派生后台 watcher：轮询等待 `sys.boot_completed=1`，执行 `magisk_live_boot.sh postboot`（触发 `magisk --boot-complete` 并持久化 `settings.zygisk=0` 让位 Zygisk Next），随后通过 `stat -c %u /data/user/0/<pkg>` 动态解析 `com.noh.root` 与 `com.topjohnwu.magisk` 的 UID，连同 `2000`（`shell`）与 `0`（`root`）一并写入 `magisk.db` 的 `policies` 表（Magisk v31 `SuPolicy` 枚举：`Query=0`、`Deny=1`、`Allow=2`、`Restrict=3`，预授权须写入 `2`）。
3. **运行期暴露**：`magiskd` 将 `/debug_ramdisk` 挂载为 tmpfs，并以 tmpfs 覆盖 `/vendor/bin` 暴露 `su → ./magisk`（位于系统默认 `PATH` 中，`/debug_ramdisk/su` 同样可用）；模块目录 `/data/adb/modules/` 在重启间完整保留，已实测兼容 Zygisk Next 1.5.3、LSPosed 与 Device Faker。

---

## 5. 客户端交互流程与块级校验机制

**KirinSU v5.0.0** 完整整合了临时 Root 与永久 Root 的全生命周期流转：

```text
官方原版（未 Root）
   │  点击「临时 Root」（KernelSU 模式）
   ▼
临时 Root 正在工作（stage5 socket 通道）
   │  点击「进行永久 Root」→ 确认 → 校验 192 与原厂块 → 写 89 块 + 清 FEC + 部署 /data/adb/noh → 回读校验 → 重启
   ▼
工作中 · 永久 Root（Magisk 31.1 live-boot，/vendor/bin/su 通道）
   │  点击「恢复至原版系统」→ 红色确认 → 写回原厂 89 块 + 28 MB 原厂 FEC → 回读校验 → 删 /data/adb/noh → 重启
   ▼
回到官方原版（未 Root，可再次使用「临时 Root」）
```

- **写前预检与写后复核**：`fec_install.sh` 与 `fec_restore.sh`（以及独立脚本 `kit/permroot/{apply,rollback}.sh`）均在写入前强制校验 `ro.build.display.id` 包含 `11.0.0.192`、`dm-0` 名称为 `system` 且长度为 `6995968` 扇区、当前 5 段块哈希严格匹配原厂或 v3 已知状态；写入并 `sync` 后重新读取所有目标块与 FEC 区核对 SHA-256，任一不一致立即返回非零退出码。

---

## 6. 永久 Root 与临时 Root 技术对比

| 维度 | 永久 Root（FEC 镜像 + Magisk 31.1 live-boot） | 临时 Root（KernelSU LKM 模式） |
|---|---|---|
| 持久性 | 重启后由 `/init.rc` 自动引导生效；可一键还原官方原版 | 单次开机有效，重启后完全恢复原状 |
| 启动时机 | `on post-fs-data` 早期阶段（`zygote` 启动前） | 开机完成后由用户手动激活（App 约 60–90 秒） |
| 是否依赖内核竞态 | 否（直接由 `init` 拉起，无重启竞态风险） | 是（高负载下偶发竞态触发自动重启，客户端支持干净未命中自动重试） |
| 系统分区改动 | 改写 `system` 89 个 4K 块并清零 FEC 区（`vbmeta` / 哈希树原厂） | 零分区改动 |
| SELinux 形态 | 仅 `magisk` / `shell` / `adbd` 等域宽容 + CIL 显式放行模块规则，其余域强制；客户端不可切换 | `permissive_map` 热换，客户端支持宽容 / 强制动态切换 |
| Root 与模块管理 | `magiskd` + `/vendor/bin/su` + **Magisk 管理器** | `kernelsu_noh.ko`（UAPI v6）+ `/data/adb/su` + **KernelSU 管理器 v3.1.0** |
| 常驻进程要求 | `magiskd` 独立常驻；被终止后重启恢复 | `stage5` 常驻持有内核引用页，生效期间严禁强杀 |

---

## 7. 风险边界、运行约束与应急救援通道

### 7.1 核心约束与故障处理

1. **块预算红线**：当前 89 块距离 `verity_handle_err` 的 100 次上限仅余 11 次额度，**切勿向 `system` 分区追加任何其他改动块**。
2. **禁止运行时重载 SELinux 策略**：请勿在设备端执行 `magiskpolicy --live`（会导致内核在 `policydb_destroy` 崩溃重启）。
3. **写入防中断**：执行「进行永久 Root」或「恢复至原版系统」前请保持电量充足，避免中途断电或强制重启。
4. **NVE 持久记录**：首次触发 `dm-verity` 错误时内核会向 NVE 写入 `VMODE=1`（持久化）；且由于内核未启用 `CONFIG_SECURITY_SELINUX_DEVELOP`，`getenforce` 始终输出 `Enforcing`。
5. **Zygisk Next 异常自愈**：若模块注入偶发失败，Zygisk Next 会写入 `.abort_msg` 并自动禁用自身；在终端执行 `rm -f /data/adb/zygisksu/.abort_msg /data/adb/zygisksu/.injecting /data/adb/modules/zygisksu/disable` 后重启即可恢复。

### 7.2 应急救援通道评估

由于永久 Root 仅触及 `system` 分区的 89 个数据块与 FEC 区，**`boot`、`recovery`、`erecovery`、`vbmeta`、`rrecord`、`misc` 与引导链分区均保持原厂完好**。若因意外断电导致无法正常开机，设备具备以下独立于 `system` 分区的原厂救援链路：

| 救援通道 | 是否依赖 `system` | 触发条件 | 前提与注意事项 |
|---|---|---|---|
| **内核 `hwbootfail` 自动兜底** | 否 | 连续启动失败达到阈值（上层失败 ≥ 5 次，第 3–4 次先经 BOPD 阶段；底层失败 ≥ 3 次） | 目标内核已启用 `CONFIG_BOOT_DETECTOR` 与 `CONFIG_BOOT_RECOVERY`（cmdline 开启 `boot_detector_enable=1`、`boot_recovery_enable=1`），达到阈值后自动向 `rrecord` 写入 `boot-erecovery` |
| **原厂 eRecovery 在线恢复** | 否 | `hwbootfail` 自动进入、Recovery 菜单选择「eRecovery 模式」或物理按键触发 | 需连接 Wi-Fi 且依赖华为云端固件分发服务，恢复过程可能清除用户数据或升级至更高系统版本 |
| **原厂 Recovery 本地 / OTG 升级** | 否 | 物理按键进入 Recovery 后选择存储卡 / OTG 升级 | 仅校验通过华为官方签名的全量 `dload` 升级包（散落 raw 分区镜像不可直接用于本地升级） |
| **HiSuite USB 系统修复** | 否 | 按键加 USB 连接进入 `VolUsbUpdate` 模式 | 依赖 PC 端 HiSuite 客户端、驱动及官方在线固件下载服务 |
| `fastboot flash` | — | — | **不可用**（Bootloader 处于锁定状态，拒绝刷写未签名镜像） |

---

## 8. 离线镜像构建与校验基准

仓库内 [`../tools/permroot/`](../tools/permroot/) 已收录完整的离线复现脚本，无需依赖外部私有工作区即可基于官方 `11.0.0.192` 原厂 `system` 镜像重建全部产物（构建命令详见 [`BUILDING.md`](BUILDING.md) §4）：

| 产物 | 大小（字节） | SHA-256 |
|---|---:|---|
| 官方原厂 `system_192_stock.img`（输入基准） | 3,581,935,616 | `08efd10965df0e7b5211b0d2a0f85861ff155a0fc2f6b2e9d2559ba4ae2b3bb0` |
| 定制策略 `plat_sepolicy_v2.cil`（`build_cil.py` 输出） | 2,011,970 | `1674f16268a990f17fd5dab9e262e5310f588d4ed46b5a6218efc1e4ab9d0fbe` |
| 定制系统镜像 v3（`build_system_img.py` 输出） | 3,581,935,616 | `d6436b70ef4703dbafa064568c526ceeb33c3b60b0b20cdd545d56e13f1221b5` |
| 原厂 FEC 纠错区 `fec_stock_192.bin` | 28,090,368 | `2ea32b028989a9947bd739f1499d9f6432d9519f606417a31b961fb61c288b18` |

全部 5 段定制块与原厂块文件的详细 SHA-256 见 [`../kit/permroot/README.md`](../kit/permroot/README.md)。
