#!/system/bin/sh
# 遍历 /sys 找可读文件里出现内核地址样式（ffffff8.. / fffffff..）的节点
find /sys -type f -readable 2>/dev/null | head -4000 | while read f; do
  sz=$(stat -c %s "$f" 2>/dev/null)
  [ -z "$sz" ] && continue
  [ "$sz" -gt 4096 ] && continue
  v=$(head -c 2048 "$f" 2>/dev/null | grep -o -E 'fffff[0-9a-f]{8,12}' | head -2)
  [ -n "$v" ] && echo "$f => $v"
done 2>/dev/null | head -40
echo "--- sys scan done ---"
