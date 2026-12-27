#!/system/bin/sh
# NOH-AN01 软重启失效 —— 设备端日志采集器（必须以 root 运行）
#
# 用法（KernelSU 模式，adb 或手机终端 root 均可）：
#   /data/adb/su -c 'sh /data/local/tmp/noh_softreboot_log.sh'
#   或 stage5 的 root 服务：/data/local/tmp/nohsu -c 'sh /data/local/tmp/noh_softreboot_log.sh'
#
# 产物：
#   /data/local/tmp/noh_log_<时间>.tgz      （PC 用 adb pull 取回）
#   /sdcard/Download/noh_log_<时间>.tgz     （手机端可直接分享，如 MT管理器/聊天软件）
# 只读采集，不修改系统状态；唯一写入：/data/local/tmp/.noh_last_boot_id 与日志文件。
#
# 重要：出现软重启失效后请【先采集，再重启手机 / 再重跑 8-内核SU模式.ps1】。
#       重跑脚本 8 会删除 /data/local/tmp/.ksumod.out（本次软重启的关键输出），
#       硬重启会清空 logcat/dmesg 现场。

exec </dev/null
PATH=/system/bin:/system/xbin:/vendor/bin:/sbin:/product/bin:/data/local/tmp:/data/adb/ksu/bin
export PATH

# 尽量不让 logcat/dumpsys 卡死整个采集（本机 logd 偶发阻塞时自动超时跳过）
tmo() {
  _secs="$1"; shift
  if command -v timeout >/dev/null 2>&1; then timeout "$_secs" "$@"; else "$@"; fi
}

TS="$(date +%Y%m%d_%H%M%S 2>/dev/null || date +%s 2>/dev/null || echo unknown)"
NOW="$(date +%s 2>/dev/null || echo 0)"
UP="$(cut -d. -f1 /proc/uptime 2>/dev/null || echo 0)"
BOOT_ID="$(cat /proc/sys/kernel/random/boot_id 2>/dev/null)"
SERIAL="$(getprop ro.serialno 2>/dev/null)"
OUT="/data/local/tmp/noh_log_$TS"
TMPTGZ="/data/local/tmp/noh_log_$TS.tgz"
SDTGZ=""

rm -rf "$OUT"
mkdir -p "$OUT" || { echo "COLLECT_FAILED: 无法创建 $OUT"; exit 1; }

# ---- 开机身份判断（区分「软重启后」还是「硬重启后现场已丢」）----
BOOTEPOCH=$((NOW - UP))
PREV_BOOT="$(cat /data/local/tmp/.noh_last_boot_id 2>/dev/null)"
if [ -z "$PREV_BOOT" ]; then
  BOOT_COMPARE=unknown_first_collect
elif [ "$PREV_BOOT" = "$BOOT_ID" ]; then
  BOOT_COMPARE=same_boot_no_cold_reboot_since_last_collect
else
  BOOT_COMPARE=different_boot_COLD_REBOOT_happened
fi

# ---- .ksumod.out 是否本次开机写入（软重启不改变 boot_epoch，所以软重启后仍算本次开机）----
KMT="$(stat -c %Y /data/local/tmp/.ksumod.out 2>/dev/null)"
KSUMOD_NEW=missing
if [ -n "$KMT" ]; then
  if [ "$KMT" -ge "$BOOTEPOCH" ]; then
    KSUMOD_NEW=yes_written_in_this_boot_session
  else
    KSUMOD_NEW=no_STALE_before_current_boot
  fi
fi

