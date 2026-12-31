# 永久 Root 资产包（`kit/permroot/`）

本目录存放面向华为 Mate 40 Pro（`NOH-AN00` / `NOH-AN01`，`EMUI 11.0.0.192` / Android 10 / Linux `4.14.116`）的永久 Root 运行期资产与系统块文件，用于客户端内嵌打包（`kit/app/build.sh` 将本目录文件归集至 `assets/fec/`）及 PC 端手动部署、校验与原版还原。

完整架构原理解析、块映射、风险边界及应急救援通道评估见 [`docs/PERMROOT.md`](../../docs/PERMROOT.md)。

> **固件适用性**：经逐字节比对，`NOH-AN00` 与 `NOH-AN01` 的两版官方 `11.0.0.192` 全量包（2021-11-09 与 2022-05-18 构建）其 `SUPER`（`system`）、`BOOT`、`VBMETA_SYSTEM` 与 `VBMETA` 载荷完全一致，本目录资产对两款机型通用。

---

## 文件清单

| 文件 | 说明 |
|---|---|
| `boot.sh` | 开机启动钩子入口（部署至 `/data/adb/noh/boot.sh`，由定制 `/init.rc` 的 `on post-fs-data` 段调用）。负责注入 `MAGISK_INIT_BOOT=1` 后执行 `magisk_live_boot.sh up`，并派生后台 `setsid` 守护进程在 `sys.boot_completed=1` 后执行 `postboot` 与动态 UID 预授权（`shell`、`com.noh.root`、`com.topjohnwu.magisk`）。 |
| `magisk_live_boot.sh` | 改编自上游 `FEC_defect-System-Install_Magisk` 的 Magisk live-boot 引导脚本，已将 `PERSIST_DIR` 定向至 `/data/adb/noh/magisk-adb`。 |
| `magisk` / `magisk32` / `magiskboot` / `magiskinit` / `magiskpolicy` / `busybox` | Magisk 31.1 官方核心二进制（GPL-3.0，详见 [`CREDITS.md`](../../CREDITS.md)）。 |
| `addon.d.sh` / `app_functions.sh` / `boot_patch.sh` / `module_installer.sh` / `uninstaller.sh` / `util_functions.sh` | Magisk 31.1 官方运行期辅助脚本。 |
| `blk_2.bin` / `blk_4_7.bin` / `blk_221532.bin` / `blk_223070.bin` / `blk_223489_570.bin` | 定制 `11.0.0.192` v3 系统块（共 89 个 4K 块）：块 `2` 与 `4–7` 为 `/init.rc` 元数据与压缩块；块 `221532` 将 `plat_sepolicy_and_mapping.sha256` 改名为 `sha257`；块 `223070` 与 `223489–223570` 为增补 Magisk / Zygisk Next / LSPosed 规则后的 `plat_sepolicy.cil` 元数据与 82 个压缩块。 |
| `stock_blk_*.bin` | 与上述位置一一对应的原厂 89 个 4K 块（用于还原原版系统）。 |
| `fec_stock_192.bin` | 原厂 FEC 纠错区数据（28,090,368 B，位于系统镜像偏移 `0xD3C7F000`，用于完整还原原版系统）。 |
| `apply.sh` | 设备端写入脚本：校验 `11.0.0.192` 与 `dm-0` 参数 → 备份现场块 → 向 `/dev/block/sdd75`（`BASE=512`）写入 89 个定制块并清零 FEC 区 → 回读校验全部 SHA-256 → 自动部署 `/data/adb/noh`。 |
| `rollback.sh` | 设备端还原脚本：校验设备基线 → 优先使用 `stock_blk_*.bin`（兼容回退 `stock_live_blk_*.bin`）写回原厂 89 块并恢复 `fec_stock_192.bin` → 回读校验全部 SHA-256 → 清理 `/data/adb/noh`（设置 `KEEP_NOH=1` 可保留）。 |
| `manifest.txt` | 5 段定制块文件的偏移、块数与期望 SHA-256 清单。 |

