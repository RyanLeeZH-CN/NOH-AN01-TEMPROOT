T=/sys/kernel/debug/tracing
echo "== per_cpu/cpu0"; ls -la $T/per_cpu/cpu0 2>&1
echo "== enable blocked_reason, clear trace"
echo 0 > $T/tracing_on 2>&1
echo > $T/trace 2>&1 && echo CLEAR_OK || echo CLEAR_FAIL
echo 1 > $T/events/sched/sched_blocked_reason/enable 2>&1 && echo EN_OK || echo EN_FAIL
echo 1 > $T/tracing_on 2>&1 && echo ON_OK || echo ON_FAIL
sleep 0.5
echo 0 > $T/tracing_on 2>&1
echo 0 > $T/events/sched/sched_blocked_reason/enable 2>&1
echo "== trace read (first 20 lines, wc)"
wc -c $T/trace 2>&1
head -20 $T/trace 2>&1
echo "== trace_pipe_raw"; ls -la $T/per_cpu/cpu0/trace_pipe_raw 2>&1; head -c 64 $T/per_cpu/cpu0/trace_pipe_raw 2>&1 | od -An -tx1 | head -4
