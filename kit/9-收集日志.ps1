# 第 9 步：收集「软重启失效」日志（给用户的一键脚本）
# 何时用：用户反馈点击 App 的「软重启」没有生效 / 重启后没 Root / 模块没激活等。
# 重要：出现失效后请【先运行本脚本，再重启手机或重跑 8-内核SU模式.ps1】！
#       （重跑脚本 8 会删除 /data/local/tmp/.ksumod.out；硬重启会清空 logcat/dmesg 现场）
# 用法：手机连电脑（USB 调试已授权）→ 双击本文件；
# 产物：本目录 报告\noh_log_<时间>.tgz —— 让用户把这 1 个文件发回来即可。
# 说明：本脚本内嵌了设备端采集脚本，可单独发送运行（只需要 adb）；
#       若当前目录存在 ksu\noh_softreboot_log.sh，则优先使用该外部文件。
param([string]$Serial = "")

$ErrorActionPreference = "Continue"
$kit    = Split-Path -Parent $MyInvocation.MyCommand.Path
$outDir = Join-Path $kit "报告"
if (-not (Test-Path $outDir)) { New-Item -ItemType Directory -Path $outDir | Out-Null }

function Say($t, $c = "White") { Write-Host $t -ForegroundColor $c }

$adb = (Get-Command adb -ErrorAction SilentlyContinue).Source
if (-not $adb) {
  foreach ($p in @("C:\Windows\system32\adb.exe", (Join-Path $kit "adb.exe"), (Join-Path $kit "platform-tools\adb.exe"))) {
    if (Test-Path $p) { $adb = $p; break }
  }
}
if (-not $adb) { Say "找不到 adb。请先安装 Android platform-tools，或把 adb.exe 放到本文件旁边。" "Red"; Read-Host "按回车键退出" | Out-Null; exit 1 }

# 设备端采集脚本（内嵌，避免用户只拿到本文件时缺文件）
$collectorEmbedded = @'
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
'@

# 优先用外部文件（项目内保持单一来源）
$collectorText = $collectorEmbedded
foreach ($ext in @(
    (Join-Path $kit "ksu\noh_softreboot_log.sh"),
    (Join-Path $kit "noh_ksu_softreboot_log.sh")
  )) {
  if (Test-Path $ext) {
    try { $collectorText = [IO.File]::ReadAllText($ext); break } catch { }
  }
}
if ($collectorText -notmatch "`n$") { $collectorText += "`n" }
$collectorText = $collectorText -replace "`r`n", "`n"

$devs = @()
try { $devs = @(& $adb devices 2>$null | Select-Object -Skip 1 | Where-Object { $_ -match "\sdevice$" }) } catch { }
if ($devs.Count -eq 0) {
  Say "没有发现手机。请解锁手机屏幕；检查数据线/USB口；确认 设置->开发者选项->USB调试 已打开并已允许本电脑。" "Red"
  Read-Host "按回车键退出" | Out-Null
  exit 1
}
if ($Serial -eq "") { $Serial = ($devs[0] -split "\s+")[0] }
Say ("发现设备: " + $Serial) "Green"

# 当前状态（只用于提示，不阻塞采集）
$bc = ""; $up = ""; $ver = ""
try { $bc = (& $adb -s $Serial shell "getprop sys.boot_completed" 2>$null | Out-String).Trim() } catch { }
try { $up = (& $adb -s $Serial shell "cut -d' ' -f1 /proc/uptime" 2>$null | Out-String).Trim() } catch { }
try { $ver = (& $adb -s $Serial shell "dumpsys package com.noh.root | grep -E 'versionName|versionCode'" 2>$null | Out-String).Trim() } catch { }
Say ("系统状态: boot_completed=" + $bc + "  uptime=" + $up + "s  App: " + ($ver -replace "\s+", " ")) "DarkGray"

# 推送采集脚本
$tmpSh = Join-Path $env:TEMP ("noh_collect_" + (Get-Date -Format "yyyyMMdd_HHmmss") + ".sh")
[IO.File]::WriteAllText($tmpSh, $collectorText, (New-Object System.Text.UTF8Encoding($false)))
& $adb -s $Serial push $tmpSh /data/local/tmp/noh_collect_log.sh 2>$null | Out-Null
Remove-Item -Force $tmpSh -ErrorAction SilentlyContinue
& $adb -s $Serial shell "chmod 755 /data/local/tmp/noh_collect_log.sh" 2>$null | Out-Null

$shCmd = "sh /data/local/tmp/noh_collect_log.sh"