---

## 手动部署与还原（通常直接使用 KirinSU 客户端按钮即可）

在设备已具备高权限（临时 Root 或永久 Root）的前提下，可通过 `adb` 手动执行：

```sh
# 1) 推送资产目录至设备
adb push kit/permroot /data/local/tmp/permroot

# 2) 安装永久 Root（自动校验原厂块、写入 89 块、清零 FEC 区并部署 /data/adb/noh）
adb shell su -c 'PERMROOT_DIR=/data/local/tmp/permroot sh /data/local/tmp/permroot/apply.sh'

# 3) 重启使永久 Root 生效
adb reboot
```

手动完整还原至官方原版系统：

```sh
adb shell su -c 'PERMROOT_DIR=/data/local/tmp/permroot sh /data/local/tmp/permroot/rollback.sh'
adb reboot
```

---

## 文件校验值（SHA-256）

```text
boot.sh                  9a62693e8d7a657498c9debf2576a144d8e2ed506fbd21a25d8ee359bd49c2fb
magisk_live_boot.sh      d977c02e3c3fa6a8ab44159ba8f58a4d120478beb2ebd9387c13dbda7071bafa
magisk                   fb0ba1b1f3472d34b8ae21edd3a69c2a44f46a3a7c34e85e37c6b2b57d22b9ec
magisk32                 57cf128467ded9eb57b6623b38ffc82171580f55424f7b7bc11478c410a5d8a9
magiskboot               97e9ec75731103d31c9e1effca7a50c6444309ce8f78c2ec27e9fe721da4bb54
magiskinit               c0c7cc1c8e1afb92bff602164f6aa1bb4103f5028d076216d8bef48496e2f4dc
magiskpolicy             83725b7c452c1d441acd851daaf1dffd15ef06d7b8dabac8a1215801d2b40796
busybox                  4d60ab3f5a59ebb2ca863f2f514e6924401b581e9b64f602665c008177626651
blk_2.bin                e0273c25046f8f1e3fcf9d4ea34ffbadbaab4da13ff4edb29f30d9aa481f4235
blk_4_7.bin              290b0fa661bce92d7acdd48e17a8b738f3324bb0584d6717ba29216057358b00
blk_221532.bin           19107f97d6c2ac4a4a7fc3d9341b398c16952040daab291349e164d78457f540
blk_223070.bin           78b6824fe5264e5f7a545ef1b07acfdd029d0d34a48d418ccc624cf5b2fa89c7
blk_223489_570.bin       c60b709328f221661325864ed18ef340b82aaf669c1562cad918d24dc7dd6e93
stock_blk_2.bin          62a6061ae9e44ac63491bc9228a3c52ddc4633332231c5ee86a6922db8fbb955
stock_blk_4_7.bin        025aea77444237fcab4ad73e97df5a0083963149029618e4335121d1784d9fcf
stock_blk_221532.bin     d312548e4e0a1b1ddfe1da85e66ef29698de2862eac7f53afe1c578e261b65d6
stock_blk_223070.bin     3ec72c9884a76f05c1a2923e4880168c8f2d181a6205cb6cb1dfb34906bbccfe
stock_blk_223489_570.bin 70ae1d2507925b9051d33ec9d74c91ca2dbe081adb55a5e2de02516980220273
fec_stock_192.bin        2ea32b028989a9947bd739f1499d9f6432d9519f606417a31b961fb61c288b18
```

---

## 风险提示

- 本目录操作涉及直接写入 `system` 所在物理块设备（`/dev/block/sdd75`），执行前请确保电量充足并避免任何断电或中断。
- 单次开机 `dm-verity` 容错上限为 100 次（本方案已占用 89 块），切勿叠加额外系统分区改动；首次报错会向 NVE 写入持久标记 `VMODE=1`。
- 完整免责条款与应急救援通道详见 [`DISCLAIMER.md`](../../DISCLAIMER.md) 与 [`docs/PERMROOT.md`](../../docs/PERMROOT.md) §7。
