#!/bin/bash
export MSYS_NO_PATHCONV=1
SRC="D:/AI Project/NOH-AN01-Kit/probe/stage5"
for attempt in 1 2 3 4 5 6 7 8 9 10 11 12; do
  echo "=== attempt $attempt $(date +%H:%M:%S)"
  ok=0
  for i in $(seq 1 120); do
    s=$(adb devices 2>/dev/null | sed -n 2p)
    if echo "$s" | grep -q "device$"; then
      up=$(adb shell cat /proc/uptime 2>/dev/null | awk '{print int($1)}')
      if [ -n "$up" ] && [ "$up" -gt 45 ]; then ok=1; echo "stable up=${up}s"; break; fi
    fi
    sleep 4
  done
  [ $ok -eq 1 ] || continue
  adb push "$SRC" /data/local/tmp/stage5 >/dev/null 2>&1 || { echo "push fail"; sleep 5; continue; }
  out=$(adb shell "chmod 755 /data/local/tmp/stage5; rm -f /data/local/tmp/stage34.log /data/local/tmp/sidmap2.txt; timeout 120 /data/local/tmp/stage5 >/data/local/tmp/stage5_stdout.txt 2>&1; echo EXIT=\$?" 2>&1)
  echo "$out"
  if [ -n "$out" ]; then
    echo "--- LOG tail"
    adb shell "tail -c 900 /data/local/tmp/stage34.log 2>&1" 2>&1 | tail -10
    echo "--- sidmap2"
    adb shell "wc -l /data/local/tmp/sidmap2.txt 2>&1" 2>&1
    adb pull /data/local/tmp/sidmap2.txt "D:/AI Project/_work/sidmap2.txt" >/dev/null 2>&1 && echo PULLED
    if grep -q "HIJACKED" <(adb shell "tail -c 1200 /data/local/tmp/stage34.log 2>&1"); then break; fi
  fi
  sleep 4
done
