#!/system/bin/sh
# Restore stock 11.0.0.192 system blocks and FEC parity region on /dev/block/sdd75 (BASE=512).
# Prefers bundled stock_blk_*.bin (falling back to stock_live_blk_*.bin) and restores
# fec_stock_192.bin when present. Removes /data/adb/noh unless KEEP_NOH=1.
# Usage (as root): PERMROOT_DIR=/data/local/tmp/permroot sh /data/local/tmp/permroot/rollback.sh
set -e
P="${PERMROOT_DIR:-$(dirname "$0")}"
DEV=/dev/block/sdd75
BASE=512
H() { sha256sum | cut -d' ' -f1; }
rdh() { dd if="$DEV" bs=4096 skip=$((BASE + $1)) count="$2" 2>/dev/null | H; }

echo "== rollback_fec192 $(date) =="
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

pick_src() {
  if [ -s "$P/stock_blk_$1.bin" ]; then
    echo "$P/stock_blk_$1.bin"
  elif [ -s "$P/stock_live_blk_$1.bin" ]; then
    echo "$P/stock_live_blk_$1.bin"
  else
    echo ""
  fi
}

F2=$(pick_src 2)
F47=$(pick_src 4_7)
F221532=$(pick_src 221532)
F223070=$(pick_src 223070)
F223489=$(pick_src 223489_570)
for f in "$F2" "$F47" "$F221532" "$F223070" "$F223489"; do
  [ -n "$f" ] || { echo "ERR: missing stock block file in $P"; exit 3; }
done

echo "restoring 89 stock system blocks..."
dd if="$F2" of="$DEV" bs=4096 seek=$((BASE + 2)) count=1 conv=notrunc 2>/dev/null
dd if="$F47" of="$DEV" bs=4096 seek=$((BASE + 4)) count=4 conv=notrunc 2>/dev/null
dd if="$F221532" of="$DEV" bs=4096 seek=$((BASE + 221532)) count=1 conv=notrunc 2>/dev/null
dd if="$F223070" of="$DEV" bs=4096 seek=$((BASE + 223070)) count=1 conv=notrunc 2>/dev/null
dd if="$F223489" of="$DEV" bs=4096 seek=$((BASE + 223489)) count=82 conv=notrunc 2>/dev/null

RESTORE_FEC=0
if [ -s "$P/fec_stock_192.bin" ]; then
  echo "restoring stock FEC parity region (28 MB)..."
  dd if="$P/fec_stock_192.bin" of="$DEV" bs=4096 seek=$((BASE + 867455)) count=6858 conv=notrunc 2>/dev/null
  RESTORE_FEC=1
else
  echo "WARN: $P/fec_stock_192.bin not found; FEC region left unchanged"
fi
sync

echo "verifying readback..."
S2=62a6061ae9e44ac63491bc9228a3c52ddc4633332231c5ee86a6922db8fbb955
S47=025aea77444237fcab4ad73e97df5a0083963149029618e4335121d1784d9fcf
S221532=d312548e4e0a1b1ddfe1da85e66ef29698de2862eac7f53afe1c578e261b65d6
S223070=3ec72c9884a76f05c1a2923e4880168c8f2d181a6205cb6cb1dfb34906bbccfe
S223489=70ae1d2507925b9051d33ec9d74c91ca2dbe081adb55a5e2de02516980220273
SFEC=2ea32b028989a9947bd739f1499d9f6432d9519f606417a31b961fb61c288b18

V2=$(rdh 2 1); V47=$(rdh 4 4); V221532=$(rdh 221532 1); V223070=$(rdh 223070 1); V223489=$(rdh 223489 82)
ok=1
[ "$V2" = "$S2" ] || { echo "BAD v2=$V2"; ok=0; }
[ "$V47" = "$S47" ] || { echo "BAD v47=$V47"; ok=0; }
[ "$V221532" = "$S221532" ] || { echo "BAD v221532=$V221532"; ok=0; }
[ "$V223070" = "$S223070" ] || { echo "BAD v223070=$V223070"; ok=0; }
[ "$V223489" = "$S223489" ] || { echo "BAD v223489=$V223489"; ok=0; }
if [ "$RESTORE_FEC" = "1" ]; then
  VFEC=$(dd if="$DEV" bs=4096 skip=$((BASE + 867455)) count=6858 2>/dev/null | H)
  echo "verify_fec=$VFEC"
  [ "$VFEC" = "$SFEC" ] || { echo "BAD fec=$VFEC"; ok=0; }
fi
if [ "$ok" != "1" ]; then echo "ROLLBACK_VERIFY_FAIL"; exit 4; fi

if [ "${KEEP_NOH:-0}" != "1" ]; then
  rm -rf /data/adb/noh 2>/dev/null || true
fi
sync
echo "ROLLBACK_VERIFY_OK"
