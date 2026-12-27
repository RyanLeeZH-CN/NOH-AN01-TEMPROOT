T=/sys/kernel/debug/tracing
echo "== sched_blocked_reason dir"; ls -la $T/events/sched/sched_blocked_reason 2>&1
echo "== id"; cat $T/events/sched/sched_blocked_reason/id 2>&1
echo "== format"; cat $T/events/sched/sched_blocked_reason/format 2>&1
echo "== options dir"; ls -la $T/options 2>&1 | head -40
echo "== options/sym-addr"; cat $T/options/sym-addr 2>&1
echo "== options/sym-offset"; cat $T/options/sym-offset 2>&1
echo "== trace_options head"; head -40 $T/trace_options 2>&1
echo "== enable write test"
echo 1 > $T/events/sched/sched_blocked_reason/enable 2>&1 && echo WROTE_OK || echo WRITE_FAIL
echo "== enable cat"; cat $T/events/sched/sched_blocked_reason/enable 2>&1
echo "== enable/disable"; echo 0 > $T/events/sched/sched_blocked_reason/enable 2>&1 && echo OK2 || echo FAIL2
echo "== per_cpu"; ls $T/per_cpu 2>&1 | head
echo "== instances"; ls $T/instances 2>&1 | head
echo "== kprobe?"; ls $T/events/kprobes 2>&1 | head -3