# ---- 00 元信息 ----
{
  echo "# NOH soft-reboot diagnostic snapshot"
  echo "collect_time=$(date '+%Y-%m-%d %H:%M:%S %z' 2>/dev/null)"
  echo "collect_epoch=$NOW"
  echo "uptime_sec=$UP"
  echo "boot_epoch_est=$BOOTEPOCH"
  echo "boot_id=$BOOT_ID"
  echo "boot_compare_vs_prev_collect=$BOOT_COMPARE"
  echo "serial=$SERIAL"
  echo "uid=$(id 2>&1)"
  echo "selinux=$(getenforce 2>&1)"
  echo "model=$(getprop ro.product.model) build=$(getprop ro.build.display.id)"
  echo "kernel=$(uname -a 2>&1)"
  echo "init_starttime_ticks=$(awk '{print $22}' /proc/1/stat 2>/dev/null)"
  echo "pid1_cmdline=$(tr '\0' ' ' < /proc/1/cmdline 2>/dev/null)"
  echo "init_svc_zygote=$(getprop init.svc.zygote)"
  echo "init_svc_zygote_secondary=$(getprop init.svc.zygote_secondary)"
  echo "sys_boot_completed=$(getprop sys.boot_completed)"
  echo "persist.mygote.ss.disable=$(getprop persist.mygote.ss.disable)"
  echo "ro.maple.enable=$(getprop ro.maple.enable)"
  echo "kernelsu_noh_in_proc_modules=$(grep -c kernelsu_noh /proc/modules 2>/dev/null)"
  echo "root_socket=$(ls -l /data/local/tmp/noh_root.sock 2>&1 | head -1)"
  echo "ksumod_out_stat=$(ls -l /data/local/tmp/.ksumod.out 2>&1 | head -1)"
  echo "ksumod_out_mtime=$KMT ksumod_out_state=$KSUMOD_NEW"
  echo "ksumod_last_out_stat=$(ls -l /data/local/tmp/.ksumod.last.out 2>&1 | head -1)"
  echo "noh_root_app=$(tmo 8 dumpsys package com.noh.root 2>/dev/null | grep -E 'versionName|versionCode' | tr '\n' ' ')"
  echo "kernelsu_manager=$(tmo 8 dumpsys package me.weishu.kernelsu 2>/dev/null | grep -E 'versionName|versionCode' | tr '\n' ' ')"
} > "$OUT/00_meta.txt" 2>&1

# ---- 01 全部属性 ----
getprop > "$OUT/01_props.txt" 2>&1

# ---- 02 进程 ----
{
  echo "## ps -A -o PID,PPID,USER,ELAPSED,NAME"
  ps -A -o PID,PPID,USER,ELAPSED,NAME 2>&1 || true
  echo
  echo "## ps -A"
  ps -A 2>&1
  echo
  echo "## 关键进程 cmdline（pid cmdline）"
  for p in /proc/[0-9]*; do
    [ -r "$p/cmdline" ] || continue
    c="$(tr '\0' ' ' < "$p/cmdline" 2>/dev/null)"
    [ -n "$c" ] || continue
    case "$c" in
      *zygote*|*system_server*|*lspd*|*zygisk*|*noh_agent*|*stage5*|*nohsu*|*ksud*|*kernelsu*|*magisk*)
        echo "${p#/proc/} $c" ;;
    esac
  done
} > "$OUT/02_ps.txt" 2>&1

# ---- 03 软重启脚本输出（最关键）----
if [ -f /data/local/tmp/.ksumod.out ]; then
  cp -f /data/local/tmp/.ksumod.out "$OUT/03_ksumod.out.txt" 2>/dev/null || cat /data/local/tmp/.ksumod.out > "$OUT/03_ksumod.out.txt" 2>&1
else
  echo "MISSING: /data/local/tmp/.ksumod.out 不存在。" > "$OUT/03_ksumod.out.txt"
  echo "可能原因：App 软重启命令未执行（root 服务不在/按钮未触发），或被 8-内核SU模式.ps1 结尾 rm 删除。" >> "$OUT/03_ksumod.out.txt"
fi
[ -f /data/local/tmp/.ksumod.last.out ] && cp -f /data/local/tmp/.ksumod.last.out "$OUT/03b_ksumod.last.out.txt" 2>/dev/null
[ -f /data/local/tmp/.ksumod ] && cp -f /data/local/tmp/.ksumod "$OUT/03c_ksumod_cmdfile.txt" 2>/dev/null
ls -la /data/local/tmp > "$OUT/03d_tmp_listing.txt" 2>&1

# ---- 04 App 自己的文件（部署日志、App 实际执行的模块脚本）----
mkdir -p "$OUT/04_app"
D=/data/user/0/com.noh.root/files
ls -la "$D" > "$OUT/04_app/ls_files.txt" 2>&1
if [ -f "$D/noh_agent.log" ]; then
  tail -c 2000000 "$D/noh_agent.log" > "$OUT/04_app/noh_agent.log.txt" 2>&1
fi
[ -f "$D/noh_ksu_modules.sh" ] && cp -f "$D/noh_ksu_modules.sh" "$OUT/04_app/app_copy_noh_ksu_modules.sh" 2>/dev/null
[ -f "$D/noh_agent.log" ] && cp -f "$D/noh_agent.log" "$OUT/04_app/noh_agent.log.raw" 2>/dev/null
if [ -f "$D/noh_ui.log" ]; then
  tail -c 2000000 "$D/noh_ui.log" > "$OUT/04_app/noh_ui.log.txt" 2>&1
fi

