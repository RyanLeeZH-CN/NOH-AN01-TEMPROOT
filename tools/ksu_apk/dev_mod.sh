#!/system/bin/sh
# Activate installed KernelSU modules in this boot (CDY-style flow, ported to NOH).
# Called as root after the KernelSU LKM is loaded and /data/adb/ksu/bin/ksud is deployed.
# Modules stay in /data/adb/modules across reboots; running this script each boot after
# re-rooting makes them active again.
# Env: NOH_NO_ZYGOTE=1 -> skip zygote restart (used by the NOH-Root App, whose agent
#      process must not be disturbed); module scripts still run.
exec </dev/null
KSUD=/data/adb/ksu/bin/ksud
MODDIR=/data/adb/modules
active=0
lsp=""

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
if [ "$active" -eq 0 ]; then
  echo "NO_ACTIVE_MODULES"
  echo "MODULES_DONE"
  exit 0
fi
echo "ACTIVE_MODULES=$active:$active_modules"
if [ -z "$lsp" ]; then
  # Not a Zygisk/LSPosed setup: just run KernelSU module stages.
  if [ -x "$KSUD" ]; then
    "$KSUD" post-fs-data </dev/null >/dev/null 2>&1; echo "KS_PFD_RC=$?"
    "$KSUD" services </dev/null >/dev/null 2>&1; echo "KS_SVC_RC=$?"
    "$KSUD" boot-completed </dev/null >/dev/null 2>&1; echo "KS_BC_RC=$?"
  else
    echo "KSUD_MISSING=$KSUD"
  fi
  echo "MODULES_DONE"
  exit 0
fi

echo "LSPOSED_DETECTED=$lsp"
if [ ! -d "$MODDIR/zygisksu" ] || [ -e "$MODDIR/zygisksu/disable" ]; then
  echo "LSP_ZYGISK_MISSING"
fi
# CDY note: LSPosed needs system_server on ART (not Huawei Maple).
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

if [ -x "$KSUD" ]; then
  "$KSUD" post-fs-data </dev/null >/dev/null 2>&1; echo "KS_PFD_RC=$?"
  "$KSUD" services </dev/null >/dev/null 2>&1; echo "KS_SVC_RC=$?"
else
  echo "KSUD_MISSING=$KSUD"
fi

if [ "${NOH_NO_ZYGOTE:-0}" = "1" ]; then
  echo "SKIP_ZYGOTE_RESTART_APP_MODE"
  echo "MODULES_DONE"
  exit 0
fi

# Wait for lspd (its comm is "main", so match cmdline).
lspd=""
i=0
while [ "$i" -lt 75 ]; do
  for p in /proc/[0-9]*; do
    [ -r "$p/cmdline" ] || continue
    if tr '\0' ' ' < "$p/cmdline" 2>/dev/null | grep -q 'lspd'; then
      lspd="${p#/proc/}"
      break
    fi
  done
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
    break
  fi
  old_ss=$(pidof system_server 2>/dev/null | awk '{print $1}')
  attempt=$((attempt + 1))
  sleep 2
done
if [ -z "$new_ss" ] || [ "$new_ss" = "$old_ss" ]; then
  echo "ZYGOTE_RESTART_FAILED"
fi
sleep 8
lspd2=""
for p in /proc/[0-9]*; do
  [ -r "$p/cmdline" ] || continue
  if tr '\0' ' ' < "$p/cmdline" 2>/dev/null | grep -q 'lspd'; then
    lspd2="${p#/proc/}"
    break
  fi
done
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
