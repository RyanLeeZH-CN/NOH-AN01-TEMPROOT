#!/system/bin/sh
# $1=lo $2=hi $3=reps
/data/local/tmp/s1f "$1" "$2" "${3:-512}" > /data/local/tmp/fine_out.txt
echo "--- fast (<=10) ---"
awk '$2<=10 {print}' /data/local/tmp/fine_out.txt | head -60
echo "--- hist ---"
awk '{h[$2]++} END {for (k in h) print k, h[k]}' /data/local/tmp/fine_out.txt | sort -n | head -30
echo "--- total lines ---"
wc -l /data/local/tmp/fine_out.txt
