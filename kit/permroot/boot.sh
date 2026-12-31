#!/system/bin/sh
# 192 FEC-defect v3 boot hook entry — MAGISK live-boot mode (Magisk 31.1 payload).
# Referenced by the modified /init.rc exec line in `on post-fs-data`:
#   exec u:r:shell:s0 root shell -- /system/bin/sh -c "/data/adb/noh/boot.sh up"
# Runs as uid0 (u:r:shell:s0, permissive via patched plat_sepolicy.cil).
#
# 布局（全部在持久分区 /data/adb/noh，不会被“清 /data/local/tmp”弄丢）：
#   /data/adb/noh/boot.sh            本文件（hook 入口，包装上游 Magisk live-boot 脚本）
#   /data/adb/noh/magisk-adb/        Magisk 31.1 payload + 上游 magisk_live_boot.sh（PERSIST_DIR 已改到此）
#   /data/adb/noh/boot.log           运行日志（chmod 0644）
#
# 说明：
#  - init.rc 的 exec 行没带 MAGISK_INIT_BOOT=1，这里补上后 exec 上游脚本的 `up`（busybox timeout 180s 兜底）。
#  - 起一个 setsid 的 post-boot watcher：等 sys.boot_completed=1 → 上游 `postboot`
#    （magisk --boot-complete + 持久化 zygisk=0）→ 往 magisk.db 写 su 预授权（shell/com.noh.root/MagiskApp/uid0）
#    → 输出诊断（magisk -v、policies、su 自检）。
#  - 首次启动前由安装脚本把 payload 放好（本脚本不做自举）。

ROOT=/data/adb/noh
LOG=$ROOT/boot.log
PAYLOAD=$ROOT/magisk-adb
{
  echo "==== hook_entry(magisk/v3) $(date) argc=$# arg1=$1 ===="
  id 2>&1
  grep -E '^(Uid|Gid|Cap|NoNewPrivs|Seccomp)' /proc/self/status 2>&1
  printf 'ctx='; cat /proc/self/attr/current 2>/dev/null; echo
} >> "$LOG" 2>&1
chmod 0644 "$LOG" 2>/dev/null

export PATH=$PAYLOAD:$ROOT:/sbin:/system/bin:/system/xbin:/vendor/bin:/product/bin
export MAGISK_INIT_BOOT=1

# 1) post-boot watcher (detached): wait boot_completed -> postboot + su policy pre-grant + diag
( setsid /system/bin/sh -c '
  BB=/data/adb/noh/magisk-adb/busybox
  M=/debug_ramdisk/magisk
  n=0
  while [ "$(getprop sys.boot_completed 2>/dev/null)" != "1" ] && [ $n -lt 300 ]; do sleep 1; n=$((n+1)); done
  sleep 3
  export MAGISKTMP=/debug_ramdisk
  export PATH=/data/adb/noh/magisk-adb:/data/adb/noh:/sbin:/system/bin:/system/xbin:/vendor/bin:/product/bin
  echo "== postboot watcher trigger $(date) boot_completed=$(getprop sys.boot_completed 2>/dev/null) =="
  /system/bin/sh /data/adb/noh/magisk-adb/magisk_live_boot.sh postboot
  echo "== diag: magisk -v =="; "$M" -v 2>&1
  echo "== diag: policies BEFORE =="; "$M" --sqlite "SELECT uid,policy,until,logging,notification FROM policies;" 2>&1
  # su 预授权：2000=shell, 0=root, 另动态取 com.noh.root / com.topjohnwu.magisk 的 uid（重装后 uid 可能变化）
  UIDS="2000 0"
  for pkg in com.noh.root com.topjohnwu.magisk; do
    u=$(stat -c %u /data/user/0/$pkg 2>/dev/null)
    if [ -n "$u" ] && [ "$u" -eq "$u" ] 2>/dev/null; then UIDS="$UIDS $u"; fi
  done
  for u in $UIDS; do
    "$M" --sqlite "INSERT OR IGNORE INTO policies (uid,policy,until,logging,notification) VALUES($u,2,0,1,1); UPDATE policies SET policy=2,until=0 WHERE uid=$u;" 2>&1
  done
  echo "== diag: policies AFTER =="; "$M" --sqlite "SELECT uid,policy,until,logging,notification FROM policies;" 2>&1
  echo "== diag: su test (uid2000 caller) =="; "$BB" timeout -k 2 15 "$BB" setuidgid 2000 /debug_ramdisk/su -c "id" 2>&1; echo "rc=$?"
  echo "== diag: ps =="; ps -A -o PID,PPID,USER,NAME 2>/dev/null | grep -E "magisk|zygisk|lspd|zygote"
  echo "== diag: /debug_ramdisk =="; ls -la /debug_ramdisk 2>&1
  echo "== watcher done $(date) =="
' </dev/null >> "$LOG" 2>&1 & )

# 2) foreground: upstream Magisk live-boot `up` in init-boot mode
exec "$PAYLOAD/busybox" timeout -k 5 180 /system/bin/sh "$PAYLOAD/magisk_live_boot.sh" up >> "$LOG" 2>&1
