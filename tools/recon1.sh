T=/sys/kernel/debug/tracing
echo "== tracefs ls"
ls -la $T 2>&1 | head -70
echo "== printk_formats"; head -5 $T/printk_formats 2>&1
echo "== saved_cmdlines"; head -3 $T/saved_cmdlines 2>&1
echo "== available_filter_functions"; head -3 $T/available_filter_functions 2>&1
echo "== set_ftrace_filter"; head -3 $T/set_ftrace_filter 2>&1
echo "== kprobe_events"; head -3 $T/kprobe_events 2>&1
echo "== events dir"; ls $T/events 2>&1 | head -20
echo "== events/sched"; ls $T/events/sched 2>&1 | head -20
echo "== events/sched/sched_switch"; ls -la $T/events/sched/sched_switch 2>&1 | head -10
echo "== trace_options"; head -3 $T/trace_options 2>&1
echo "== README"; head -3 $T/README 2>&1
echo "== syscall events"; ls $T/events/raw_syscalls 2>&1 | head
