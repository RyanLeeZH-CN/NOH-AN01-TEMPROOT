#!/system/bin/sh
rm -rf /data/adb/modules_update/noh_softmod /data/adb/modules/noh_softmod
mkdir -p /data/adb/modules_update/noh_softmod
cat > /data/adb/modules_update/noh_softmod/module.prop <<'EOP'
id=noh_softmod
name=NOH Soft Module
version=1.0
versionCode=1
author=noh
description=soft reboot test
EOP
cat > /data/adb/modules_update/noh_softmod/service.sh <<'EOS'
#!/system/bin/sh
echo soft_reboot_activated > /data/local/tmp/noh_softmod_marker.txt
EOS
chmod 755 /data/adb/modules_update/noh_softmod/service.sh
chown -R 0:0 /data/adb/modules_update/noh_softmod
rm -f /data/local/tmp/noh_softmod_marker.txt
echo DUMMY_READY
