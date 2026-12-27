#!/system/bin/sh
# Activate installed KernelSU modules in this boot (CDY-style flow, ported to NOH).
# Called as root after the KernelSU LKM is loaded and /data/adb/ksu/bin/ksud is deployed.
# Modules stay in /data/adb/modules across reboots; running this script each boot after
# re-rooting makes them active again.
#
# Env:
#   NOH_NO_ZYGOTE=1 -> do all module preparation (ksud stages, wait lspd) but do NOT
#                      restart zygote here; instead print NEED_ZYGOTE_RESTART=1 so the
#                      caller (NOH-Root App) can schedule the restart after its UI work.
#
# IMPORTANT: never leave stdin/stdout/stderr attached to the caller's root-command
# socket for background daemons (zygiskd daemon inherits fd 0/1/2). Otherwise the
# root command client blocks forever waiting for EOF (the App deploy hang bug).
exec </dev/null
KSUD=/data/adb/ksu/bin/ksud
MODDIR=/data/adb/modules
active=0
lsp=""
zygisk=""

active_modules=""
if [ -d "$MODDIR" ]; then
  for d in "$MODDIR"/*; do
    [ -d "$d" ] || continue
    if [ -e "$d/disable" ] || [ -e "$d/remove" ]; then continue; fi
    active=$((active + 1))
    active_modules="$active_modules $(basename "$d")"
  done
fi
for x in "$MODDIR/zygisk_lsposed" "$MODDIR/lsposed" "$MODDIR/zygisk-lsposed"; do
  if [ -d "$x" ] && [ ! -e "$x/disable" ] && [ ! -e "$x/remove" ] && \
     { [ -e "$x/lspd" ] || [ -e "$x/daemon" ] || [ -e "$x/daemon.apk" ] || [ -e "$x/framework.dex" ]; }; then
    lsp="$x"
    break
  fi
done
if [ -d "$MODDIR/zygisksu" ] && [ ! -e "$MODDIR/zygisksu/disable" ] && [ ! -e "$MODDIR/zygisksu/remove" ]; then
  zygisk="$MODDIR/zygisksu"
fi

if [ "$active" -eq 0 ]; then
  echo "NO_ACTIVE_MODULES"
  echo "MODULES_DONE"
  exit 0
fi
echo "ACTIVE_MODULES=$active:$active_modules"
if [ -n "$zygisk" ]; then echo "ZYGISK_DETECTED=$zygisk"; fi
if [ -n "$lsp" ]; then echo "LSPOSED_DETECTED=$lsp"; fi

run_ksud_stages() {
  if [ -x "$KSUD" ]; then
    "$KSUD" post-fs-data </dev/null >/dev/null 2>&1; echo "KS_PFD_RC=$?"
    "$KSUD" services </dev/null >/dev/null 2>&1; echo "KS_SVC_RC=$?"
    "$KSUD" boot-completed </dev/null >/dev/null 2>&1; echo "KS_BC_RC=$?"
  else
    echo "KSUD_MISSING=$KSUD"
  fi
}

find_lspd() {
  _p=""
  for p in /proc/[0-9]*; do
    [ -r "$p/cmdline" ] || continue
    if tr '\0' ' ' < "$p/cmdline" 2>/dev/null | grep -q 'lspd'; then
      _p="${p#/proc/}"
      break
    fi
  done
  echo "$_p"
}

restart_zygote() {
  old_ss=$(pidof system_server 2>/dev/null | awk '{print $1}')
  attempt=1
  new_ss=""
  while [ "$attempt" -le 3 ]; do
    echo "ZYGOTE_RESTART_ATTEMPT=$attempt old_ss=$old_ss"
    setprop ctl.restart zygote
    i=0
    while [ "$i" -lt 75 ]; do
      new_ss=$(pidof system_server 2>/dev/null | awk '{print $1}')
      if [ -n "$new_ss" ] && [ "$new_ss" != "$old_ss" ]; then break; fi
      sleep 0.2 2>/dev/null || sleep 1
      i=$((i + 1))
    done
    if [ -n "$new_ss" ] && [ "$new_ss" != "$old_ss" ]; then
      echo "NEW_SYSTEM_SERVER=$new_ss"
      return 0
    fi
    old_ss=$(pidof system_server 2>/dev/null | awk '{print $1}')
    attempt=$((attempt + 1))
    sleep 2
  done
  echo "ZYGOTE_RESTART_FAILED"
  return 1
}

if [ -n "$lsp" ]; then
  # Mirror CDY's LSPosed sequence: ART check -> ksud post-fs-data/services ->
  # wait for lspd init -> restart zygote -> verify lspd survives + bridge log.
  if [ ! -d "$MODDIR/zygisksu" ] || [ -e "$MODDIR/zygisksu/disable" ]; then
    echo "LSP_ZYGISK_MISSING"
  fi
  ss=$(pidof system_server 2>/dev/null | awk '{print $1}')
  if [ -n "$ss" ] && grep -qa libmaplecore-all "/proc/$ss/maps" 2>/dev/null; then
    if [ "$(getprop ro.maple.enable)" = "1" ]; then
      setprop persist.mygote.ss.disable 1
    fi
    echo "MAPLE_SS: saved persist.mygote.ss.disable=1; reboot once and re-root so system_server runs on ART"
    echo "MODULES_DONE"
    exit 0
  fi
  echo "SS_ART"
  run_ksud_stages
  lspd=""
  i=0
  while [ "$i" -lt 75 ]; do
    lspd=$(find_lspd)
    [ -n "$lspd" ] && break
    sleep 0.2 2>/dev/null || sleep 1
    i=$((i + 1))
  done
  if [ -n "$lspd" ]; then
    echo "LSPD_RUNNING=$lspd"
    sleep 8
  else
    echo "LSPD_NOT_SEEN"
  fi
  if [ "${NOH_NO_ZYGOTE:-0}" = "1" ]; then
    echo "NEED_ZYGOTE_RESTART=1"
    echo "ZYGOTE_RESTART_DEFERRED"
    echo "MODULES_DONE"
    exit 0
  fi
  restart_zygote
  sleep 8
  lspd2=$(find_lspd)
  if [ -n "$lspd2" ]; then echo "LSPD_SURVIVED=$lspd2"; else echo "LSPD_GONE"; fi
  ok=0
  i=0
  while [ "$i" -lt 25 ]; do
    f=$(ls -t /data/adb/lspd/log/verbose_*.log 2>/dev/null | head -1)
    if [ -n "$f" ] && grep -q 'sent service to bridge' "$f" 2>/dev/null; then
      ok=1
      echo "BRIDGE_OK=$f"
      break
    fi
    sleep 0.4 2>/dev/null || sleep 1
    i=$((i + 1))
  done
  if [ "$ok" -eq 0 ]; then echo "BRIDGE_WAIT"; fi
  echo "MODULES_DONE"
  exit 0
fi

run_ksud_stages
if [ -n "$zygisk" ]; then
  # Zygisk Next injects init in post-fs-data; the already-running zygote only gets
  # the payload after a zygote restart (CDY note: "之后重启 zygote 时新 zygote 才带 Zygisk Next").
  if [ "${NOH_NO_ZYGOTE:-0}" = "1" ]; then
    echo "NEED_ZYGOTE_RESTART=1"
    echo "ZYGOTE_RESTART_DEFERRED"
    echo "MODULES_DONE"
    exit 0
  fi
  if restart_zygote; then
    sleep 3
    if [ -x "$zygisk/bin/zygiskd" ]; then
      "$zygisk/bin/zygiskd" status 2>/dev/null | grep -E 'zygote_states|inject_state' | head -2
    fi
  fi
fi
echo "MODULES_DONE"
