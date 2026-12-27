#!/system/bin/sh
# 扫描可读的 /proc /sys 节点中是否出现内核地址样式的十六进制串
for f in /proc/* /proc/sys/kernel/* /proc/sys/vm/* /proc/sys/fs/* /proc/net/* /sys/kernel/* /sys/module/*/parameters/*; do
  [ -f "$f" ] || continue
  [ -r "$f" ] || continue
  v=$(head -c 8192 "$f" 2>/dev/null | grep -o -E 'ffffff[0-9a-f]{6,10}' | head -3)
  if [ -n "$v" ]; then
    echo "$f => $v"
  fi
done 2>/dev/null | head -60
echo "--- done ---"
