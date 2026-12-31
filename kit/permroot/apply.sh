#!/system/bin/sh
# Apply 11.0.0.192 FEC-defect modifications (v3) to the system slice of /dev/block/sdd75.
# dm-0 ("system") is a read-only linear target over sdd75 starting at sector 4096
# (= 2 MiB = 512 x 4K blocks), so the raw LUN is written at block offset BASE=512.
# Usage (as root): PERMROOT_DIR=/data/local/tmp/permroot sh /data/local/tmp/permroot/apply.sh
set -e
P="${PERMROOT_DIR:-$(dirname "$0")}"
DEV=/dev/block/sdd75
BASE=512
R=/data/adb/noh
H() { sha256sum | cut -d' ' -f1; }
rdh() { dd if="$DEV" bs=4096 skip=$((BASE + $1)) count="$2" 2>/dev/null | H; }

echo "== apply_fec192 $(date) =="
DID=$(getprop ro.build.display.id 2>/dev/null)
echo "display.id=$DID"
case "$DID" in *11.0.0.192*) ;; *) echo "ERR: target firmware 11.0.0.192 required"; exit 1;; esac

DN=$(cat /sys/block/dm-0/dm/name 2>/dev/null)
DSZ=$(cat /sys/block/dm-0/size 2>/dev/null)
echo "dm-0 name=$DN size=$DSZ"
[ "$DN" = "system" ] || { echo "ERR: dm-0 is not system"; exit 2; }
[ "$DSZ" = "6995968" ] || { echo "ERR: unexpected dm-0 size"; exit 2; }
RO=$(cat /sys/dev/block/259:59/ro 2>/dev/null)
echo "sdd75 ro=$RO"
[ "$RO" = "0" ] || { echo "ERR: sdd75 is read-only"; exit 2; }

S2=62a6061ae9e44ac63491bc9228a3c52ddc4633332231c5ee86a6922db8fbb955
S47=025aea77444237fcab4ad73e97df5a0083963149029618e4335121d1784d9fcf
S221532=d312548e4e0a1b1ddfe1da85e66ef29698de2862eac7f53afe1c578e261b65d6
S223070=3ec72c9884a76f05c1a2923e4880168c8f2d181a6205cb6cb1dfb34906bbccfe
S223489=70ae1d2507925b9051d33ec9d74c91ca2dbe081adb55a5e2de02516980220273

M2=e0273c25046f8f1e3fcf9d4ea34ffbadbaab4da13ff4edb29f30d9aa481f4235
M47=290b0fa661bce92d7acdd48e17a8b738f3324bb0584d6717ba29216057358b00
M221532=19107f97d6c2ac4a4a7fc3d9341b398c16952040daab291349e164d78457f540
M223070=78b6824fe5264e5f7a545ef1b07acfdd029d0d34a48d418ccc624cf5b2fa89c7
M223489=c60b709328f221661325864ed18ef340b82aaf669c1562cad918d24dc7dd6e93
ZFEC=74c577efcfbecf75a4c8ef7bf55f1edfa93f163d414de0565420dc42ac93aaa2

CUR2=$(rdh 2 1); CUR47=$(rdh 4 4); CUR221532=$(rdh 221532 1); CUR223070=$(rdh 223070 1); CUR223489=$(rdh 223489 82)
echo "cur: b2=$CUR2 b4_7=$CUR47 b221532=$CUR221532 b223070=$CUR223070 b223489=$CUR223489"

STOCK_OK=0
MOD_OK=0
if [ "$CUR2" = "$S2" ] && [ "$CUR47" = "$S47" ] && [ "$CUR221532" = "$S221532" ] && [ "$CUR223070" = "$S223070" ] && [ "$CUR223489" = "$S223489" ]; then
  STOCK_OK=1
fi
if [ "$CUR2" = "$M2" ] && [ "$CUR47" = "$M47" ] && [ "$CUR221532" = "$M221532" ] && [ "$CUR223070" = "$M223070" ] && [ "$CUR223489" = "$M223489" ]; then
  MOD_OK=1
fi

