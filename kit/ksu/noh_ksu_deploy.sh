#!/system/bin/sh
# Deploy KernelSU files to /data/adb (run as root via nohsu)
set -e
mkdir -p /data/adb /data/adb/ksu /data/adb/ksu/bin /data/adb/ksu/profile/templates /data/adb/modules
cp /data/local/tmp/ksu_su /data/adb/su
cp /data/local/tmp/ksu_su /data/adb/ksu/bin/su
cp /data/local/tmp/ksud_bin /data/adb/ksu/bin/ksud
chown 0:0 /data/adb /data/adb/su /data/adb/ksu /data/adb/ksu/bin /data/adb/ksu/bin/su /data/adb/ksu/bin/ksud 2>/dev/null || true
chmod 0711 /data/adb
chmod 0700 /data/adb/ksu
chmod 0755 /data/adb/ksu/bin /data/adb/su /data/adb/ksu/bin/su /data/adb/ksu/bin/ksud
ln -sf /data/adb/ksu/bin/ksud /data/adb/ksud
chcon u:object_r:system_file:s0 /data/adb /data/adb/su /data/adb/ksu /data/adb/ksu/bin /data/adb/ksu/bin/su /data/adb/ksu/bin/ksud 2>/dev/null || true
chcon -h u:object_r:system_file:s0 /data/adb/ksud 2>/dev/null || true
ls -ld /data/adb /data/adb/su /data/adb/ksu/bin/su /data/adb/ksu/bin/ksud
echo DEPLOY_OK
