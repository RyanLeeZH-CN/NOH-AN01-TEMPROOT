T=/sys/kernel/debug/tracing
echo 0 > $T/tracing_on 2>/dev/null
echo > $T/trace
echo 1 > $T/events/sched/sched_blocked_reason/enable
echo 1 > $T/tracing_on
sleep 1
echo 0 > $T/tracing_on
echo 0 > $T/events/sched/sched_blocked_reason/enable
cp $T/trace /data/local/tmp/blk_trace.txt
for c in 0 1 2 3 4 5 6 7; do
  timeout 2 head -c 32768 $T/per_cpu/cpu$c/trace_pipe_raw > /data/local/tmp/blk_raw_$c.bin 2>/dev/null
  echo "cpu$c $(wc -c < /data/local/tmp/blk_raw_$c.bin)"
done
wc -l /data/local/tmp/blk_trace.txt
