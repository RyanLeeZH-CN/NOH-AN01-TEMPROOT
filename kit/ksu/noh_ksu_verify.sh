#!/system/bin/sh
# KernelSU mode verification (runs as adb shell uid=2000)
echo "=== ksu_test (uid=2000) ==="
/data/local/tmp/ksu_test
echo "RC_KSU_TEST=$?"
echo "=== su via sucompat (/system/bin/su) ==="
/system/bin/su -c 'id; echo ---; cat /proc/self/attr/current; echo; echo ---; grep -E "^(Uid|Gid|Cap)" /proc/self/status'
echo "RC_SU=$?"
echo "=== su -v ==="
/system/bin/su -v
echo "=== data/adb (via su) ==="
/data/adb/su -c 'ls -ld /data/adb /data/adb/su /data/adb/ksu /data/adb/ksu/bin/ksud /data/adb/ksu/bin/ksud; /data/adb/ksu/bin/ksud --version' 2>&1
echo "=== module ==="
cat /proc/modules | grep kernelsu_noh || echo NO_MODULE_LINE
echo "=== manager package ==="
pm list packages | grep me.weishu.kernelsu || echo NO_MANAGER_PKG
echo VERIFY_DONE
