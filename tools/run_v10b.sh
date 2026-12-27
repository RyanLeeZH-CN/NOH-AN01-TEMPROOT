#!/bin/bash
export MSYS_NO_PATHCONV=1
SRC="D:/AI Project/NOH-AN01-Kit/probe/stage5"
for a in 1 2 3 4 5; do
  echo "=== attempt $a $(date +%H:%M:%S)"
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
  out=$(adb shell "chmod 755 /data/local/tmp/stage5; timeout 40 /data/local/tmp/stage5 >/dev/null 2>&1; echo EXIT=\$?" 2>&1)
  echo "out=[$out]"
  if ! echo "$out" | grep -q "EXIT="; then
    echo "dropped; wait reboot..."
    sleep 48
    for i in $(seq 1 40); do s=$(adb devices 2>/dev/null | sed -n 2p); if echo "$s" | grep -q "device$"; then break; fi; sleep 2; done
  fi
  echo "--- LOG tail after attempt $a"
  adb shell "tail -c 500 /data/local/tmp/stage34.log 2>&1" 2>&1 | tail -6
  if adb shell "tail -c 500 /data/local/tmp/stage34.log 2>&1" 2>&1 | grep -q "v10"; then echo "V10 REACHED"; break; fi
done