if [ "$STOCK_OK" = "1" ]; then
  for f in blk_2.bin blk_4_7.bin blk_221532.bin blk_223070.bin blk_223489_570.bin; do
    [ -s "$P/$f" ] || { echo "ERR: missing $P/$f"; exit 3; }
  done
  echo "backing up live stock blocks..."
  dd if="$DEV" bs=4096 skip=$((BASE + 2)) count=1 of="$P/stock_live_blk_2.bin" 2>/dev/null
  dd if="$DEV" bs=4096 skip=$((BASE + 4)) count=4 of="$P/stock_live_blk_4_7.bin" 2>/dev/null
  dd if="$DEV" bs=4096 skip=$((BASE + 221532)) count=1 of="$P/stock_live_blk_221532.bin" 2>/dev/null
  dd if="$DEV" bs=4096 skip=$((BASE + 223070)) count=1 of="$P/stock_live_blk_223070.bin" 2>/dev/null
  dd if="$DEV" bs=4096 skip=$((BASE + 223489)) count=82 of="$P/stock_live_blk_223489_570.bin" 2>/dev/null
  sync

  echo "writing 89 modified blocks..."
  dd if="$P/blk_2.bin" of="$DEV" bs=4096 seek=$((BASE + 2)) count=1 conv=notrunc 2>/dev/null
  dd if="$P/blk_4_7.bin" of="$DEV" bs=4096 seek=$((BASE + 4)) count=4 conv=notrunc 2>/dev/null
  dd if="$P/blk_221532.bin" of="$DEV" bs=4096 seek=$((BASE + 221532)) count=1 conv=notrunc 2>/dev/null
  dd if="$P/blk_223070.bin" of="$DEV" bs=4096 seek=$((BASE + 223070)) count=1 conv=notrunc 2>/dev/null
  dd if="$P/blk_223489_570.bin" of="$DEV" bs=4096 seek=$((BASE + 223489)) count=82 conv=notrunc 2>/dev/null
  echo "zeroing FEC parity region (blocks 867455..874312, 6858 blocks)..."
  dd if=/dev/zero of="$DEV" bs=4096 seek=$((BASE + 867455)) count=6858 conv=notrunc 2>/dev/null
  sync

  echo "verifying readback..."
  V2=$(rdh 2 1); V47=$(rdh 4 4); V221532=$(rdh 221532 1); V223070=$(rdh 223070 1); V223489=$(rdh 223489 82)
  VFEC=$(dd if="$DEV" bs=4096 skip=$((BASE + 867455)) count=6858 2>/dev/null | H)
  ok=1
  [ "$V2" = "$M2" ] || { echo "BAD v2=$V2"; ok=0; }
  [ "$V47" = "$M47" ] || { echo "BAD v47=$V47"; ok=0; }
  [ "$V221532" = "$M221532" ] || { echo "BAD v221532=$V221532"; ok=0; }
  [ "$V223070" = "$M223070" ] || { echo "BAD v223070=$V223070"; ok=0; }
  [ "$V223489" = "$M223489" ] || { echo "BAD v223489=$V223489"; ok=0; }
  [ "$VFEC" = "$ZFEC" ] || { echo "BAD fec=$VFEC"; ok=0; }
  echo "verify: b2=$V2 b4_7=$V47 b221532=$V221532 b223070=$V223070 b223489=$V223489 fec=$VFEC"
  if [ "$ok" != "1" ]; then echo "APPLY_VERIFY_FAIL"; exit 4; fi
elif [ "$MOD_OK" = "1" ]; then
  echo "system blocks already match v3; skipping block write"
else
  echo "ERR: current system blocks match neither stock 192 nor v3; abort"; exit 3
fi

if [ -s "$P/boot.sh" ] && [ -s "$P/magisk_live_boot.sh" ] && [ -s "$P/magisk" ]; then
  echo "deploying $R payload..."
  mkdir -p "$R/magisk-adb/assets"
  cp -f "$P/boot.sh" "$R/boot.sh"
  cp -f "$P/magisk_live_boot.sh" "$R/magisk-adb/magisk_live_boot.sh"
  for b in magisk magisk32 magiskboot magiskinit magiskpolicy busybox; do
    [ -s "$P/$b" ] && cp -f "$P/$b" "$R/magisk-adb/$b"
  done
  for s in addon.d.sh app_functions.sh boot_patch.sh module_installer.sh uninstaller.sh util_functions.sh; do
    [ -s "$P/$s" ] && cp -f "$P/$s" "$R/magisk-adb/assets/$s"
  done
  chown -R 0:0 "$R"
  chmod 755 "$R" "$R/magisk-adb" "$R/magisk-adb/assets" "$R/boot.sh" "$R/magisk-adb/magisk_live_boot.sh"
  chmod 755 "$R/magisk-adb/assets"/*.sh "$R/magisk-adb/magisk" "$R/magisk-adb/magisk32" "$R/magisk-adb/magiskboot" "$R/magisk-adb/magiskinit" "$R/magisk-adb/magiskpolicy" "$R/magisk-adb/busybox" 2>/dev/null || true
  chcon -R u:object_r:adb_data_file:s0 "$R" 2>/dev/null || true
  sync
elif [ ! -s "$R/boot.sh" ]; then
  echo "WARN: $R/boot.sh not found; deploy boot.sh and Magisk payload before rebooting"
fi

echo "APPLY_VERIFY_OK"