# ---- 05 LSPosed ----
{
  echo "## /data/adb/lspd"
  ls -la /data/adb/lspd 2>&1
  echo "## /data/adb/lspd/log (newest)"
  ls -lat /data/adb/lspd/log 2>&1 | head -12
  for f in $(ls -t /data/adb/lspd/log/verbose_*.log 2>/dev/null | head -3); do
    echo "## $f (tail 400)"
    tail -n 400 "$f" 2>&1
  done
  if [ -f /data/adb/lspd/log/modules.log ]; then
    echo "## modules.log (tail 500)"
    tail -n 500 /data/adb/lspd/log/modules.log 2>&1
  fi
} > "$OUT/05_lsposed.txt" 2>&1

# ---- 06 模块目录与禁用标记 ----
{
  for base in /data/adb/modules /data/adb/modules_update; do
    echo "===== $base ====="
    ls -la "$base" 2>&1
    for d in "$base"/*; do
      [ -d "$d" ] || continue
      echo "----- $d -----"
      ls -la "$d" 2>&1 | head -40
      for m in disable remove update skiplist; do
        if [ -e "$d/$m" ]; then echo "MARKER: $m (content: $(head -c 200 "$d/$m" 2>/dev/null | tr '\n' ' '))"; fi
      done
      [ -f "$d/module.prop" ] && { echo "## module.prop"; sed -n '1,25p' "$d/module.prop" 2>&1; }
    done
  done
} > "$OUT/06_modules.txt" 2>&1

# ---- 07 Zygisk Next 状态与注入情况 ----
{
  for z in /data/adb/modules/zygisksu/bin/zygiskd /data/adb/ksu/bin/zygiskd; do
    if [ -x "$z" ]; then
      echo "## $z status"
      if command -v timeout >/dev/null 2>&1; then
        timeout 5 "$z" status 2>&1 | head -40
      else
        "$z" status 2>&1 | head -40
      fi
    fi
  done
  echo "## zygote/system_server maps 注入检查"
  for n in zygote zygote_secondary zygote64 zygote_secondary64 system_server; do
    for p in $(pidof "$n" 2>/dev/null); do
      echo "--- $n pid=$p ---"
      echo "libzygisk_maps_lines=$(grep -c libzygisk "/proc/$p/maps" 2>/dev/null)"
      grep -E 'zygisk|lsposed|maple' "/proc/$p/maps" 2>/dev/null | head -8
    done
  done
  echo "## props"
  getprop 2>/dev/null | grep -iE 'zygisk|mygote|maple|lsposed'
} > "$OUT/07_zygisk.txt" 2>&1

# ---- 08 dmesg ----
dmesg 2>&1 | tail -n 2500 > "$OUT/08_dmesg.txt"
dmesg 2>&1 | grep -iE 'avc: *denied|selinux' | tail -n 300 > "$OUT/08b_dmesg_avc.txt"
dmesg 2>&1 | grep -iE 'zygote|system_server|lspd|zygisk|kernelsu|noh|oom|lowmemory|killed|segfault|init:' | tail -n 800 > "$OUT/08c_dmesg_key.txt"

# ---- 09 logcat ----
tmo 10 logcat -b all -d -v threadtime 2>&1 | tail -n 80000 > "$OUT/09_logcat_all.txt"
tmo 6 logcat -b crash -d -v threadtime 2>&1 | tail -n 1200 > "$OUT/09b_logcat_crash.txt"
grep -iE 'noh|lspd|lsposed|zygisk|zygote|system_server|ksud|kernelsu|avc: *denied|fatal|crash|watchdog|SIGSEGV|ctl\.restart' "$OUT/09_logcat_all.txt" 2>/dev/null | tail -n 3000 > "$OUT/09c_logcat_key.txt"

# ---- 10 pstore（上次内核崩溃/ramoops）----
if [ -d /sys/fs/pstore ]; then
  { echo "## ls /sys/fs/pstore"; ls -la /sys/fs/pstore 2>&1; } > "$OUT/10_pstore_list.txt"
  mkdir -p "$OUT/10_pstore"
  for f in /sys/fs/pstore/*; do
    [ -f "$f" ] || continue
    b="$(basename "$f")"
    tail -c 524288 "$f" > "$OUT/10_pstore/$b.txt" 2>/dev/null
  done
else
  echo "no /sys/fs/pstore" > "$OUT/10_pstore_list.txt"
fi

# ---- 11 root 服务 / KernelSU 部署状态 ----
{
  echo "## /data/local/tmp root files"
  ls -la /data/local/tmp/noh_root.sock /data/local/tmp/nohsu /data/local/tmp/stage5* /data/local/tmp/stage34.log 2>&1
  echo "## 关键进程"
  ps -A 2>/dev/null | grep -E 'noh_agent|stage5|nohsu|lspd|zygiskd|ksud'
  echo "## /data/adb"
  ls -la /data/adb /data/adb/ksu /data/adb/ksu/bin 2>&1
  echo "## su/ksud 版本"
  /data/adb/su -v 2>&1 | head -3
  /data/adb/ksu/bin/ksud --version 2>&1 | head -3
  echo "## /system/bin/su"
  ls -l /system/bin/su 2>&1
  echo "## allowlist"
  ls -la /data/adb/ksu/.allowlist 2>&1
  echo "## init.svc.*"
  getprop 2>/dev/null | grep 'init.svc'
} > "$OUT/11_root_service.txt" 2>&1

# ---- 12 关键文件哈希（确认 App 用的是哪版模块脚本）----
{
  for f in \
    /data/user/0/com.noh.root/files/noh_ksu_modules.sh \
    /data/user/0/com.noh.root/files/noh_agent \
    /data/local/tmp/noh_ksu_modules.sh \
    /data/adb/ksu/noh_ksu_modules.sh \
    /data/adb/ksu/kernelsu_noh.ko \
    /data/adb/su /data/adb/ksu/bin/su /data/adb/ksu/bin/ksud; do
    if [ ! -e "$f" ]; then echo "MISSING $f"; continue; fi
    ls -l "$f" 2>&1
    if command -v sha256sum >/dev/null 2>&1; then
      echo "  sha256=$(sha256sum "$f" 2>/dev/null | cut -d' ' -f1)"
    else
      echo "  md5=$(md5sum "$f" 2>/dev/null | cut -d' ' -f1)"
    fi
  done
} > "$OUT/12_hashes.txt" 2>&1

# ---- 打包 ----
chmod -R a+rX "$OUT" 2>/dev/null
if ! tar -czf "$TMPTGZ" -C /data/local/tmp "noh_log_$TS" 2>/dev/null; then
  rm -f "$TMPTGZ"
  if ! tar -cf "$TMPTGZ" -C /data/local/tmp "noh_log_$TS" 2>/dev/null; then
    echo "COLLECT_FAILED: tar 打包失败（目录保留在 $OUT）"
    echo "LOG_DIR=$OUT"
    exit 1
  fi
fi
chmod 644 "$TMPTGZ" 2>/dev/null
SIZE="$(wc -c < "$TMPTGZ" 2>/dev/null | tr -d ' ')"
if [ -z "$SIZE" ] || [ "$SIZE" -lt 100 ]; then
  echo "COLLECT_FAILED: 打包结果异常（size=$SIZE）"
  echo "LOG_DIR=$OUT"
  exit 1
fi

# ---- 复制到 /sdcard/Download（手机端可直接分享）----
if [ -d /sdcard/Download ]; then
  if cp -f "$TMPTGZ" "/sdcard/Download/noh_log_$TS.tgz" 2>/dev/null; then
    SDTGZ="/sdcard/Download/noh_log_$TS.tgz"
    chmod 644 "$SDTGZ" 2>/dev/null
  fi
fi

# 记录本次 boot_id，供下一次采集判断中间是否硬重启
printf '%s\n' "$BOOT_ID" > /data/local/tmp/.noh_last_boot_id 2>/dev/null
chmod 644 /data/local/tmp/.noh_last_boot_id 2>/dev/null

# ---- 输出摘要（供 PC 脚本展示/解析）----
echo "META_BOOT_ID=$BOOT_ID"
echo "META_BOOT_COMPARE=$BOOT_COMPARE"
echo "META_UPTIME_SEC=$UP"
echo "META_SELINUX=$(getenforce 2>/dev/null)"
echo "META_KSU_MODULE=$(grep -c kernelsu_noh /proc/modules 2>/dev/null)"
echo "META_ROOT_SOCKET=$(ls -l /data/local/tmp/noh_root.sock 2>/dev/null | head -1)"
echo "META_KSUMOD_OUT_STATE=$KSUMOD_NEW"
if [ -f /data/local/tmp/.ksumod.out ]; then
  echo "META_KSUMOD_OUT_LINES=$(wc -l < /data/local/tmp/.ksumod.out 2>/dev/null | tr -d ' ')"
  echo "---- .ksumod.out (tail 25) ----"
  tail -n 25 /data/local/tmp/.ksumod.out 2>/dev/null
  echo "---- end .ksumod.out ----"
else
  echo "META_KSUMOD_OUT=missing"
fi
echo "LOG_TS=$TS"
echo "LOG_TMP=$TMPTGZ"
echo "LOG_SD=$SDTGZ"
echo "LOG_SIZE=$SIZE"
echo "LOG_SHA256=$(sha256sum "$TMPTGZ" 2>/dev/null | cut -d' ' -f1)"
echo "COLLECT_DONE"
exit 0
