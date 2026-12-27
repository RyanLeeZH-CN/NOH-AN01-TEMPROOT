#!/bin/bash
export MSYS_NO_PATHCONV=1
SRC="D:/AI Project/NOH-AN01-Kit/probe/stage5"
for a in 1 2 3 4 5 6 7 8 9 10; do
  case $((a % 8)) in
    0) D=0;; 1) D=50;; 2) D=100;; 3) D=180;; 4) D=260;; 5) D=400;; 6) D=700;; 7) D=1500;;
  esac
  echo "=== attempt $a delay=$D $(date +%H:%M:%S)"
  ok=0
  for i in $(seq 1 60); do
    s=$(adb devices 2>/dev/null | sed -n 2p)
    if echo "$s" | grep -q "device$"; then
      up=$(adb shell cat /proc/uptime 2>/dev/null | awk '{print int($1)}')
      if [ -n "$up" ] && [ "$up" -gt 35 ]; then ok=1; echo "up=$up"; break; fi
    fi
    sleep 2
  done
  [ $ok -eq 1 ] || continue
  adb push "$SRC" /data/local/tmp/stage5 >/dev/null 2>&1 || { echo pushfail; continue; }
  out=$(adb shell "chmod 755 /data/local/tmp/stage5; STAGE34_TRIG_DELAY_US=$D timeout 40 /data/local/tmp/stage5 >/dev/null 2>&1; echo EXIT=\$?" 2>&1)
  echo "$out"
  if echo "$out" | grep -q "EXIT="; then
    echo "--- LOG tail"
    adb shell "tail -c 800 /data/local/tmp/stage34.log 2>&1" 2>&1 | tail -8
    if adb shell "tail -c 400 /data/local/tmp/stage34.log 2>&1" 2>&1 | grep -q "v10"; then echo "GOT v10"; break; fi
  else
    echo "(dropped mid-run)"
    sleep 20
  fi
done
