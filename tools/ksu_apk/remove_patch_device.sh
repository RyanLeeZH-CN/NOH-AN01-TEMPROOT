#!/system/bin/sh
set -e
if [ -f /data/adb/device_faker_webroot_orig.tgz ]; then
  rm -rf /data/adb/modules/device_faker/webroot
  tar -xzf /data/adb/device_faker_webroot_orig.tgz -C /data/adb/modules/device_faker
  chown -R 0:0 /data/adb/modules/device_faker/webroot
  chmod -R u+rwX,go+rX,go-w /data/adb/modules/device_faker/webroot
  chcon -R u:object_r:system_file:s0 /data/adb/modules/device_faker/webroot 2>/dev/null || true
  echo DEVICE_FAKER_RESTORED
fi
rm -f /data/adb/modules/device_faker/webroot/.chrome78_patched
rm -f /data/adb/modules/device_faker/webroot/_chrome78_polyfill.js
rm -f /data/adb/modules/zygisksu/webroot/.chrome78_patched
rm -f /data/adb/modules/zygisksu/webroot/_chrome78_polyfill.js
rm -f /data/adb/ksu/bin/webui_patch /data/adb/ksu/bin/esbuild
rm -f /data/adb/ksu/device_faker_webroot_chrome78.tgz
rm -rf /data/adb/ksu/webui_patches
rm -f /data/adb/device_faker_webroot_orig.tgz /data/adb/zygisksu_webroot_orig.tgz
rm -f /data/local/tmp/webui_patch /data/local/tmp/esbuild /data/local/tmp/esbuild_arm64 /data/local/tmp/.webui_patch_*.log /data/local/tmp/device_faker_webroot_chrome78.tgz /data/local/tmp/df_fix.tgz /data/local/tmp/df_orig.tgz
rm -f /data/user/0/com.noh.root/files/webui_patch /data/user/0/com.noh.root/files/esbuild_arm64 /data/user/0/com.noh.root/files/device_faker_webroot_chrome78.tgz
echo CLEAN_DONE
