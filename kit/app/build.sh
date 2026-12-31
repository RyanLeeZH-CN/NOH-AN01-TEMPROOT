#!/bin/bash
# ============================================================================
# 构建 KirinSU APK（NOH-AN00 / NOH-AN01 · Android 10 · Material 3）
# 需要：JDK 8+（javac/jar）、Android SDK build-tools（d8/aapt2/zipalign/apksigner）、
#       Android platform android.jar；在 Windows MSYS/bash 下测试。
# 可通过环境变量覆盖工具路径：
#   JAVAC=... JAR=... ANDROID_JAR=... BUILD_TOOLS=... bash build.sh
# ============================================================================
set -e
cd "$(dirname "$0")"

JAVAC="${JAVAC:-/d/Program Files/Java/jdk-23/bin/javac.exe}"
JAR="${JAR:-/d/Program Files/Java/jdk-23/bin/jar.exe}"
AJ="${ANDROID_JAR:-/d/ProgramData/AndroidStudio/platforms/android-37.0/android.jar}"
BT="${BUILD_TOOLS:-/d/ProgramData/AndroidStudio/build-tools/36.0.0}"
OUT=build

rm -rf "$OUT"
mkdir -p "$OUT/classes" "$OUT/dex" assets

# 内嵌资产（来自 ../probe 与 ../ksu）
cp ../probe/stage5 assets/noh_agent
cp ../probe/nohsu assets/nohsu
cp ../probe/magisk_mount assets/magisk_mount
cp ../ksu/kernelsu_noh.ko assets/kernelsu_noh.ko
cp ../ksu/ksu_noh_cert.der assets/ksu_noh_cert.der
cp ../ksu/su assets/ksu_su
cp ../ksu/ksud assets/ksud
cp ../ksu/KernelSU_manager.apk assets/KernelSU_manager.apk
cp ../ksu/noh_ksu_modules.sh assets/noh_ksu_modules.sh
cp ../ksu/noh_softreboot_log.sh assets/noh_softreboot_log.sh

# FEC 永久 Root 资产（来自 ../permroot）
FEC=../permroot
rm -rf assets/fec
mkdir -p assets/fec
cp "$FEC/boot.sh" assets/fec/boot.sh
cp "$FEC/magisk_live_boot.sh" assets/fec/magisk_live_boot.sh
for f in magisk magisk32 magiskboot magiskinit magiskpolicy busybox; do cp "$FEC/$f" "assets/fec/$f"; done
for f in addon.d.sh app_functions.sh boot_patch.sh module_installer.sh uninstaller.sh util_functions.sh; do cp "$FEC/$f" "assets/fec/$f"; done
for f in blk_2.bin blk_4_7.bin blk_221532.bin blk_223070.bin blk_223489_570.bin stock_blk_2.bin stock_blk_4_7.bin stock_blk_221532.bin stock_blk_223070.bin stock_blk_223489_570.bin; do cp "$FEC/$f" "assets/fec/$f"; done
cp "$FEC/fec_stock_192.bin" assets/fec/fec_stock.bin

"$JAVAC" --release 8 -encoding UTF-8 -cp "$AJ" -d "$OUT/classes" src/com/noh/root/*.java
"$JAR" cf "$OUT/classes.jar" -C "$OUT/classes" .
cmd //c "$(cygpath -w "$BT/d8.bat")" --lib "$(cygpath -w "$AJ")" --output "$(cygpath -w "$(pwd)/$OUT/dex")" "$(cygpath -w "$(pwd)/$OUT/classes.jar")"
"$BT/aapt2.exe" compile --dir res -o "$OUT/res.zip"
"$BT/aapt2.exe" link -o "$OUT/base.apk" --manifest AndroidManifest.xml -A assets "$OUT/res.zip" -I "$AJ" --min-sdk-version 28 --target-sdk-version 28
python -c "import zipfile; z=zipfile.ZipFile('$OUT/base.apk','a'); z.write('$OUT/dex/classes.dex','classes.dex'); z.close()"
"$BT/zipalign.exe" -f 4 "$OUT/base.apk" "$OUT/aligned.apk"
"$BT/apksigner.bat" sign --ks keystore.jks --ks-pass pass:android --key-pass pass:android --v1-signing-enabled false --v2-signing-enabled true --out KirinSU.apk "$OUT/aligned.apk"
ls -la KirinSU.apk