function Invoke-RootCollector {
  # 1) /data/adb/su（KernelSU 模式；不依赖 stage5 root daemon，软重启后通常仍可用）
  $r1 = ""
  try { $r1 = (& $adb -s $Serial shell ("/data/adb/su -c '" + $shCmd + "'") 2>&1 | Out-String) } catch { $r1 = "" }
  if ($r1 -match "COLLECT_DONE") { return $r1 }
  $best = $r1

  # 2) stage5 root 命令服务（nohsu）
  $nohsu = $null
  foreach ($p in @(
      (Join-Path $kit "probe\nohsu"),
      (Join-Path $kit "nohsu")
    )) {
    if (Test-Path $p) { $nohsu = $p; break }
  }
  if ($nohsu) {
    & $adb -s $Serial push $nohsu /data/local/tmp/nohsu 2>$null | Out-Null
    & $adb -s $Serial shell "chmod 755 /data/local/tmp/nohsu" 2>$null | Out-Null
    $tmpCmd = Join-Path $env:TEMP ("noh_collect_cmd_" + (Get-Date -Format "yyyyMMdd_HHmmss") + ".txt")
    [IO.File]::WriteAllText($tmpCmd, $shCmd + "`n", (New-Object System.Text.UTF8Encoding($false)))
    & $adb -s $Serial push $tmpCmd /data/local/tmp/.nohcollect 2>$null | Out-Null
    Remove-Item -Force $tmpCmd -ErrorAction SilentlyContinue
    $r2 = ""
    try { $r2 = (& $adb -s $Serial shell "/data/local/tmp/nohsu < /data/local/tmp/.nohcollect" 2>&1 | Out-String) } catch { $r2 = "" }
    if ($r2 -match "COLLECT_DONE") { return $r2 }
    if ($best.Trim() -eq "" -and $r2.Trim() -ne "") { $best = $r2 }
  }

  # 3) /system/bin/su（sucompat 重定向到 KernelSU su）
  $r3 = ""
  try { $r3 = (& $adb -s $Serial shell ("/system/bin/su -c '" + $shCmd + "'") 2>&1 | Out-String) } catch { $r3 = "" }
  if ($r3 -match "COLLECT_DONE") { return $r3 }
  if ($best.Trim() -eq "" -and $r3.Trim() -ne "") { $best = $r3 }

  # 4) /vendor/bin/su 与 /debug_ramdisk/su（永久 Root · Magisk live-boot 模式）
  foreach ($msu in @("/vendor/bin/su", "/debug_ramdisk/su")) {
    $rm = ""
    try { $rm = (& $adb -s $Serial shell ($msu + " -c '" + $shCmd + "'") 2>&1 | Out-String) } catch { $rm = "" }
    if ($rm -match "COLLECT_DONE") { return $rm }
    if ($best.Trim() -eq "" -and $rm.Trim() -ne "") { $best = $rm }
  }
  return $best
}

function Get-Field([string]$text, [string]$name) {
  if ($text -match ("(?m)^" + [regex]::Escape($name) + "=(.*)$")) { return $Matches[1].Trim() }
  return ""
}

Say "正在采集日志（约 10-30 秒，请不要拔数据线）..." "Cyan"
$rootOut = Invoke-RootCollector
$localFile = ""

