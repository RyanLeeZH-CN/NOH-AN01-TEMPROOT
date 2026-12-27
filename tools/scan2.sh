#!/system/bin/sh
for d in prmem mm slab irq security sim tui eas highload hungtask perfhub acm config wakeup_reasons init_watchdog hw_kernel_stp_kset hw_kernel_stp_scanner; do
  echo "== $d"
  ls -l "/sys/kernel/$d" 2>&1 | head -14
done