if ($rootOut -match "COLLECT_DONE") {
  $logTmp = Get-Field $rootOut "LOG_TMP"
  $logSd  = Get-Field $rootOut "LOG_SD"
  Say ""
  Say "------ 采集摘要 ------" "Cyan"
  Say ("boot_id            : " + (Get-Field $rootOut "META_BOOT_ID")) "Gray"
  Say ("是否硬重启过       : " + (Get-Field $rootOut "META_BOOT_COMPARE")) "Gray"
  Say ("uptime(秒)         : " + (Get-Field $rootOut "META_UPTIME_SEC")) "Gray"
  Say ("SELinux            : " + (Get-Field $rootOut "META_SELINUX")) "Gray"
  Say ("kernelsu_noh 已加载: " + (Get-Field $rootOut "META_KSU_MODULE")) "Gray"
  Say ("root socket        : " + (Get-Field $rootOut "META_ROOT_SOCKET")) "Gray"
  Say (".ksumod.out 状态   : " + (Get-Field $rootOut "META_KSUMOD_OUT_STATE")) "Gray"
  if ($rootOut -match "(?s)---- \.ksumod\.out \(tail 25\) ----\r?\n(.*?)\r?\n---- end \.ksumod\.out ----") {
    Say "---- .ksumod.out 末尾（软重启脚本输出）----" "Cyan"
    ($Matches[1] -split "`r?`n") | ForEach-Object { Say ("  " + $_) "White" }
    Say "-------------------------------------------" "Cyan"
  } elseif ($rootOut -match "META_KSUMOD_OUT=missing") {
    Say "注意：/data/local/tmp/.ksumod.out 不存在（软重启命令可能根本没执行，或被重跑脚本 8 删除）。" "Yellow"
  }

  # 取回压缩包：优先 /data/local/tmp（不依赖 /sdcard 权限/标签），再试 /sdcard
  $candidates = @()
  if ($logTmp -ne "") { $candidates += $logTmp }
  if ($logSd  -ne "") { $candidates += $logSd }
  foreach ($cand in $candidates) {
    $bn = Split-Path -Leaf $cand
    $dst = Join-Path $outDir $bn
    if (Test-Path $dst) { Remove-Item -Force $dst -ErrorAction SilentlyContinue }
    & $adb -s $Serial pull $cand $dst 2>$null | Out-Null
    if ((Test-Path $dst) -and ((Get-Item $dst).Length -gt 100)) { $localFile = $dst; break }
  }

  if ($localFile -ne "") {
    Say ""
    Say ("日志已保存: " + $localFile) "Green"
    Say ("大小: " + (Get-Item $localFile).Length + " 字节") "Gray"
    Say "把上面这 1 个 .tgz 文件发给开发者即可（微信/QQ 发送文件，或网盘）。" "Yellow"
    Say "提示：发送前无需解压；若之后又重启过手机，请重新操作失效后再采集一次。" "DarkGray"
  } else {
    Say ""
    Say ("采集完成但 adb pull 失败（LOG_TMP=" + $logTmp + " LOG_SD=" + $logSd + "）。") "Red"
    Say "请在手机上用 MT管理器 / KernelSU 管理器终端（root）复制 /sdcard/Download/noh_log_*.tgz 发给开发者。" "Yellow"
  }
} else {
  Say ""
  Say "未能通过 root 通道运行采集器（可能本次 Root 已失效，或硬重启后还没重新 Root）。" "Yellow"
  if ($rootOut.Trim() -ne "") {
    Say "root 通道输出（末尾）：" "DarkGray"
    ($rootOut -split "`r?`n") | Select-Object -Last 8 | ForEach-Object { Say ("  " + $_) "DarkGray" }
  }
  Say "改为采集非 root 日志（信息较少，但包含 .ksumod.out（若可读）和 logcat）..." "Cyan"
  $stamp = Get-Date -Format "yyyyMMdd_HHmmss"
  $sd = Join-Path $outDir ("noh_shell_log_" + $stamp)
  New-Item -ItemType Directory -Path $sd -Force | Out-Null
  function Save-ShellLog([string]$name, [string]$cmd) {
    $o = ""
    try { $o = (& $adb -s $Serial shell $cmd 2>&1 | Out-String) } catch { $o = "" }
    [IO.File]::WriteAllText((Join-Path $sd $name), $o, (New-Object System.Text.UTF8Encoding($false)))
  }
  Save-ShellLog "00_meta.txt" "echo date=$(date '+%Y-%m-%d %H:%M:%S'); echo boot_id=$(cat /proc/sys/kernel/random/boot_id); echo uptime=$(cat /proc/uptime); echo boot_completed=$(getprop sys.boot_completed); echo selinux=$(getenforce); echo serial=$(getprop ro.serialno)"
  Save-ShellLog "01_getprop.txt" "getprop"
  Save-ShellLog "02_ps.txt" "ps -A"
  Save-ShellLog "03_ksumod.out.txt" "cat /data/local/tmp/.ksumod.out 2>&1"
  Save-ShellLog "04_tmp_listing.txt" "ls -la /data/local/tmp 2>&1"
  Save-ShellLog "04b_permroot_boot.log.txt" "cat /data/adb/noh/boot.log 2>&1"
  Save-ShellLog "05_logcat_all.txt" "logcat -b all -d -v threadtime"
  Save-ShellLog "05b_logcat_crash.txt" "logcat -b crash -d -v threadtime"
  Save-ShellLog "06_package.txt" "dumpsys package com.noh.root | grep -E 'versionName|versionCode'; dumpsys package me.weishu.kernelsu | grep -E 'versionName|versionCode'; dumpsys package com.topjohnwu.magisk | grep -E 'versionName|versionCode'"
  $zipPath = Join-Path $outDir ("noh_shell_log_" + $stamp + ".zip")
  try { Compress-Archive -Path $sd -DestinationPath $zipPath -Force } catch { Say ("打包失败: " + $_.Exception.Message) "Red" }
  if (Test-Path $zipPath) {
    $localFile = $zipPath
    Say ("非 root 日志已保存: " + $zipPath) "Green"
    Say "请把这 1 个 .zip 发给开发者，并说明：是否点击过软重启、点击前做了什么、失效后有没有重启手机或重跑脚本 8。" "Yellow"
  }
}

if ($localFile -eq "") { Say "本次没有生成日志文件，请把上面的屏幕文字截图发给开发者。" "Red" }
try { Read-Host "按回车键退出" | Out-Null } catch { }
